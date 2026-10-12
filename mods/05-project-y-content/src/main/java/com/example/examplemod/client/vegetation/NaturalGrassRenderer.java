package com.example.examplemod.client.vegetation;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.GrassConfig;
import com.example.examplemod.client.vegetation.GrassMeshCursor.Site;
import com.example.examplemod.compat.framedblocks.FramedGrassCompat;
import com.example.examplemod.compat.oculus.OculusGrassCompat;
import com.example.examplemod.compat.oculus.HysteriaGrassPipeline;
import com.mojang.logging.LogUtils;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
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

/** Cached blade meshes, animated on the GPU rather than rebuilding terrain on every wind tick. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class NaturalGrassRenderer {
    private static final int TILE_SIZE = 8;
    private static final int RADIUS = 96;
    private static final Map<TileKey, Tile> TILES = new HashMap<>();
    private static volatile Map<TileKey, GrassVerticalRange> coverage = Map.of();
    private static volatile ClientLevel renderedLevel;
    private static volatile boolean resetRequested;
    private static GrassRenderView renderView;
    private static ClientLevel viewLevel;
    private static boolean renderFailed;
    private static GrassVerticalRange verticalRange;
    private static final BufferBuilder BUILDER = new BufferBuilder(1 << 20);
    private static final BufferBuilder LIGHT_BUILDER = new BufferBuilder(1 << 18);
    private static final boolean FRAMED_BLOCKS = ModList.get().isLoaded("framedblocks");
    private static final GrassSurface FLAT_GROUND = GrassSurface.flat(1);
    private static final GrassSurface PLANT_GROUND = GrassSurface.flat(0);
    private static GrassWindClock windClock = new GrassWindClock();
    private static double density = GrassDensity.DEFAULT;
    private static final GrassScene SCENE = new GrassScene();
    private static PendingTile pending;
    private static final List<TileKey> candidates = new ArrayList<>();
    private static final Set<TileKey> desired = new HashSet<>();
    private static final List<Tile> visible = new ArrayList<>();
    private static final Matrix4f drawProjection = new Matrix4f(), inverseProjection = new Matrix4f();
    private static final Matrix3f normalMatrix = new Matrix3f();
    private static GrassDrawBatch drawBatch;
    private static long scheduledTick = Long.MIN_VALUE;
    private static int scheduledX, scheduledZ;

    private NaturalGrassRenderer() { }

    public static void invalidate() { resetRequested = true; GrassPalette.clear(); }

    public static boolean covers(BlockPos pos) {
        GrassVerticalRange range = coverage.get(new TileKey(Math.floorDiv(pos.getX(), TILE_SIZE), Math.floorDiv(pos.getZ(), TILE_SIZE)));
        return range != null && range.covers(pos.getY());
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END && Minecraft.getInstance().level == null && !TILES.isEmpty()) reset(null);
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
            LogUtils.getLogger().error("Project Y grass renderer failed; restoring static grass models", exception);
        }
    }

    private static void reset(ClientLevel level) {
        cancelPending();
        candidates.clear();
        desired.clear();
        visible.clear();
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
        GrassWorkBudget budget = new GrassWorkBudget(1_500_000, 4096);
        long tick = mc.level.getGameTime();
        int cx = Math.floorDiv((int) Math.floor(camera.x), TILE_SIZE), cz = Math.floorDiv((int) Math.floor(camera.z), TILE_SIZE);
        // Selection and sorting need only the client tick rate. CPU mesh preparation
        // continues every frame, including while paused, with a separate budget.
        if (scheduledTick != tick || scheduledX != cx || scheduledZ != cz) {
            schedule(mc, camera, tick, cx, cz);
        }
        if (pending != null && (!desired.contains(pending.key)
                || !mc.level.hasChunk(Math.floorDiv(pending.key.x, 2), Math.floorDiv(pending.key.z, 2)))) cancelPending();
        int completed = 0;
        while (completed < 2) {
            if (pending == null) {
                if (candidates.isEmpty() || !budget.take()) break;
                TileKey key = candidates.remove(candidates.size() - 1);
                if (!mc.level.hasChunk(Math.floorDiv(key.x, 2), Math.floorDiv(key.z, 2))) continue;
                pending = new PendingTile(mc.level, key, detail(key.distanceSquared(camera), TILES.get(key)));
            }
            if (!pending.advance(budget)) break;
            TileKey key = pending.key;
            Tile previous = TILES.get(key);
            if (previous != null && previous.fingerprint == pending.fingerprint && previous.lod == pending.lod
                    && previous.range.equals(pending.range)) {
                previous.nextCheck = tick + (key.distanceSquared(camera) < 144 ? 10 : 60);
            } else {
                // Only a complete mesh replaces the old one. GL upload remains an
                // indivisible driver call and is not covered by the cooperative limit.
                Tile replacement = pending.upload(tick);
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
            }
            pending = null;
            completed++;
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
                if (!mc.level.hasChunk(Math.floorDiv(key.x, 2), Math.floorDiv(key.z, 2))) continue;
                desired.add(key);
                Tile current = TILES.get(key);
                if ((pending == null || !pending.key.equals(key))
                        && (current == null || !current.range.equals(verticalRange)
                        || current.lod != detail(distance, current) || current.nextCheck <= tick)) candidates.add(key);
            }
        }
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
        if (BUILDER.building()) { var mesh = BUILDER.end(); mesh.release(); }
        if (LIGHT_BUILDER.building()) { var mesh = LIGHT_BUILDER.end(); mesh.release(); }
        pending = null;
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

    private static void scanColumn(ClientLevel level, LevelChunk chunk, BlockPos.MutableBlockPos pos, TileKey key,
                                   GrassVerticalRange range, int sectionY, int column, List<Site> sites) {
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
                int kind = above.is(Blocks.TALL_GRASS) ? 2 : above.is(Blocks.GRASS) ? 1 : 0;
                sites.add(site(level, x, y, z, kind, FLAT_GROUND));
            } else if (FRAMED_BLOCKS && FramedGrassCompat.candidate(state)) {
                if (!state.getFluidState().isEmpty() || !exposed(level.getBlockState(pos.above()))) continue;
                GrassSurface surface = FramedGrassCompat.surface(level, pos, state);
                if (surface != null) {
                    BlockState above = level.getBlockState(pos.above());
                    int kind = above.is(Blocks.TALL_GRASS) ? 2 : above.is(Blocks.GRASS) ? 1 : 0;
                    sites.add(site(level, x, y, z, kind, surface));
                }
            } else if (state.is(Blocks.GRASS) || state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER) {
                BlockState below = level.getBlockState(pos.below());
                boolean framedSupport = FRAMED_BLOCKS && FramedGrassCompat.candidate(below)
                        && FramedGrassCompat.surface(level, pos.below(), below) != null;
                if (y == y0 || !below.is(Blocks.GRASS_BLOCK) && !framedSupport) {
                    sites.add(site(level, x, y, z, state.is(Blocks.TALL_GRASS) ? 2 : 1, PLANT_GROUND));
                }
            }
        }
    }

    private static boolean candidate(BlockState state) {
        return state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.GRASS) || state.is(Blocks.TALL_GRASS)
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

    private static Site site(ClientLevel level, int x, int y, int z, int kind, GrassSurface surface) {
        BlockPos pos = new BlockPos(x, y, z).above();
        int color = GrassPalette.ground(BiomeColors.getAverageGrassColor(level, pos));
        return new Site(x, y, z, kind, color,
                LevelRenderer.getLightColor(level, pos), surface, surface == PLANT_GROUND);
    }

    /** One in-flight tile owns our builders until completion or cancellation. */
    private static final class PendingTile {
        final ClientLevel level;
        final TileKey key;
        final int lod, x0, y0, z0;
        final GrassVerticalRange range;
        final List<Site> sites = new ArrayList<>();
        final GrassBladeMesh leaf = new GrassBladeMesh();
        final GrassBladeMesh.Sink vertexSink = this::vertex;
        final GrassMeshCursor.Sink bladeSink = this::blade;
        final BlockPos.MutableBlockPos scanPos = new BlockPos.MutableBlockPos();
        int column, sectionY, rootCount, light, slot;
        final int endSection;
        long fingerprint = 1;
        GrassMeshCursor cursor;
        int red, green, blue;
        float rootX, rootY, rootZ;
        Site vertexSite;

        PendingTile(ClientLevel level, TileKey key, int lod) {
            this.level = level; this.key = key; this.lod = lod;
            range = verticalRange;
            x0 = key.x * TILE_SIZE; z0 = key.z * TILE_SIZE; y0 = range.minY();
            sectionY = Math.floorDiv(Math.max(level.getMinBuildHeight(), y0), 16);
            endSection = Math.floorDiv(Math.min(level.getMaxBuildHeight(), range.maxY()) + 15, 16);
        }

        boolean advance(GrassWorkBudget budget) {
            // Resolve the current chunk once per slice, so a reload between frames
            // cannot leave a retained stale chunk. All 64 columns share this lookup.
            LevelChunk chunk = sectionY < endSection ? level.getChunk(Math.floorDiv(x0, 16), Math.floorDiv(z0, 16)) : null;
            while (sectionY < endSection) {
                if (!budget.take()) return false;
                if (column == 0) {
                    var section = chunk.getSection(level.getSectionIndex(sectionY * 16));
                    if (section.hasOnlyAir() || !section.maybeHas(NaturalGrassRenderer::candidate)) {
                        sectionY++;
                        continue;
                    }
                }
                int start = sites.size();
                scanColumn(level, chunk, scanPos, key, range, sectionY, column++, sites);
                for (int i = start; i < sites.size(); i++) fingerprint = fingerprint * 31 + sites.get(i).hashCode();
                if (column == TILE_SIZE * TILE_SIZE) { sectionY++; column = 0; }
            }
            if (cursor == null) {
                Tile previous = TILES.get(key);
                if (previous != null && previous.fingerprint == fingerprint && previous.lod == lod
                        && previous.range.equals(range)) return true;
                cursor = new GrassMeshCursor(sites, lod, density, x0, y0, z0);
                BUILDER.begin(VertexFormat.Mode.QUADS, GrassVertexFormat.FORMAT);
                LIGHT_BUILDER.begin(VertexFormat.Mode.TRIANGLES, GrassVertexFormat.LIGHT);
            }
            return cursor.advance(budget, bladeSink);
        }

        private void blade(Site site, long seed, float x, float y, float z, int slot, int segments, GrassSurface.Point normal) {
            if (site != vertexSite) {
                vertexSite = site;
                red = (site.color() >> 16) & 255;
                green = (site.color() >> 8) & 255;
                blue = site.color() & 255;
                light = site.light();
            }
            rootX = x; rootY = y; rootZ = z; this.slot = slot;
            LIGHT_BUILDER.vertex(x, y + 0.012f, z).color(red, green, blue, 255).uv(slot, 0).uv2(light);
            LIGHT_BUILDER.normal(normal.x(), normal.y(), normal.z()).endVertex();
            rootCount++;
            leaf.write(vertexSink, seed, x, y, z, GrassGeometry.height(seed, site.kind()), segments);
        }

        private void vertex(float x, float y, float z, float t, float height, float edgeX, float edgeZ, int side) {
            BUILDER.vertex(x, y, z).color(red, green, blue, 255).uv(t, height).uv2(light);
            BUILDER.putFloat(0, rootX); BUILDER.putFloat(4, rootY); BUILDER.putFloat(8, rootZ);
            BUILDER.putFloat(12, slot);
            BUILDER.nextElement();
            BUILDER.putFloat(0, edgeX);
            BUILDER.putFloat(4, edgeZ);
            BUILDER.putFloat(8, side);
            BUILDER.nextElement();
            BUILDER.endVertex();
        }

        Tile upload(long tick) {
            VertexBuffer buffer = null, roots = null;
            try {
                var mesh = BUILDER.endOrDiscardIfEmpty();
                if (mesh != null) {
                    buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
                    buffer.bind(); buffer.upload(mesh);
                }
                var lightMesh = LIGHT_BUILDER.endOrDiscardIfEmpty();
                if (lightMesh != null) {
                    roots = new VertexBuffer(VertexBuffer.Usage.STATIC);
                    roots.bind(); roots.upload(lightMesh);
                }
                return new Tile(key, buffer, roots, rootCount, new GrassLightCache(cursor.slots()), lod, fingerprint, tick + 20, range,
                        new AABB(x0 - 1, y0 - 1, z0 - 1, x0 + TILE_SIZE + 1, y0 + 114, z0 + TILE_SIZE + 1));
            } catch (RuntimeException | LinkageError exception) {
                if (buffer != null) buffer.close();
                if (roots != null) roots.close();
                throw exception;
            } finally {
                VertexBuffer.unbind();
            }
        }
    }
    private static void dirty(TileKey key, GrassVerticalRange range) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        int min = Math.max(mc.level.getMinSection(), Math.floorDiv(range.minY(), 16));
        int max = Math.min(mc.level.getMaxSection(), Math.floorDiv(range.maxY() + 1, 16) + 1);
        for (int y = min; y < max; y++) mc.levelRenderer.setSectionDirty(Math.floorDiv(key.x, 2), y, Math.floorDiv(key.z, 2));
    }

    private static void draw(Minecraft mc, Vec3 camera, RenderLevelStageEvent event, boolean nativeGrass) {
        boolean coverageChanged = false;
        ShaderInstance shader = nativeGrass ? GrassShaders.hysteria : GrassShaders.wind;
        int framebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE), blend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST), depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        int depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        java.nio.ByteBuffer colorMask = org.lwjgl.BufferUtils.createByteBuffer(4);
        GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, colorMask);
        int srcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB), dstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int srcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA), dstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        int lightTexture = RenderSystem.getShaderTexture(2);
        int[] viewport = new int[4]; GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
        float pointSize = GL11.glGetFloat(GL11.GL_POINT_SIZE);
        boolean stencil = GL11.glIsEnabled(GL11.GL_STENCIL_TEST);
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        int[] scissorBox = new int[4]; GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, scissorBox);
        int activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        int[] textures = new int[4];
        for (int unit = 0; unit < textures.length; unit++) {
            GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
            textures[unit] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        }
        GlStateManager._activeTexture(activeTexture);
        float[] clearColor = new float[4]; GL11.glGetFloatv(GL11.GL_COLOR_CLEAR_VALUE, clearColor);
        try {
            GL11.glPointSize(1);
            GL11.glDisable(GL11.GL_STENCIL_TEST);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            mc.getMainRenderTarget().bindWrite(false);
            boolean shaderPack = !nativeGrass && OculusGrassCompat.shaderPack();
            // Vanilla has its own complete lightmap. Do not run the shader-pack
            // screen-lighting prepass or allocate/clear offscreen targets in this path.
            var scene = shaderPack ? SCENE.capture(mc.getMainRenderTarget()) : null;
            mc.gameRenderer.lightTexture().turnOnLightLayer();
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            RenderSystem.disableCull();
            shader.setSampler("Sampler2", RenderSystem.getShaderTexture(2));
            float seconds = windClock.seconds(System.nanoTime(), mc.isPaused());
            shader.getUniform("WindTime").set(seconds);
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
            shader.getUniform("Rain").set(mc.level.getRainLevel(event.getPartialTick()));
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
            if (shaderPack) GrassLightCache.flush(projection, inverseProjection, renderView.normalMatrix(normalMatrix),
                    scene, RenderSystem.getShaderTexture(2), day);
            visible.sort(Comparator.comparingDouble((Tile tile) -> tile.key.distanceSquared(camera)).reversed());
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

    private record TileKey(int x, int z) {
        double distanceSquared(Vec3 camera) {
            double dx = x * TILE_SIZE + 4 - camera.x, dz = z * TILE_SIZE + 4 - camera.z;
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
