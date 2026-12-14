package com.raidpack.client.vegetation;

import com.raidpack.ExampleMod;
import com.raidpack.anomalies.AnomalyGround;
import com.raidpack.anomalies.AnomalyInstance;
import com.raidpack.client.AnomalyClientStore;
import com.raidpack.client.BlowoutClient;
import com.raidpack.content.GrassConfig;
import com.raidpack.client.vegetation.GrassMeshCursor.Site;
import com.raidpack.compat.framedblocks.FramedGrassCompat;
import com.raidpack.compat.oculus.OculusGrassCompat;
import com.raidpack.compat.oculus.HysteriaGrassPipeline;
import com.raidpack.region.ZoneRegion;
import com.mojang.logging.LogUtils;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.ModList;
import org.joml.Matrix4f;
import org.joml.Matrix3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import com.mojang.blaze3d.platform.GlStateManager;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** Cached blade meshes, animated on the GPU rather than rebuilding terrain on every wind tick. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class NaturalGrassRenderer {
    static final int TILE_SIZE = 16;
    private static final int RADIUS = 96;

    static int chunkCoord(int tileCoord) {
        return Math.floorDiv(tileCoord * TILE_SIZE, 16);
    }
    private static final Map<TileKey, Tile> TILES = new HashMap<>();
    private static volatile Map<TileKey, GrassVerticalRange> coverage = Map.of();
    private static volatile ClientLevel renderedLevel;
    private static volatile boolean resetRequested;
    private static volatile Set<ZoneRegion> anomalyFootprints = Set.of();
    private static List<AnomalyInstance> anomalySnapshot = List.of();
    private static ClientLevel anomalyLevel;
    private static GrassRenderView renderView;
    private static ClientLevel viewLevel;
    private static boolean renderFailed;
    private static GrassVerticalRange verticalRange;
    private static final boolean FRAMED_BLOCKS = ModList.get().isLoaded("framedblocks");
    private static final GrassSurface FLAT_GROUND = GrassSurface.flat(1);
    private static final GrassSurface PLANT_GROUND = GrassSurface.flat(0);
    private static GrassWindClock windClock = new GrassWindClock();
    private static double density = GrassDensity.DEFAULT;
    private static final GrassScene SCENE = new GrassScene();
    private static final List<TileKey> candidates = new ArrayList<>();
    private static final Set<TileKey> desired = new HashSet<>();
    private static final List<Tile> visible = new ArrayList<>();
    private static final Matrix4f drawProjection = new Matrix4f(), inverseProjection = new Matrix4f();
    private static final Matrix3f normalMatrix = new Matrix3f();
    private static GrassDrawBatch drawBatch;
    private static boolean lightTick = true;
    private static long scheduledTick = Long.MIN_VALUE;
    private static int scheduledX, scheduledZ;
    private static GrassTileWorker WORKER;
    /** Resumable tile for the synchronous fallback (background building disabled). */
    private static GrassTileWorker.Job pendingJob;
    private static final Map<TileKey, Long> cooldown = new HashMap<>();
    private static final java.nio.ByteBuffer savedColorMask = org.lwjgl.BufferUtils.createByteBuffer(4);
    private static final int[] savedViewport = new int[4];
    private static final int[] savedScissorBox = new int[4];
    private static final int[] savedTextures = new int[4];
    private static final float[] savedClearColor = new float[4];

    private NaturalGrassRenderer() { }

    private static GrassTileWorker worker() {
        GrassTileWorker pool = WORKER;
        if (pool == null) WORKER = pool = new GrassTileWorker();
        return pool;
    }

    public static void invalidate() { resetRequested = true; GrassPalette.clear(); }

    public static boolean covers(BlockPos pos) {
        GrassVerticalRange range = coverage.get(new TileKey(Math.floorDiv(pos.getX(), TILE_SIZE), Math.floorDiv(pos.getZ(), TILE_SIZE)));
        return range != null && range.covers(pos.getY());
    }

    static boolean hidesPlant(BlockPos pos, BlockState state) {
        Set<ZoneRegion> footprints = anomalyFootprints;
        ClientLevel level = Minecraft.getInstance().level;
        if (footprints.isEmpty() || level == null) return false;
        int rootY = pos.getY();
        if (isTallPlant(state) && state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) {
            rootY--;
        }
        return GrassAnomalyMask.hides(footprints, level, pos, rootY);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        refreshAnomalyFootprints(mc);
        if (mc.level == null && !TILES.isEmpty()) reset(null);
    }

    private static void refreshAnomalyFootprints(Minecraft mc) {
        List<AnomalyInstance> snapshot = AnomalyClientStore.getInstances();
        ClientLevel level = mc.level;
        if (anomalyLevel == level && anomalySnapshot == snapshot) return;
        boolean sameLevel = anomalyLevel == level;
        anomalyLevel = level;
        anomalySnapshot = snapshot;
        Set<ZoneRegion> previous = anomalyFootprints;
        Set<ZoneRegion> next = level == null ? Set.of()
                : GrassAnomalyMask.footprints(snapshot, level.dimension().location().toString());
        anomalyFootprints = next;
        if (level == null || sameLevel && previous.equals(next)) return;

        Set<ZoneRegion> changed = new HashSet<>(next);
        if (sameLevel) {
            changed.removeAll(previous);
            for (ZoneRegion field : previous) {
                if (!next.contains(field)) changed.add(field);
            }
        }
        if (changed.isEmpty()) return;
        if (renderedLevel == level) {
            Predicate<TileKey> affected = key -> {
                for (ZoneRegion field : changed) {
                    if (GrassAnomalyMask.overlaps(field, key.x * TILE_SIZE, key.z * TILE_SIZE, TILE_SIZE)) return true;
                }
                return false;
            };
            worker().cancel(affected);
            if (pendingJob != null && pendingJob.cancelled) {
                worker().finish(pendingJob);
                pendingJob = null;
            }
            scheduledTick = Long.MIN_VALUE;
            TILES.entrySet().removeIf(entry -> {
                if (!affected.test(entry.getKey())) return false;
                entry.getValue().close();
                return true;
            });
            publishCoverage();
        }
        // Static models also need rebuilding in chunks outside the wind radius.
        for (ZoneRegion field : changed) {
            int min = Math.max(level.getMinSection(), (field.min().getY() - AnomalyGround.SEARCH) >> 4);
            int max = Math.min(level.getMaxSection() - 1, (field.min().getY() + AnomalyGround.SEARCH + 2) >> 4);
            for (int x = field.min().getX() >> 4; x <= (field.max().getX() >> 4); x++) {
                for (int z = field.min().getZ() >> 4; z <= (field.max().getZ() >> 4); z++) {
                    if (!level.hasChunk(x, z)) continue;
                    for (int y = min; y <= max; y++) mc.levelRenderer.setSectionDirty(x, y, z);
                }
            }
        }
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES
                && event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        boolean nativeGrass = GrassShaders.hysteria != null && HysteriaGrassPipeline.available();
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            // Forge 1.20.1 passes GameRenderer's projection/bobbing stack at
            // AFTER_LEVEL, not the camera stack supplied to LevelRenderer.
            // Capture that actual world-view matrix before the late pass.
            if (renderView == null) renderView = new GrassRenderView(event.getPoseStack().last().pose(), event.getProjectionMatrix());
            else renderView.update(event.getPoseStack().last().pose(), event.getProjectionMatrix());
            viewLevel = mc.level;
            if (!nativeGrass) return;
        } else if (nativeGrass) {
            // Native grass already reached the pack's deferred lighting and TAA.
            return;
        }
        if (mc.level == null || GrassShaders.wind == null || GrassShaders.light == null || renderView == null || viewLevel != mc.level) return;
        refreshAnomalyFootprints(mc);
        Vec3 camera = event.getCamera().getPosition();
        double newDensity = GrassConfig.DENSITY.get();
        GrassVerticalRange newRange = GrassVerticalRange.select(camera.y, verticalRange);
        if (renderedLevel != mc.level) windClock = new GrassWindClock();
        if (renderedLevel != mc.level || resetRequested || density != newDensity) {
            reset(mc.level);
            density = newDensity;
            verticalRange = GrassVerticalRange.select(camera.y, null);
            resetRequested = false;
            renderFailed = false;
        } else if (!newRange.equals(verticalRange)) {
            // Keep complete meshes visible while the new height window is built.
            // An in-flight scan owns its origin and must not mix two windows.
            cancelPending();
            verticalRange = newRange;
            scheduledTick = Long.MIN_VALUE;
        }
        if (renderFailed) return;
        try {
            update(mc, camera);
            draw(mc, camera, event, nativeGrass);
        } catch (RuntimeException | LinkageError exception) {
            // An unavailable animated pass must leave the chunk plants visible.
            reset(mc.level);
            renderFailed = true;
            LogUtils.getLogger().error("RaidPack grass renderer failed; restoring static grass models", exception);
        }
    }

    private static void reset(ClientLevel level) {
        cancelPending();
        candidates.clear();
        desired.clear();
        visible.clear();
        cooldown.clear();
        scheduledTick = Long.MIN_VALUE;
        Map<TileKey, GrassVerticalRange> previousCoverage = coverage;
        coverage = Map.of();
        if (renderedLevel != null && renderedLevel == Minecraft.getInstance().level) {
            previousCoverage.forEach(NaturalGrassRenderer::dirty);
        }
        for (Tile tile : TILES.values()) tile.close();
        TILES.clear();
        SCENE.close();
        if (FRAMED_BLOCKS) FramedGrassCompat.clear();
        renderedLevel = level;
    }

    private static void update(Minecraft mc, Vec3 camera) {
        boolean background = GrassConfig.BACKGROUND.get();
        long tick = mc.level.getGameTime();
        int cx = Math.floorDiv((int) Math.floor(camera.x), TILE_SIZE), cz = Math.floorDiv((int) Math.floor(camera.z), TILE_SIZE);
        // Selection and sorting need only the client tick rate. CPU mesh preparation
        // runs on builder threads; the render thread only validates and uploads.
        // The candidate rebuild hashes ~250 tiles per pass: only do it when the
        // camera tile moved or the slow refresh window opened.
        if (scheduledTick == Long.MIN_VALUE || scheduledX != cx || scheduledZ != cz || tick - scheduledTick >= 20) {
            schedule(mc, camera, tick, cx, cz);
            scheduledTick = tick;
        }
        if (pendingJob != null && pendingJob.cancelled) { worker().finish(pendingJob); pendingJob = null; }
        GrassWorkBudget budget = new GrassWorkBudget(background ? 200_000 : 1_500_000, background ? 256 : 4096);
        int completed = 0;
        while (completed < 2) {
            if (background) {
                GrassTileWorker.Done done = worker().poll();
                if (done == null) break;
                complete(mc, camera, done, tick);
            } else {
                if (pendingJob == null) {
                    if (candidates.isEmpty() || !budget.take()) break;
                    TileKey key = candidates.remove(candidates.size() - 1);
                    if (!mc.level.hasChunk(chunkCoord(key.x), chunkCoord(key.z))) continue;
                    pendingJob = newJob(mc, key, camera);
                    worker().track(pendingJob);
                }
                GrassTileWorker.Kind kind = pendingJob.advance(budget);
                if (kind == null) break;
                complete(mc, camera, new GrassTileWorker.Done(pendingJob, kind), tick);
                pendingJob = null;
            }
            completed++;
        }
        if (background) dispatch(mc, camera, budget);
    }

    private static void complete(Minecraft mc, Vec3 camera, GrassTileWorker.Done done, long tick) {
        TileKey key = done.key();
        if (done.job.cancelled || done.kind == GrassTileWorker.Kind.CANCELLED) {
            worker().release(done);
            return;
        }
        if (done.kind == GrassTileWorker.Kind.FAILED) {
            cooldown.put(key, tick + 40);
            worker().release(done);
            return;
        }
        Tile previous = TILES.get(key);
        if (!desired.contains(key) || !mc.level.hasChunk(chunkCoord(key.x), chunkCoord(key.z))
                || detail(key.distanceSquared(camera), previous) != done.job.lod) {
            worker().release(done);
            return;
        }
        if (done.kind == GrassTileWorker.Kind.UNCHANGED) {
            if (previous != null && previous.fingerprint == done.job.fingerprint && previous.lod == done.job.lod
                    && previous.range.equals(done.job.range)) {
                previous.nextCheck = tick + (key.distanceSquared(camera) < 144 ? 10 : 60);
            }
            worker().release(done);
            return;
        }
        // Only a complete mesh replaces the old one. GL upload remains an
        // indivisible driver call and is not covered by a cooperative limit.
        VertexBuffer buffer = null, roots = null;
        try {
            var mesh = done.job.mesh.endOrDiscardIfEmpty();
            if (mesh != null) {
                buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
                buffer.bind(); buffer.upload(mesh);
            }
            var lightMesh = done.job.roots.endOrDiscardIfEmpty();
            if (lightMesh != null) {
                roots = new VertexBuffer(VertexBuffer.Usage.STATIC);
                roots.bind(); roots.upload(lightMesh);
            }
            Tile replacement = new Tile(key, buffer, roots, done.job.rootCount,
                    new GrassLightCache(done.job.cursor.slots()), done.job.lod, done.job.fingerprint, tick + 20, done.job.range,
                    done.job.bounds.box(done.job.x0, done.job.y0, done.job.z0));
            replacement.submitted = previous != null && previous.submitted && replacement.buffer != null;
            if (replacement.submitted) replacement.appearedAt = windClock.current();
            if (previous != null) {
                if (previous.fingerprint == replacement.fingerprint) replacement.lighting.inherit(previous.lighting);
                previous.closeOutgoing();
                if (previous.buffer != null && replacement.buffer != null && previous.submitted) replacement.outgoing = previous;
                else previous.close();
            }
            TILES.put(key, replacement);
            // A geometry replacement with the same submitted range does not
            // alter chunk-model coverage or need a copy of the entire map.
            if (!java.util.Objects.equals(coverage.get(key), coverageRange(replacement))) publishCoverage();
        } catch (RuntimeException | LinkageError exception) {
            if (buffer != null) buffer.close();
            if (roots != null) roots.close();
            cooldown.put(key, tick + 40);
        } finally {
            VertexBuffer.unbind();
            worker().release(done);
        }
    }

    /** Builds a resumable job for one tile, recycling pooled builder buffers when available. */
    private static GrassTileWorker.Job newJob(Minecraft mc, TileKey key, Vec3 camera) {
        Tile previous = TILES.get(key);
        double distance = key.distanceSquared(camera);
        GrassTileWorker.Job job = worker().acquire();
        if (job == null) job = new GrassTileWorker.Job();
        int x = key.x * TILE_SIZE, z = key.z * TILE_SIZE;
        List<ZoneRegion> footprints = anomalyFootprints.isEmpty() ? List.of() : anomalyFootprints.stream()
                .filter(field -> GrassAnomalyMask.overlaps(field, x, z, TILE_SIZE)).toList();
        job.reset(mc.level, key, detail(distance, previous), verticalRange, density,
                previous == null ? 0 : previous.fingerprint, previous == null ? -1 : previous.lod,
                previous == null ? null : previous.range, GrassPalette.albedo(), GrassPalette.tintIndex() == 0, footprints);
        return job;
    }

    private static void dispatch(Minecraft mc, Vec3 camera, GrassWorkBudget budget) {
        while (true) {
            if (candidates.isEmpty() || !budget.take()) return;
            TileKey key = candidates.remove(candidates.size() - 1);
            if (worker().contains(key)) continue;
            if (!mc.level.hasChunk(chunkCoord(key.x), chunkCoord(key.z))) continue;
            Long retry = cooldown.get(key);
            if (retry != null) {
                if (mc.level.getGameTime() < retry) continue;
                cooldown.remove(key);
            }
            worker().submit(newJob(mc, key, camera));
        }
    }

    private static void schedule(Minecraft mc, Vec3 camera, long tick, int cx, int cz) {
        scheduledTick = tick;
        scheduledX = cx; scheduledZ = cz;
        candidates.clear();
        desired.clear();
        int reach = (RADIUS + 2 * TILE_SIZE - 1) / TILE_SIZE;
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                TileKey key = new TileKey(cx + dx, cz + dz);
                double distance = key.distanceSquared(camera);
                if (distance > (RADIUS + TILE_SIZE) * (RADIUS + TILE_SIZE)) continue;
                if (!mc.level.hasChunk(chunkCoord(key.x), chunkCoord(key.z))) continue;
                desired.add(key);
                Tile current = TILES.get(key);
                if (!worker().contains(key) && (pendingJob == null || !pendingJob.key.equals(key))
                        && (current == null || !current.range.equals(verticalRange)
                        || current.lod != detail(distance, current) || current.nextCheck <= tick)) candidates.add(key);
            }
        }
        // Membership/chunk checks follow the selection tick, not the frame rate.
        worker().prune(mc.level, desired);
        Set<TileKey> changed = new HashSet<>();
        var iterator = TILES.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (!desired.contains(entry.getKey())) {
                entry.getValue().close();
                changed.add(entry.getKey());
                iterator.remove();
            }
        }
        candidates.sort(Comparator.comparingDouble((TileKey key) -> {
            Tile current = TILES.get(key);
            // Load nearest tiles first; then keep the area around the player's feet fresh.
            return key.distanceSquared(camera) + (current == null ? -20000
                    : !current.range.equals(verticalRange) || current.lod != detail(key.distanceSquared(camera), current) ? -10000 : 0);
        }).reversed()); // Pop nearest/highest priority from the end without shifting the list.
        if (!changed.isEmpty()) {
            publishCoverage();
        }
    }

    private static void cancelPending() {
        worker().cancelAll();
        if (pendingJob != null) { worker().finish(pendingJob); pendingJob = null; }
    }

    private static void publishCoverage() {
        Map<TileKey, GrassVerticalRange> submitted = new HashMap<>();
        for (var entry : TILES.entrySet()) {
            Tile tile = entry.getValue();
            GrassVerticalRange range = coverageRange(tile);
            if (range != null) submitted.put(entry.getKey(), range);
        }
        Map<TileKey, GrassVerticalRange> previous = coverage;
        if (previous.equals(submitted)) return;
        coverage = Map.copyOf(submitted);
        Set<TileKey> changed = new HashSet<>(previous.keySet());
        changed.addAll(submitted.keySet());
        for (TileKey key : changed) {
            GrassVerticalRange before = previous.get(key), after = submitted.get(key);
            if (java.util.Objects.equals(before, after)) continue;
            dirty(key, before == null ? after : after == null ? before : before.union(after));
        }
    }

    private static GrassVerticalRange coverageRange(Tile tile) {
        if (tile.buffer == null || !tile.submitted) return null;
        return tile.outgoing == null ? tile.range : tile.range.union(tile.outgoing.range);
    }

    private static int detail(double distanceSquared, Tile previous) {
        return GrassAppearance.detail(distanceSquared, previous == null ? -1 : previous.lod);
    }

    static void scanColumn(ClientLevel level, LevelChunk chunk, BlockPos.MutableBlockPos pos, TileKey key,
                           GrassVerticalRange range, int sectionY, int column, List<Site> sites,
                           int albedo, boolean tinted, List<ZoneRegion> footprints) {
        int x0 = key.x * TILE_SIZE, z0 = key.z * TILE_SIZE;
        int y0 = Math.max(level.getMinBuildHeight(), range.minY());
        int y1 = Math.min(level.getMaxBuildHeight(), range.maxY());
        LevelChunkSection section = chunk.getSection(level.getSectionIndex(sectionY * 16));
        int x = x0 + column / TILE_SIZE, z = z0 + column % TILE_SIZE;
        for (int y = Math.max(y0, sectionY * 16); y < Math.min(y1, sectionY * 16 + 16); y++) {
            BlockState state = section.getBlockState(x & 15, y & 15, z & 15);
            if (!candidate(state)) continue;
            pos.set(x, y, z);
            if (state.is(Blocks.GRASS_BLOCK)) {
                if (state.getValue(BlockStateProperties.SNOWY)) continue;
                BlockState above = level.getBlockState(pos.above());
                if (!exposed(above)) continue;
                if (GrassAnomalyMask.hides(footprints, level, pos, y + 1)) continue;
                int kind = isTallPlant(above) ? 2 : isShortPlant(above) ? 1 : 0;
                sites.add(site(albedo, tinted, level, x, y, z, kind, FLAT_GROUND));
            } else if (FRAMED_BLOCKS && FramedGrassCompat.candidate(state)) {
                if (!state.getFluidState().isEmpty() || !exposed(level.getBlockState(pos.above()))) continue;
                GrassSurface surface = FramedGrassCompat.surface(level, pos, state);
                if (surface != null) {
                    if (!footprints.isEmpty()) {
                        float height = surface.height(0.5f, 0.5f);
                        if (GrassAnomalyMask.hides(footprints, level, pos, y + (Float.isNaN(height) ? 0.5 : height))) continue;
                    }
                    BlockState above = level.getBlockState(pos.above());
                    int kind = isTallPlant(above) ? 2 : isShortPlant(above) ? 1 : 0;
                    sites.add(site(albedo, tinted, level, x, y, z, kind, surface));
                }
            } else if (isShortPlant(state)
                    || isTallPlant(state) && state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER) {
                BlockPos belowPos = pos.below();
                BlockState below = level.getBlockState(belowPos);
                boolean framedBelow = FRAMED_BLOCKS && FramedGrassCompat.candidate(below);
                boolean framedSupport = framedBelow && FramedGrassCompat.surface(level, belowPos, below) != null;
                if ((y == y0 || !below.is(Blocks.GRASS_BLOCK) && !framedSupport)
                        && !GrassAnomalyMask.hides(footprints, level, pos, y)) {
                    int kind = isTallPlant(state) ? 2 : 1;
                    GrassSurface slopedBelow = framedBelow ? FramedGrassCompat.anySurface(level, belowPos, below) : null;
                    if (slopedBelow != null) {
                        sites.add(site(albedo, tinted, level, x, y - 1, z, kind, slopedBelow));
                    } else {
                        sites.add(site(albedo, tinted, level, x, y, z, kind, PLANT_GROUND));
                    }
                }
            }
        }
    }

    private static boolean isShortPlant(BlockState state) {
        return state.is(Blocks.GRASS) || state.is(Blocks.FERN);
    }

    private static boolean isTallPlant(BlockState state) {
        return state.is(Blocks.TALL_GRASS) || state.is(Blocks.LARGE_FERN);
    }

    static boolean candidate(BlockState state) {
        return state.is(Blocks.GRASS_BLOCK) || isShortPlant(state) || isTallPlant(state)
                || FRAMED_BLOCKS && FramedGrassCompat.candidate(state);
    }

    /** Zone data changed (e.g. anomaly belts): the tinted belts bake into mesh vertices. */
    static void onZoneDataChanged() {
        resetRequested = true;
    }

    private static boolean exposed(BlockState above) {
        return above.getFluidState().isEmpty() && (above.isAir() || above.is(Blocks.GRASS) || above.is(Blocks.TALL_GRASS)
                || above.is(Blocks.FERN) || above.is(Blocks.LARGE_FERN));
    }

    /** Biome tint resolved from a palette snapshot taken on the render thread; no palette access here. */
    static Site site(int albedo, boolean tinted, ClientLevel level, int x, int y, int z, int kind, GrassSurface surface) {
        BlockPos pos = new BlockPos(x, y, z).above();
        int biome = BiomeColors.getAverageGrassColor(level, pos);
        return new Site(x, y, z, kind, GrassAppearance.tint(albedo, tinted ? biome : 0xffffff),
                LevelRenderer.getLightColor(level, pos), surface, surface == PLANT_GROUND);
    }

    /** Content hash for fingerprints; excludes the resolved surface, which is stable per block. */
    static int siteHash(Site site) {
        int result = site.x();
        result = 31 * result + site.y();
        result = 31 * result + site.z();
        result = 31 * result + site.kind();
        result = 31 * result + site.color();
        result = 31 * result + site.light();
        return 31 * result + (site.plantGround() ? 1 : 0);
    }

    private static void dirty(TileKey key, GrassVerticalRange range) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        int min = Math.max(mc.level.getMinSection(), Math.floorDiv(range.minY(), 16));
        int max = Math.min(mc.level.getMaxSection(), Math.floorDiv(range.maxY() + 1, 16) + 1);
        for (int y = min; y < max; y++) mc.levelRenderer.setSectionDirty(chunkCoord(key.x), y, chunkCoord(key.z));
    }

    private static void draw(Minecraft mc, Vec3 camera, RenderLevelStageEvent event, boolean nativeGrass) {
        boolean coverageChanged = false;
        ShaderInstance shader = nativeGrass ? GrassShaders.hysteria : GrassShaders.wind;
        float rainTarget = mc.level.getRainLevel(event.getPartialTick());
        float blowoutTarget = 0f;
        if (mc.level.dimension().equals(Level.OVERWORLD)) {
            BlowoutClient.Snapshot blowout = BlowoutClient.snapshot();
            blowoutTarget = GrassWindClock.blowoutWind(blowout.phase(), blowout.progress());
        }
        float seconds = windClock.seconds(System.nanoTime(), mc.isPaused(), rainTarget, blowoutTarget);
        boolean shaderPack = !nativeGrass && OculusGrassCompat.shaderPack();
        // CPU-only visibility pass first: the expensive GL state save/restore,
        // the screen snapshot and the light atlas flush run only when at least
        // one tile is actually visible.
        visible.clear();
        for (var entry : TILES.entrySet()) {
            Tile tile = entry.getValue();
            if (tile.outgoing != null && !Float.isNaN(tile.appearedAt) && GrassAppearance.arrival(seconds - tile.appearedAt) >= 1) {
                tile.closeOutgoing();
                coverageChanged = true;
            }
            AABB visibleBounds = tile.outgoing == null ? tile.bounds : tile.bounds.minmax(tile.outgoing.bounds);
            if (tile.buffer != null && event.getFrustum().isVisible(visibleBounds)) {
                if (Float.isNaN(tile.appearedAt)) tile.appearedAt = seconds;
                Matrix4f matrix = renderView.tileMatrix(tile.matrix, entry.getKey().x * TILE_SIZE, tile.range.minY(),
                        entry.getKey().z * TILE_SIZE, camera.x, camera.y, camera.z);
                visible.add(tile);
                if (tile.outgoing != null) tile.outgoing.matrix.set(matrix).translate(0,
                        tile.outgoing.range.minY() - tile.range.minY(), 0);
                if (!shaderPack) continue;
                tile.lighting.queue(tile.roots, tile.rootCount, matrix);
                if (tile.outgoing != null) tile.outgoing.lighting.queue(tile.outgoing.roots, tile.outgoing.rootCount,
                        tile.outgoing.matrix);
            }
        }
        if (visible.isEmpty()) {
            if (coverageChanged) publishCoverage();
            return;
        }
        int framebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE), blend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST), depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        int depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        java.nio.ByteBuffer colorMask = savedColorMask;
        colorMask.clear();
        GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, colorMask);
        int srcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB), dstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int srcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA), dstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        int lightTexture = RenderSystem.getShaderTexture(2);
        int[] viewport = savedViewport; GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
        float pointSize = GL11.glGetFloat(GL11.GL_POINT_SIZE);
        boolean stencil = GL11.glIsEnabled(GL11.GL_STENCIL_TEST);
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        int[] scissorBox = savedScissorBox; GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, scissorBox);
        int activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        int[] textures = savedTextures;
        for (int unit = 0; unit < textures.length; unit++) {
            GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
            textures[unit] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        }
        GlStateManager._activeTexture(activeTexture);
        float[] clearColor = savedClearColor; GL11.glGetFloatv(GL11.GL_COLOR_CLEAR_VALUE, clearColor);
        try {
            GL11.glPointSize(1);
            GL11.glDisable(GL11.GL_STENCIL_TEST);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            mc.getMainRenderTarget().bindWrite(false);
            // The screen-lighting snapshot and root light prepass run at half
            // rate: world lighting changes slowly and the map update is TAA
            // smoothed, so 30 Hz is indistinguishable from per frame.
            lightTick = !lightTick;
            boolean lightFrame = !shaderPack || lightTick || SCENE.last() == null;
            var scene = shaderPack && lightFrame ? SCENE.capture(mc.getMainRenderTarget()) : SCENE.last();
            mc.gameRenderer.lightTexture().turnOnLightLayer();
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            RenderSystem.disableCull();
            shader.setSampler("Sampler2", RenderSystem.getShaderTexture(2));
            shader.getUniform("WindTime").set(windClock.windTime());
            shader.getUniform("ViewportSize").set((float) mc.getMainRenderTarget().width, (float) mc.getMainRenderTarget().height);
            float day = Math.max(0, Math.min(1, 1 - mc.level.getSkyDarken() / 11f));
            shader.getUniform("Daylight").set(day);
            shader.getUniform("ShaderPack").set(shaderPack ? 1f : 0f);
            if (nativeGrass) {
                HysteriaGrassPipeline.uniforms(shader);
                shader.getUniform("ViewToWorldMat").set(renderView.normalMatrix(normalMatrix).transpose());
            }
            // Keep all sampler bindings valid even when the atlas branch is unused.
            if (!shaderPack) {
                shader.setSampler("RootLight", RenderSystem.getShaderTexture(2));
                shader.getUniform("LightAtlasSize").set(1f);
            }
            shader.getUniform("Rain").set(windClock.rain());
            shader.getUniform("Blowout").set(windClock.blowout());
            shader.getUniform("Range").set((float) RADIUS);
            if (!nativeGrass) {
                shader.getUniform("FogStart").set(RenderSystem.getShaderFogStart());
                shader.getUniform("FogEnd").set(RenderSystem.getShaderFogEnd());
                float[] fog = RenderSystem.getShaderFogColor();
                shader.getUniform("FogColor").set(fog[0], fog[1], fog[2], fog[3]);
            }
            Vec3 player = mc.player == null ? camera : mc.player.getPosition(event.getPartialTick());
            float pressure = mc.player == null ? 0 : (float) Math.min(1, mc.player.getDeltaMovement().horizontalDistance() * 6);
            shader.getUniform("PlayerPressure").set(pressure);
            Matrix4f projection = drawProjection.set(renderView.projection());
            inverseProjection.set(projection).invert();
            if (shaderPack && lightFrame) GrassLightCache.flush(projection, inverseProjection, renderView.normalMatrix(normalMatrix),
                    scene, RenderSystem.getShaderTexture(2), day);
            // Hysteria writes opaque material/depth. Only the late alpha fringe
            // needs back-to-front ordering; sorting opaque tiles wastes CPU.
            if (!nativeGrass) visible.sort(Comparator.comparingDouble((Tile tile) -> tile.key.distanceSquared(camera)).reversed());
            mc.getMainRenderTarget().bindWrite(true);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            if (drawBatch == null || drawBatch.shader != shader) drawBatch = new GrassDrawBatch(shader);
            // Solid centres write depth; smooth fringes and arriving tiles blend without
            // writing partial coverage into depth, which would punch holes in other leaves.
            for (int pass = 0; pass < (nativeGrass ? 1 : 2); pass++) {
                if (nativeGrass) drawBatch.beginNative(projection);
                else drawBatch.begin(pass, projection, RenderSystem.getShaderTexture(2));
                for (Tile tile : visible) {
                    int x0 = tile.key.x * TILE_SIZE, z0 = tile.key.z * TILE_SIZE, y0 = tile.range.minY();
                    Matrix4f matrix = tile.matrix;
                    float fade = GrassAppearance.arrival(seconds - tile.appearedAt);
                    if (tile.outgoing != null) {
                        drawBatch.draw(tile.outgoing.buffer, tile.outgoing.matrix, x0, tile.outgoing.range.minY(), z0,
                                player, tile.outgoing.lighting, shaderPack, 1 - fade);
                    }
                    drawBatch.draw(tile.buffer, matrix, x0, y0, z0, player, tile.lighting, shaderPack, fade);
                    if (fade >= 1 && !tile.submitted) { tile.submitted = true; coverageChanged = true; }
                }
                shader.clear();
            }
        } finally {
            VertexBuffer.unbind();
            shader.clear();
            GlStateManager._glUseProgram(program);
            mc.gameRenderer.lightTexture().turnOffLightLayer();
            RenderSystem.setShaderTexture(2, lightTexture);
            // ShaderInstance.clear unbinds sampler textures; RenderSystem's logical
            // texture IDs alone do not restore the actual bindings used by other passes.
            for (int unit = 0; unit < textures.length; unit++) {
                GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
                GlStateManager._bindTexture(textures[unit]);
            }
            GlStateManager._activeTexture(activeTexture);
            RenderSystem.clearColor(clearColor[0], clearColor[1], clearColor[2], clearColor[3]);
            if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            RenderSystem.blendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
            if (depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            RenderSystem.depthMask(depthMask);
            RenderSystem.colorMask(colorMask.get(0) != 0, colorMask.get(1) != 0, colorMask.get(2) != 0, colorMask.get(3) != 0);
            RenderSystem.depthFunc(depthFunc);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
            RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            GL11.glPointSize(pointSize);
            if (stencil) GL11.glEnable(GL11.GL_STENCIL_TEST);
            GL11.glScissor(scissorBox[0], scissorBox[1], scissorBox[2], scissorBox[3]);
            if (scissor) GL11.glEnable(GL11.GL_SCISSOR_TEST); else GL11.glDisable(GL11.GL_SCISSOR_TEST);
        }
        // Only a non-empty buffer which reached the draw call can replace plants.
        if (coverageChanged) publishCoverage();
    }

    record TileKey(int x, int z) {
        double distanceSquared(Vec3 camera) {
            double half = TILE_SIZE * 0.5;
            double dx = x * TILE_SIZE + half - camera.x, dz = z * TILE_SIZE + half - camera.z;
            return dx * dx + dz * dz;
        }
    }
    private static final class Tile implements AutoCloseable {
        final TileKey key;
        final Matrix4f matrix = new Matrix4f();
        final VertexBuffer buffer;
        final VertexBuffer roots;
        final int rootCount;
        GrassLightCache lighting;
        final int lod;
        final long fingerprint;
        final AABB bounds;
        final GrassVerticalRange range;
        long nextCheck;
        boolean submitted;
        float appearedAt = Float.NaN;
        Tile outgoing;
        Tile(TileKey key, VertexBuffer buffer, VertexBuffer roots, int rootCount, GrassLightCache lighting, int lod, long fingerprint, long nextCheck,
             GrassVerticalRange range, AABB bounds) {
            this.key = key;
            this.buffer = buffer; this.lod = lod; this.fingerprint = fingerprint; this.nextCheck = nextCheck; this.bounds = bounds;
            this.roots = roots; this.lighting = lighting;
            this.rootCount = rootCount;
            this.range = range;
        }
        void closeOutgoing() { if (outgoing != null) { outgoing.close(); outgoing = null; } }
        @Override public void close() {
            closeOutgoing(); if (buffer != null) buffer.close();
            if (roots != null) roots.close(); if (lighting != null) lighting.close();
        }
    }
}
