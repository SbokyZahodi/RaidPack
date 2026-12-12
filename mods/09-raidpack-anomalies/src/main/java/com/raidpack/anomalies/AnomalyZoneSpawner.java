package com.raidpack.anomalies;

import com.raidpack.ExampleMod;
import com.raidpack.infection.InfectionTier;
import com.raidpack.network.AnomalyFieldSyncPacket;
import com.raidpack.network.ModNetworking;
import com.raidpack.region.ZoneRegion;
import com.raidpack.region.ZoneRegionStore;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Randomized anomaly population for authored anomaly zones.
 *
 * <p>A zone is a region whose type is {@code anomaly_zone_<id>} (for example
 * {@code anomaly_zone_kissel_funnel}). Each listed type gets its own population
 * budget; all types share spacing inside the contour. A trailing
 * {@code _t<1-4>} suffix assigns the zone's contamination tier (tier 1 by
 * default) and spawned fields inherit it. The spawner keeps small
 * anomaly fields inside the zone footprint: fields spawn at random positions
 * snapped to the ground heightmap, live for a few minutes and then migrate
 * elsewhere. This keeps the zone reading as a dense anomaly cluster without
 * hand-placing (or persisting) dozens of fields.</p>
 *
 * <p>Spawned fields exist only in memory: they are never written to the
 * region store, so they do not clutter the saved zone map. The active set is
 * mirrored to clients through {@link AnomalyFieldSyncPacket} for rendering.
 * Spawn points are rejected inside safe/extraction regions, outside the raid
 * boundary, close to players or other fields.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class AnomalyZoneSpawner {
    /** Spawn logic runs this often per zone; staggered by zone id hash. */
    private static final int TICK_PERIOD = 20;
    /** Raid population top-up runs this often (lazy reseed between raids). */
    private static final int RAID_RECHECK_PERIOD = 100;
    private static final int MIN_FIELDS = 8;
    private static final int MAX_FIELDS = 22;
    /** Zone bbox area (blocks squared) consumed by one active anomaly. */
    private static final int AREA_PER_FIELD = 180;
    /** Opt-in arch-anomaly population; ordinary zones retain their original budget. */
    private static final String DENSE_SUFFIX = "_dense";
    /** Trailing {@code _t<1-4>} suffix that encodes the zone contamination tier. */
    private static final Pattern TIER_SUFFIX = Pattern.compile("_t([1-4])$");
    private static final int DENSE_MIN_FIELDS = 24;
    private static final int DENSE_MAX_FIELDS = 96;
    private static final int DENSE_AREA_PER_FIELD = 110;
    private static final int DENSE_MIN_SEPARATION = 4;
    /** Minimal distance between a new field and existing fields of the zone. */
    private static final int MIN_SEPARATION = 7;
    /** Keeps spawned fields away from the zone edge. */
    private static final int BORDER_MARGIN = 4;
    /** Do not pop fields in near players. */
    private static final int PLAYER_CLEARANCE_SQR = 16 * 16;
    private static final int SPAWN_ATTEMPTS_PER_TICK = 24;
    private static final int MIN_LIFETIME_TICKS = 20 * 180;
    private static final int MAX_LIFETIME_TICKS = 20 * 480;
    /** Spawned field height above the ground surface, in blocks. */
    private static final int FIELD_HEIGHT = 1;

    private static final Map<String, ZoneRuntime> RUNTIMES = new HashMap<>();
    private static long spawnCounter;

    private AnomalyZoneSpawner() {
    }

    /** Parsed anomaly zone profile: selected types, dense flag, contamination tier. */
    private record ZoneProfile(List<AnomalyType> types, boolean dense, InfectionTier tier) {
    }

    /**
     * Parses {@code anomaly_zone_<id>[_<id>...]}, optionally with trailing
     * {@code _dense} and {@code _t<1-4>} suffixes in any order. A typo
     * rejects the whole profile rather than silently dropping a hazard; a
     * missing tier suffix means the default tier 1.
     */
    private static ZoneProfile parseProfile(String regionType) {
        List<AnomalyType> empty = List.of();
        if (regionType == null) {
            return new ZoneProfile(empty, false, InfectionTier.DEFAULT);
        }
        String normalized = regionType.trim().toLowerCase(Locale.ROOT);
        if (!normalized.startsWith("anomaly_zone_")) {
            return new ZoneProfile(empty, false, InfectionTier.DEFAULT);
        }
        String token = normalized.substring("anomaly_zone_".length());
        boolean dense = false;
        InfectionTier tier = InfectionTier.DEFAULT;
        boolean stripped = true;
        while (stripped) {
            stripped = false;
            if (token.endsWith(DENSE_SUFFIX)) {
                token = token.substring(0, token.length() - DENSE_SUFFIX.length());
                dense = true;
                stripped = true;
            }
            Matcher tierMatcher = TIER_SUFFIX.matcher(token);
            if (tierMatcher.find()) {
                tier = InfectionTier.values()[Integer.parseInt(tierMatcher.group(1)) - 1];
                token = token.substring(0, tierMatcher.start());
                stripped = true;
            }
        }
        Set<AnomalyType> types = new LinkedHashSet<>();
        for (String id : token.split("_", -1)) {
            AnomalyType type = AnomalyType.fromId(id);
            // Reject the entire profile on a typo rather than silently dropping a hazard.
            if (type == null) {
                return new ZoneProfile(empty, false, InfectionTier.DEFAULT);
            }
            types.add(type);
        }
        return new ZoneProfile(List.copyOf(types), dense, tier);
    }

    /** All types in {@code anomaly_zone_<id>[_<id>...]}, optionally with suffixes. */
    public static List<AnomalyType> zoneAnomalyTypes(String regionType) {
        return parseProfile(regionType).types();
    }

    /** Contamination tier of the zone footprint; the default is tier 1. */
    public static InfectionTier zoneTier(String regionType) {
        return parseProfile(regionType).tier();
    }

    /** Compatibility accessor for single-type callers; mixed profiles have no single type. */
    public static AnomalyType zoneAnomalyType(String regionType) {
        List<AnomalyType> types = zoneAnomalyTypes(regionType);
        return types.size() == 1 ? types.get(0) : null;
    }

    /** True when the region is an authored dense arch-anomaly zone. */
    public static boolean isDenseZone(String regionType) {
        ZoneProfile profile = parseProfile(regionType);
        return profile.dense() && !profile.types().isEmpty();
    }

    /**
     * True for major dangerous anomaly zones (dense arch-anomalies or tier 2+ fields)
     * eligible to harbor standing artefacts outside blowouts.
     */
    public static boolean isArchAnomalyZone(String regionType) {
        ZoneProfile profile = parseProfile(regionType);
        return !profile.types().isEmpty() && (profile.dense() || profile.tier().requiredLevel() >= 2);
    }

    private static boolean dense(ZoneRegion zone) {
        ZoneProfile profile = parseProfile(zone.type());
        return profile.dense() && !profile.types().isEmpty();
    }

    private static final class ActiveField {
        final ZoneRegion region;
        final AnomalyType type;
        final InfectionTier tier;
        final long expireGameTime;

        ActiveField(ZoneRegion region, AnomalyType type, InfectionTier tier, long expireGameTime) {
            this.region = region;
            this.type = type;
            this.tier = tier == null ? InfectionTier.DEFAULT : tier;
            this.expireGameTime = expireGameTime;
        }
    }

    private static final class ZoneRuntime {
        final ZoneRegion zone;
        final List<AnomalyType> types;
        final InfectionTier tier;
        final String dimensionId;
        final List<ActiveField> fields = new ArrayList<>();
        long nextCheckGameTime = Long.MIN_VALUE;

        /** Empty types mean a raid-boundary population, with random types per field. */
        ZoneRuntime(ZoneRegion zone, List<AnomalyType> types, InfectionTier tier) {
            this.zone = zone;
            this.types = List.copyOf(types);
            this.tier = tier == null ? InfectionTier.DEFAULT : tier;
            this.dimensionId = zone.dimensionId();
        }
    }

    /**
     * Blowout aftermath for the raid area: tears up every temporary field in
     * the raid boundary and immediately re-seeds the area with a fresh random
     * population — random spots, random anomaly types.
     */
    public static void regenerateRaid(ServerLevel level) {
        String dimensionId = level.dimension().location().toString();
        ZoneRegion boundary = boundaryRegion(level, dimensionId);
        if (boundary == null) {
            return;
        }
        String key = dimensionId + "\nraid:" + boundary.id();
        ZoneRuntime runtime = RUNTIMES.computeIfAbsent(key,
                id -> new ZoneRuntime(boundary, List.of(), InfectionTier.DEFAULT));

        boolean changed = false;
        for (ActiveField removed : runtime.fields) {
            announceGone(level, removed);
            changed = true;
        }
        runtime.fields.clear();
        runtime.nextCheckGameTime = level.getGameTime();

        List<ZoneRegion> protectedRegions = protectedRegions(level);
        int target = targetCount(boundary);
        int attempts = SPAWN_ATTEMPTS_PER_TICK * 8;
        while (runtime.fields.size() < target && attempts-- > 0) {
            ActiveField created = trySpawn(level, runtime, protectedRegions);
            if (created != null) {
                runtime.fields.add(created);
                changed = true;
                AnomalyManager.announceFieldAppearance(level,
                        new AnomalyInstance(created.region, created.type));
            }
        }
        if (changed) {
            broadcast(level.getServer());
        }
    }

    /**
     * Keeps the random raid population alive between blowouts: seeds the raid
     * boundary runtime lazily (raid start, server restart, runtime wipe) and
     * tops it up if iт ever fell below the target outside a blowout. Runs only
     * while somebody is inside the raid boundary. Returns the current raid
     * field set of the dimension, so the caller can feed it to the simulation
     * loop — spawned raid fields are not in the region store.
     */
    public static List<AnomalyInstance> ensureRaidPopulation(ServerLevel level) {
        String dimensionId = level.dimension().location().toString();
        ZoneRegion boundary = boundaryRegion(level, dimensionId);
        if (boundary == null
                || !playerInsideBoundary(level, boundary, dimensionId)) {
            return raidInstances(dimensionId);
        }
        String key = dimensionId + "\nraid:" + boundary.id();
        ZoneRuntime runtime = RUNTIMES.computeIfAbsent(key,
                id -> new ZoneRuntime(boundary, List.of(), InfectionTier.DEFAULT));
        long now = level.getGameTime();
        int target = targetCount(boundary);
        if (runtime.fields.size() < target && now >= runtime.nextCheckGameTime) {
            runtime.nextCheckGameTime = now + RAID_RECHECK_PERIOD;
            List<ZoneRegion> protectedRegions = protectedRegions(level);
            boolean changed = false;
            int attempts = SPAWN_ATTEMPTS_PER_TICK * 4;
            while (runtime.fields.size() < target && attempts-- > 0) {
                ActiveField created = trySpawn(level, runtime, protectedRegions);
                if (created != null) {
                    runtime.fields.add(created);
                    changed = true;
                    AnomalyManager.announceFieldAppearance(level,
                            new AnomalyInstance(created.region, created.type));
                }
            }
            if (changed) {
                broadcast(level.getServer());
            }
        }
        return snapshot(runtime);
    }

    /** Currently active raid-boundary fields of one dimension. */
    public static List<AnomalyInstance> raidInstances(String dimensionId) {
        List<AnomalyInstance> instances = new ArrayList<>();
        for (Map.Entry<String, ZoneRuntime> entry : RUNTIMES.entrySet()) {
            if (entry.getKey().contains("\nraid:")
                    && entry.getValue().dimensionId.equals(dimensionId)) {
                instances.addAll(snapshot(entry.getValue()));
            }
        }
        return instances;
    }

    private static boolean playerInsideBoundary(ServerLevel level, ZoneRegion boundary,
                                                String dimensionId) {
        for (ServerPlayer player : level.players()) {
            if (!player.isSpectator()
                    && boundary.containsHorizontal(dimensionId, player.blockPosition())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Removes expired fields of the raid-boundary runtime (no per-tick zone
     * driver). Returns true when anything was dropped, so the caller can
     * broadcast a fresh snapshot.
     */
    public static boolean pruneExpiredRaid(ServerLevel level) {
        long now = level.getGameTime();
        boolean changed = false;
        for (Map.Entry<String, ZoneRuntime> entry : RUNTIMES.entrySet()) {
            ZoneRuntime runtime = entry.getValue();
            if (!entry.getKey().contains("\nraid:")) {
                continue;
            }
            var iterator = runtime.fields.iterator();
            while (iterator.hasNext()) {
                if (iterator.next().expireGameTime <= now) {
                    iterator.remove();
                    runtime.nextCheckGameTime = now;
                    changed = true;
                }
            }
        }
        return changed;
    }

    /**
     * Advances one zone: expires old fields, spawns replacements and returns
     * the currently active instances for the manager scan loop.
     */
    public static List<AnomalyInstance> tickZone(ServerLevel level, ZoneRegion zone) {
        List<AnomalyType> types = zoneAnomalyTypes(zone.type());
        if (types.isEmpty()) return List.of();
        InfectionTier tier = zoneTier(zone.type());
        String key = level.dimension().location().toString() + "\n" + zone.id();
        ZoneRuntime runtime = RUNTIMES.get(key);
        boolean changed = false;
        if (runtime == null || !runtime.types.equals(types) || runtime.tier != tier
                || !runtime.zone.equals(zone)) {
            changed = runtime != null && !runtime.fields.isEmpty();
            runtime = new ZoneRuntime(zone, types, tier);
            RUNTIMES.put(key, runtime);
        }
        long now = level.getGameTime();

        var iterator = runtime.fields.iterator();
        while (iterator.hasNext()) {
            if (iterator.next().expireGameTime <= now) {
                iterator.remove();
                runtime.nextCheckGameTime = now;
                changed = true;
            }
        }
        if (now < runtime.nextCheckGameTime) {
            return snapshot(runtime);
        }
        runtime.nextCheckGameTime = now + TICK_PERIOD;

        int target = totalTargetCount(zone);
        int attempts = SPAWN_ATTEMPTS_PER_TICK;
        while (runtime.fields.size() < target && attempts-- > 0) {
            ActiveField created = trySpawn(level, runtime);
            if (created != null) {
                runtime.fields.add(created);
                changed = true;
                AnomalyManager.announceFieldAppearance(level,
                        new AnomalyInstance(created.region, created.type));
            }
        }
        if (changed) {
            broadcast(level.getServer());
        }
        return snapshot(runtime);
    }

    private static List<AnomalyInstance> snapshot(ZoneRuntime runtime) {
        List<AnomalyInstance> instances = new ArrayList<>(runtime.fields.size());
        for (ActiveField field : runtime.fields) {
            instances.add(new AnomalyInstance(field.region, field.type, field.tier));
        }
        return instances;
    }

    /** Population budget per selected type; the raid boundary has a single budget. */
    public static int targetCount(ZoneRegion zone) {
        if (dense(zone)) {
            // Use the authored contour area, so thin/concave polygons do not inherit
            // the population of the unused corners of their bounding rectangle.
            double area = (double) zone.sizeX() * zone.sizeZ();
            if (zone.shape() == ZoneRegion.Shape.POLYGON) {
                double twiceArea = 0;
                List<BlockPos> points = zone.polygon();
                for (int i = 0; i < points.size(); i++) {
                    BlockPos a = points.get(i), b = points.get((i + 1) % points.size());
                    twiceArea += (double) a.getX() * b.getZ() - (double) b.getX() * a.getZ();
                }
                area = Math.abs(twiceArea) / 2.0;
            } else if (zone.shape() == ZoneRegion.Shape.CHUNKS) {
                area = zone.chunkCount() * 256.0;
            }
            return Math.max(DENSE_MIN_FIELDS,
                    Math.min(DENSE_MAX_FIELDS, (int) (area / DENSE_AREA_PER_FIELD)));
        }
        int area = zone.sizeX() * zone.sizeZ();
        int target = area / AREA_PER_FIELD;
        return Math.max(MIN_FIELDS, Math.min(MAX_FIELDS, target));
    }

    public static int totalTargetCount(ZoneRegion zone) {
        return targetCount(zone) * Math.max(1, zoneAnomalyTypes(zone.type()).size());
    }

    /**
     * Spawns one persistent raid-boundary anomaly field synchronously by loading
     * the target chunk, so post-blowout artefacts on distant or zone-less locations
     * always land inside a real anomaly field. Caller broadcasts once after batching.
     */
    public static AnomalyInstance spawnBlowoutField(ServerLevel level, ZoneRegion boundary,
                                                    List<ZoneRegion> protectedRegions,
                                                    AnomalyType preferredType,
                                                    java.util.Random rng) {
        if (level == null || boundary == null) {
            return null;
        }
        String dimensionId = level.dimension().location().toString();
        if (!boundary.dimensionId().equals(dimensionId)) {
            return null;
        }
        String key = dimensionId + "\nraid:" + boundary.id();
        ZoneRuntime runtime = RUNTIMES.computeIfAbsent(key,
                id -> new ZoneRuntime(boundary, List.of(), InfectionTier.DEFAULT));
        int minX = boundary.min().getX() + BORDER_MARGIN;
        int maxX = boundary.max().getX() - BORDER_MARGIN;
        int minZ = boundary.min().getZ() + BORDER_MARGIN;
        int maxZ = boundary.max().getZ() - BORDER_MARGIN;
        if (maxX < minX || maxZ < minZ) {
            return null;
        }
        int spanX = maxX - minX + 1;
        int spanZ = maxZ - minZ + 1;
        List<ZoneRegion> guarded = protectedRegions != null ? protectedRegions : protectedRegions(level);
        AnomalyType[] allTypes = AnomalyType.values();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        SurfaceProbe probe = new SurfaceProbe() {
            @Override
            public SurfaceBlock block(int bx, int by, int bz) {
                return classify(level, cursor.set(bx, by, bz));
            }

            @Override
            public int height(int bx, int bz) {
                return level.getChunk(bx >> 4, bz >> 4)
                        .getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx & 15, bz & 15) + 1;
            }
        };
        for (int attempt = 0; attempt < 24; attempt++) {
            int x = minX + rng.nextInt(spanX);
            int z = minZ + rng.nextInt(spanZ);
            BlockPos probePos = new BlockPos(x, boundary.min().getY(), z);
            if (!boundary.containsHorizontal(dimensionId, probePos)
                    || intersectsProtected(guarded, dimensionId, probePos)
                    || com.raidpack.world.RaidSpawnSafety.protectedEntry(level, probePos)
                    || com.raidpack.world.RaidSpawnSafety.protectedCharacterSpawn(level, probePos)
                    || tooCloseToPlayer(level, x, z)
                    || tooCloseToFields(runtime, x, z)) {
                continue;
            }
            int surface = level.getChunk(x >> 4, z >> 4)
                    .getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
            BlockPos landing = new BlockPos(x, surface, z);
            if (surface <= level.getMinBuildHeight() + 1 || surface >= level.getMaxBuildHeight() - 2
                    || !level.getFluidState(landing).isEmpty()
                    || !level.getFluidState(landing.below()).isEmpty()) {
                continue;
            }
            AnomalyType spawnedType = preferredType != null
                    ? preferredType
                    : allTypes[rng.nextInt(allTypes.length)];
            int half = 1 + rng.nextInt(2);
            if (!isTreeFreeSpot(probe, x, surface, z,
                    level.getMinBuildHeight(), level.getMaxBuildHeight(), spawnedType, half)) {
                continue;
            }
            String id = "az_" + boundary.id() + "_s" + (++spawnCounter);
            ZoneRegion field = new ZoneRegion(id, "anomaly_" + spawnedType.id(), dimensionId,
                    new BlockPos(x - half, surface, z - half),
                    new BlockPos(x + half, surface + FIELD_HEIGHT, z + half));
            ActiveField created = new ActiveField(field, spawnedType, runtime.tier, Long.MAX_VALUE);
            runtime.fields.add(created);
            AnomalyInstance instance = new AnomalyInstance(created.region, created.type, created.tier);
            AnomalyManager.announceFieldAppearance(level, instance);
            return instance;
        }
        return null;
    }

    /** Refill the least-populated type first, including when just one type expires. */
    static AnomalyType nextZoneType(List<AnomalyType> types, ToIntFunction<AnomalyType> population) {
        return types.stream().min(java.util.Comparator.comparingInt(population)).orElseThrow();
    }

    private static ActiveField trySpawn(ServerLevel level, ZoneRuntime runtime) {
        return trySpawn(level, runtime, protectedRegions(level));
    }

    private static ActiveField trySpawn(ServerLevel level, ZoneRuntime runtime,
                                        List<ZoneRegion> protectedRegions) {
        ZoneRegion zone = runtime.zone;
        String dimensionId = runtime.dimensionId;
        int minX = zone.min().getX() + BORDER_MARGIN;
        int maxX = zone.max().getX() - BORDER_MARGIN;
        int minZ = zone.min().getZ() + BORDER_MARGIN;
        int maxZ = zone.max().getZ() - BORDER_MARGIN;
        if (maxX < minX || maxZ < minZ) {
            return null;
        }
        int spanX = maxX - minX + 1;
        int spanZ = maxZ - minZ + 1;
        for (int attempt = 0; attempt < 4; attempt++) {
            int x = minX + level.random.nextInt(spanX);
            int z = minZ + level.random.nextInt(spanZ);
            BlockPos position = new BlockPos(x, zone.min().getY(), z);
            if (!zone.containsHorizontal(dimensionId, position)
                    || intersectsProtected(protectedRegions, dimensionId, position)
                    || !insideAnyRaidBoundary(level, dimensionId, position)
                    || com.raidpack.world.RaidSpawnSafety.protectedEntry(level, position)
                    || com.raidpack.world.RaidSpawnSafety.protectedCharacterSpawn(level, position)
                    || tooCloseToPlayer(level, x, z)
                    || tooCloseToFields(runtime, x, z)) {
                continue;
            }
            int surface = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            int half = 1 + level.random.nextInt(2);
            AnomalyType spawnedType = !runtime.types.isEmpty()
                    ? nextZoneType(runtime.types, type -> (int) runtime.fields.stream()
                            .filter(field -> field.type == type).count())
                    : AnomalyType.values()[level.random.nextInt(AnomalyType.values().length)];
            BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
            SurfaceProbe probe = new SurfaceProbe() {
                @Override
                public SurfaceBlock block(int bx, int by, int bz) {
                    return classify(level, cursor.set(bx, by, bz));
                }

                @Override
                public int height(int bx, int bz) {
                    return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
                }
            };
            if (!isTreeFreeSpot(probe, x, surface, z,
                    level.getMinBuildHeight(), level.getMaxBuildHeight(), spawnedType, half)) {
                continue;
            }
            String id = "az_" + zone.id() + "_s" + (++spawnCounter);
            ZoneRegion field = new ZoneRegion(id, "anomaly_" + spawnedType.id(), dimensionId,
                    new BlockPos(x - half, surface, z - half),
                    new BlockPos(x + half, surface + FIELD_HEIGHT, z + half));
            // Raid-boundary fields (runtime.types is empty) make up the random
            // raid layout: they persist until the next blowout tears the whole
            // set up (full rotation). Authored zone fields keep migrating.
            // The lifetime must never be added to game time for persistent
            // fields: now + Long.MAX_VALUE would overflow into the past.
            long expireGameTime = !runtime.types.isEmpty()
                    ? level.getGameTime()
                      + MIN_LIFETIME_TICKS
                      + level.random.nextInt(Math.max(1, MAX_LIFETIME_TICKS - MIN_LIFETIME_TICKS))
                    : Long.MAX_VALUE;
            return new ActiveField(field, spawnedType, runtime.tier, expireGameTime);
        }
        return null;
    }

    enum SurfaceBlock {
        SOLID,
        FLUID,
        TREE,
        AIR
    }

    interface SurfaceProbe {
        SurfaceBlock block(int x, int y, int z);
        int height(int x, int z);
    }

    private static SurfaceBlock classify(ServerLevel level, BlockPos pos) {
        if (level.isOutsideBuildHeight(pos)) {
            return SurfaceBlock.AIR;
        }
        BlockState state = level.getBlockState(pos);
        if (state.is(BlockTags.LOGS) || state.is(BlockTags.LEAVES)
                || state.getBlock() instanceof LeavesBlock) {
            return SurfaceBlock.TREE;
        }
        if (!state.getFluidState().isEmpty()) {
            return SurfaceBlock.FLUID;
        }
        return state.blocksMotion() ? SurfaceBlock.SOLID : SurfaceBlock.AIR;
    }

    static boolean isTreeFreeSpot(SurfaceProbe probe, int x, int surface, int z,
                                  int minBuildHeight, int maxBuildHeight,
                                  AnomalyType type, int half) {
        if (surface <= minBuildHeight + 1 || surface >= maxBuildHeight - 2) {
            return false;
        }
        // Reject tree trunks, branches and foliage at or directly under the anchor
        // for every anomaly type and every zone profile (not only _dense).
        for (int dy = 1; dy <= 3; dy++) {
            int y = surface - dy;
            if (y < minBuildHeight) {
                break;
            }
            if (probe.block(x, y, z) == SurfaceBlock.TREE) {
                return false;
            }
        }
        if (probe.block(x, surface, z) == SurfaceBlock.TREE) {
            return false;
        }
        if (type != AnomalyType.KISSEL) {
            return true;
        }
        // Kissel pools need continuous ground support, no tree blocks anywhere in
        // their horizontal footprint, and no sharp drop-off like a canopy branch.
        if (surface - 2 >= minBuildHeight && probe.block(x, surface - 2, z) == SurfaceBlock.AIR) {
            return false;
        }
        for (int dy = 1; dy <= 3 && surface + dy < maxBuildHeight; dy++) {
            if (probe.block(x, surface + dy, z) == SurfaceBlock.TREE) {
                return false;
            }
        }
        for (int dx = -half; dx <= half; dx++) {
            for (int dz = -half; dz <= half; dz++) {
                for (int y = Math.max(minBuildHeight, surface - 1);
                     y <= Math.min(maxBuildHeight - 1, surface + 2); y++) {
                    if (probe.block(x + dx, y, z + dz) == SurfaceBlock.TREE) {
                        return false;
                    }
                }
            }
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                if (surface - probe.height(x + dx, z + dz) > 3) {
                    return false;
                }
            }
        }
        return true;
    }

    private static List<ZoneRegion> protectedRegions(ServerLevel level) {
        List<ZoneRegion> result = new ArrayList<>();
        for (ZoneRegion region : ZoneRegionStore.get(level).all()) {
            if (region.type().equals("safe") || region.type().equals("extraction")) {
                result.add(region);
            }
        }
        return result;
    }

    private static ZoneRegion boundaryRegion(ServerLevel level, String dimensionId) {
        for (ServerPlayer player : level.players()) {
            if (!player.getPersistentData().getBoolean("project_y_raid_active")) continue;
            var location = com.raidpack.world.RaidLocations.saved(player.getPersistentData()
                    .getString(com.raidpack.world.RaidLocations.RAID_ID_KEY));
            ZoneRegion selected = ZoneRegionStore.get(level).find(location.boundaryId()).orElse(null);
            if (selected != null && selected.dimensionId().equals(dimensionId)) return selected;
        }
        for (ZoneRegion region : ZoneRegionStore.get(level).all()) {
            if (region.type().equals("raid") && region.dimensionId().equals(dimensionId)) {
                return region;
            }
        }
        return null;
    }

    private static boolean insideAnyRaidBoundary(ServerLevel level, String dimensionId, BlockPos position) {
        boolean hasBoundary = false;
        for (ZoneRegion region : ZoneRegionStore.get(level).all()) {
            if (!region.type().equals("raid") || !region.dimensionId().equals(dimensionId)) continue;
            hasBoundary = true;
            if (region.containsHorizontal(dimensionId, position)) return true;
        }
        return !hasBoundary;
    }

    private static boolean intersectsProtected(List<ZoneRegion> protectedRegions,
                                               String dimensionId, BlockPos position) {
        for (ZoneRegion region : protectedRegions) {
            if (region.contains(dimensionId, position)) {
                return true;
            }
        }
        return false;
    }

    private static boolean tooCloseToPlayer(ServerLevel level, int x, int z) {
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(x, player.getY(), z) < PLAYER_CLEARANCE_SQR) {
                return true;
            }
        }
        return false;
    }

    /** Gap between the candidate point and an existing field footprint. */
    private static boolean tooCloseToFields(ZoneRuntime runtime, int x, int z) {
        int separation = dense(runtime.zone) ? DENSE_MIN_SEPARATION : MIN_SEPARATION;
        for (ActiveField field : runtime.fields) {
            double dx = Math.max(field.region.min().getX() - x, Math.max(0, x - field.region.max().getX()));
            double dz = Math.max(field.region.min().getZ() - z, Math.max(0, z - field.region.max().getZ()));
            if (dx * dx + dz * dz < separation * separation) {
                return true;
            }
        }
        return false;
    }

    /** Currently active spawned fields for one dimension (commands, sync). */
    public static List<AnomalyInstance> activeInstances(String dimensionId) {
        List<AnomalyInstance> instances = new ArrayList<>();
        for (ZoneRuntime runtime : RUNTIMES.values()) {
            if (!runtime.dimensionId.equals(dimensionId)) {
                continue;
            }
            instances.addAll(snapshot(runtime));
        }
        return instances;
    }

    /**
     * Drops runtimes whose zone regions no longer exist (deleted or renamed),
     * so their spawned fields stop ticking and leave the client snapshot.
     * The raid-boundary runtime is excluded: its zone (the raid region) is
     * never in the anomaly-zone id list. Returns true when anything was dropped.
     */
    public static boolean pruneMissing(ServerLevel level, Set<String> existingZoneIds) {
        String dimensionId = level.dimension().location().toString();
        int before = RUNTIMES.size();
        RUNTIMES.values().removeIf(runtime ->
                runtime.dimensionId.equals(dimensionId)
                        && !"raid".equals(runtime.zone.type())
                        && !existingZoneIds.contains(runtime.zone.id()));
        return RUNTIMES.size() != before;
    }

    /**
     * Blowout aftermath: tears up a share of the temporary fields of authored
     * anomaly zones and lets replacements migrate in on the next zone ticks,
     * so the Zone reads as rearranged after every emission. The raid boundary
     * layout is excluded: its full re-rotation happens in {@link #regenerateRaid}.
     */
    public static void reshuffle(ServerLevel level, double expireFraction) {
        String dimensionId = level.dimension().location().toString();
        double fraction = Math.max(0.0D, Math.min(1.0D, expireFraction));
        boolean changed = false;
        for (ZoneRuntime runtime : RUNTIMES.values()) {
            if (!runtime.dimensionId.equals(dimensionId)
                    // The raid boundary rotation is handled exclusively by
                    // regenerateRaid: the whole layout is re-rolled there.
                    || runtime.fields.isEmpty()
                    || "raid".equals(runtime.zone.type())) {
                continue;
            }
            int kill = (int) Math.round(runtime.fields.size() * fraction);
            for (int index = 0; index < kill && !runtime.fields.isEmpty(); index++) {
                int victim = level.random.nextInt(runtime.fields.size());
                ActiveField removed = runtime.fields.remove(victim);
                if (removed != null) {
                    announceGone(level, removed);
                    changed = true;
                }
            }
            runtime.nextCheckGameTime = level.getGameTime();
        }
        if (changed) {
            broadcast(level.getServer());
        }
    }

    private static void announceGone(ServerLevel level, ActiveField removed) {
        AnomalyManager.announceFieldAppearance(level,
                new AnomalyInstance(removed.region, removed.type));
    }

    /** Point placements and temporary fields share one authoritative client snapshot. */
    private static List<AnomalyFieldSyncPacket.FieldData> fieldData(MinecraftServer server) {
        List<AnomalyFieldSyncPacket.FieldData> data = new ArrayList<>();
        for (AnomalyInstance instance : AnomalyPlacementStore.get(server.overworld()).all()) {
            ZoneRegion bounds = instance.region();
            data.add(new AnomalyFieldSyncPacket.FieldData(
                    instance.type().id(), bounds.dimensionId(),
                    bounds.min().getX(), bounds.min().getY(), bounds.min().getZ(),
                    bounds.max().getX(), bounds.max().getY(), bounds.max().getZ()));
        }
        for (ZoneRuntime runtime : RUNTIMES.values()) {
            for (ActiveField field : runtime.fields) {
                data.add(new AnomalyFieldSyncPacket.FieldData(
                        field.type.id(), field.region.dimensionId(),
                        field.region.min().getX(), field.region.min().getY(), field.region.min().getZ(),
                        field.region.max().getX(), field.region.max().getY(), field.region.max().getZ()));
            }
        }
        for (AnomalyInstance instance : EventAnomalyFields.all()) {
            ZoneRegion bounds = instance.region();
            data.add(new AnomalyFieldSyncPacket.FieldData(instance.type().id(), bounds.dimensionId(),
                    bounds.min().getX(), bounds.min().getY(), bounds.min().getZ(),
                    bounds.max().getX(), bounds.max().getY(), bounds.max().getZ()));
        }
        return data;
    }

    /** Pushes point placements and active spawned fields to every online player. */
    public static void broadcast(MinecraftServer server) {
        if (server == null) {
            return;
        }
        AnomalyFieldSyncPacket packet = new AnomalyFieldSyncPacket(fieldData(server));
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ModNetworking.sendToPlayer(player, packet);
        }
    }

    private static void sendTo(ServerPlayer player) {
        ModNetworking.sendToPlayer(player, new AnomalyFieldSyncPacket(fieldData(player.getServer())));
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sendTo(player);
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        RUNTIMES.clear();
    }
}
