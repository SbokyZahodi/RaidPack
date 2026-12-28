package com.raidpack.anomalies;

import com.raidpack.ExampleMod;
import com.raidpack.infection.InfectionTier;
import com.raidpack.network.AnomalyFieldSyncPacket;
import com.raidpack.network.DynamicExposureSyncPacket;
import com.raidpack.network.ModNetworking;
import com.raidpack.region.ZoneRegion;
import com.raidpack.region.ZoneRegionStore;
import com.raidpack.world.ActiveRaidState;
import com.raidpack.world.RaidLocations;
import com.raidpack.world.RaidModifier;
import com.raidpack.world.RaidTier;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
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
    /** Moderate arch-anomaly population: full arch status with roughly half the dense density. */
    private static final String ARCH_SUFFIX = "_arch";
    /** Trailing {@code _t<1-4>} suffix that encodes the zone contamination tier. */
    private static final Pattern TIER_SUFFIX = Pattern.compile("_t([1-4])$");
    private static final int ARCH_MIN_FIELDS = 12;
    private static final int ARCH_MAX_FIELDS = 48;
    private static final int ARCH_AREA_PER_FIELD = 200;
    private static final int ARCH_MIN_SEPARATION = 6;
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

    private enum DensityProfile {
        ORDINARY,
        ARCH,
        DENSE
    }

    /** Parsed anomaly zone profile: selected types, density profile, contamination tier. */
    private record ZoneProfile(List<AnomalyType> types, DensityProfile density, InfectionTier tier) {
        boolean dense() {
            return density == DensityProfile.DENSE;
        }

        boolean arch() {
            return density == DensityProfile.ARCH;
        }
    }

    /**
     * Parses {@code anomaly_zone_<id>[_<id>...]}, optionally with trailing
     * {@code _arch} or {@code _dense} and {@code _t<1-4>} suffixes in any order.
     * Conflicting density suffixes or a typo reject the whole profile rather than
     * silently dropping a hazard; a missing tier suffix means the default tier 1.
     */
    private static ZoneProfile parseProfile(String regionType) {
        List<AnomalyType> empty = List.of();
        if (regionType == null) {
            return new ZoneProfile(empty, DensityProfile.ORDINARY, InfectionTier.DEFAULT);
        }
        String normalized = regionType.trim().toLowerCase(Locale.ROOT);
        if (!normalized.startsWith("anomaly_zone_")) {
            return new ZoneProfile(empty, DensityProfile.ORDINARY, InfectionTier.DEFAULT);
        }
        String token = normalized.substring("anomaly_zone_".length());
        DensityProfile density = DensityProfile.ORDINARY;
        boolean sawDense = false;
        boolean sawArch = false;
        InfectionTier tier = InfectionTier.DEFAULT;
        boolean stripped = true;
        while (stripped) {
            stripped = false;
            if (token.endsWith(DENSE_SUFFIX)) {
                token = token.substring(0, token.length() - DENSE_SUFFIX.length());
                sawDense = true;
                density = DensityProfile.DENSE;
                stripped = true;
            }
            if (token.endsWith(ARCH_SUFFIX)) {
                token = token.substring(0, token.length() - ARCH_SUFFIX.length());
                sawArch = true;
                density = DensityProfile.ARCH;
                stripped = true;
            }
            Matcher tierMatcher = TIER_SUFFIX.matcher(token);
            if (tierMatcher.find()) {
                tier = InfectionTier.values()[Integer.parseInt(tierMatcher.group(1)) - 1];
                token = token.substring(0, tierMatcher.start());
                stripped = true;
            }
        }
        if (sawDense && sawArch) {
            return new ZoneProfile(empty, DensityProfile.ORDINARY, InfectionTier.DEFAULT);
        }
        Set<AnomalyType> types = new LinkedHashSet<>();
        for (String id : token.split("_", -1)) {
            AnomalyType type = AnomalyType.fromId(id);
            // Reject the entire profile on a typo rather than silently dropping a hazard.
            if (type == null) {
                return new ZoneProfile(empty, DensityProfile.ORDINARY, InfectionTier.DEFAULT);
            }
            types.add(type);
        }
        return new ZoneProfile(List.copyOf(types), density, tier);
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
     * True for major dangerous anomaly zones (dense or moderate {@code _arch}
     * arch-anomalies, or tier 2+ fields) eligible to harbor standing artefacts
     * outside blowouts.
     */
    public static boolean isArchAnomalyZone(String regionType) {
        ZoneProfile profile = parseProfile(regionType);
        return !profile.types().isEmpty()
                && (profile.dense() || profile.arch() || profile.tier().requiredLevel() >= 2);
    }

    private static int separationFor(ZoneRegion zone) {
        ZoneProfile profile = parseProfile(zone.type());
        if (profile.types().isEmpty()) {
            return MIN_SEPARATION;
        }
        return switch (profile.density()) {
            case DENSE -> DENSE_MIN_SEPARATION;
            case ARCH -> ARCH_MIN_SEPARATION;
            case ORDINARY -> MIN_SEPARATION;
        };
    }

    private static double contourArea(ZoneRegion zone) {
        if (zone.shape() == ZoneRegion.Shape.POLYGON) {
            double twiceArea = 0.0D;
            List<BlockPos> points = zone.polygon();
            for (int i = 0; i < points.size(); i++) {
                BlockPos a = points.get(i), b = points.get((i + 1) % points.size());
                twiceArea += (double) a.getX() * b.getZ() - (double) b.getX() * a.getZ();
            }
            return Math.abs(twiceArea) / 2.0D;
        }
        if (zone.shape() == ZoneRegion.Shape.CHUNKS) {
            return zone.chunkCount() * 256.0D;
        }
        return (double) zone.sizeX() * zone.sizeZ();
    }

    private static final class ActiveField {
        final ZoneRegion region;
        final AnomalyType type;
        final InfectionTier tier;
        final long expireGameTime;
        final boolean clustered;

        ActiveField(ZoneRegion region, AnomalyType type, InfectionTier tier, long expireGameTime) {
            this(region, type, tier, expireGameTime, false);
        }

        ActiveField(ZoneRegion region, AnomalyType type, InfectionTier tier,
                    long expireGameTime, boolean clustered) {
            this.region = region;
            this.type = type;
            this.tier = tier == null ? InfectionTier.DEFAULT : tier;
            this.expireGameTime = expireGameTime;
            this.clustered = clustered;
        }
    }

    private static final class ZoneRuntime {
        final ZoneRegion zone;
        final List<AnomalyType> types;
        final InfectionTier tier;
        final String dimensionId;
        final List<ActiveField> fields = new ArrayList<>();
        final List<DynamicRaidHazards.ExposureZone> clusters = new ArrayList<>();
        final List<DynamicRaidHazards.ExposureZone> radiationPockets = new ArrayList<>();
        boolean raidSeeded;
        long nextCheckGameTime = Long.MIN_VALUE;

        /** Empty types mean a raid-boundary population, with dynamic clusters, pockets and singles. */
        ZoneRuntime(ZoneRegion zone, List<AnomalyType> types, InfectionTier tier) {
            this.zone = zone;
            this.types = List.copyOf(types);
            this.tier = tier == null ? InfectionTier.DEFAULT : tier;
            this.dimensionId = zone.dimensionId();
        }
    }

    /**
     * Blowout aftermath for the raid area: tears up every dynamic cluster,
     * floating radiation pocket and temporary field in active raid boundaries
     * and re-seeds them with a fresh layout. When nobody is inside a raid
     * boundary (everyone is sheltered at base), old raid runtimes are simply
     * cleared so distant chunks are not loaded until the next raid deploy.
     */
    public static void regenerateRaid(ServerLevel level) {
        String dimensionId = level.dimension().location().toString();
        List<ZoneRegion> activeBoundaries = occupiedRaidBoundaries(level, dimensionId);
        if (activeBoundaries.isEmpty()) {
            if (clearAllRaidRuntimes(dimensionId)) {
                broadcast(level.getServer());
            }
            return;
        }
        boolean anomalySurge = ActiveRaidState.current().isAnomalySurge();
        for (ZoneRegion boundary : activeBoundaries) {
            int locationTier = locationTierForBoundary(boundary.id());
            regenerateRaidRuntime(level, boundary, locationTier, anomalySurge);
        }
        broadcast(level.getServer());
    }

    /**
     * Raid-start generator for one deployed boundary: replaces its dynamic
     * anomaly clusters, floating radiation pockets and wandering singles with
     * a fresh per-raid layout and pushes the snapshot to online players.
     */
    public static void regenerateRaid(ServerLevel level, String boundaryId,
                                      String locationId, RaidModifier modifier) {
        if (level == null || boundaryId == null || boundaryId.isBlank()) {
            return;
        }
        ZoneRegion boundary = ZoneRegionStore.get(level).find(boundaryId).orElse(null);
        if (boundary == null) {
            return;
        }
        int locationTier = locationId != null && !locationId.isBlank()
                ? RaidTier.ratingTier(locationId)
                : locationTierForBoundary(boundaryId);
        boolean anomalySurge = modifier != null && modifier.isAnomalySurge();
        regenerateRaidRuntime(level, boundary, locationTier, anomalySurge);
        broadcast(level.getServer());
    }

    /** Clears dynamic clusters, radiation pockets and wandering fields for a finished raid boundary. */
    public static void clearRaidBoundary(ServerLevel level, String boundaryId) {
        if (level == null || boundaryId == null || boundaryId.isBlank()) {
            return;
        }
        String key = level.dimension().location().toString() + "\nraid:" + boundaryId;
        ZoneRuntime removed = RUNTIMES.remove(key);
        if (removed != null && (!removed.fields.isEmpty() || !removed.clusters.isEmpty()
                || !removed.radiationPockets.isEmpty())) {
            broadcast(level.getServer());
        }
    }

    private static boolean clearAllRaidRuntimes(String dimensionId) {
        int before = RUNTIMES.size();
        RUNTIMES.entrySet().removeIf(entry ->
                entry.getKey().contains("\nraid:")
                        && entry.getValue().dimensionId.equals(dimensionId));
        return RUNTIMES.size() != before;
    }

    private static void regenerateRaidRuntime(ServerLevel level, ZoneRegion boundary,
                                              int locationTier, boolean anomalySurge) {
        String dimensionId = level.dimension().location().toString();
        String key = dimensionId + "\nraid:" + boundary.id();
        ZoneRuntime runtime = RUNTIMES.computeIfAbsent(key,
                id -> new ZoneRuntime(boundary, List.of(), InfectionTier.DEFAULT));

        for (ActiveField removed : runtime.fields) {
            announceGone(level, removed);
        }
        runtime.fields.clear();
        runtime.clusters.clear();
        runtime.radiationPockets.clear();
        runtime.raidSeeded = true;
        runtime.nextCheckGameTime = level.getGameTime() + RAID_RECHECK_PERIOD;

        RaidAnomalyLayoutStore store = RaidAnomalyLayoutStore.get(level);
        RaidAnomalyLayoutStore.RaidLayout layout = store.getOrCreate(
                dimensionId, boundary.id(),
                (epoch, serial) -> planRaidLayout(level, boundary, locationTier, epoch, serial));
        applyRaidLayout(level, runtime, layout, anomalySurge);
    }

    private static void applyRaidLayout(ServerLevel level, ZoneRuntime runtime,
                                        RaidAnomalyLayoutStore.RaidLayout layout,
                                        boolean anomalySurge) {
        for (RaidAnomalyLayoutStore.ClusterPlan plan : layout.clusters(anomalySurge)) {
            runtime.clusters.add(plan.zone());
            for (RaidAnomalyLayoutStore.FieldPlan fieldPlan : plan.fields()) {
                runtime.fields.add(toActiveField(fieldPlan));
            }
        }
        runtime.radiationPockets.addAll(layout.pockets(anomalySurge));
        List<RaidAnomalyLayoutStore.FieldPlan> singlePlans = layout.singles(anomalySurge);
        for (RaidAnomalyLayoutStore.FieldPlan plan : singlePlans) {
            runtime.fields.add(toActiveField(plan));
        }
        for (ActiveField created : runtime.fields) {
            AnomalyManager.announceFieldAppearance(level,
                    new AnomalyInstance(created.region, created.type, created.tier));
        }
    }

    private static ActiveField toActiveField(RaidAnomalyLayoutStore.FieldPlan plan) {
        return new ActiveField(plan.region(), plan.type(), plan.tier(), Long.MAX_VALUE, plan.clustered());
    }

    private static RaidAnomalyLayoutStore.RaidLayout planRaidLayout(ServerLevel level, ZoneRegion boundary,
                                                                    int locationTier, long epoch, long serial) {
        String dimensionId = level.dimension().location().toString();
        double area = DynamicRaidHazards.boundaryArea(boundary);
        int baseClusters = DynamicRaidHazards.clusterCount(area, false);
        int surgeClusters = DynamicRaidHazards.clusterCount(area, true) - baseClusters;
        int basePockets = DynamicRaidHazards.radiationPocketCount(area);
        int surgePockets = DynamicRaidHazards.surgeExtraRadiationPocketCount(area);
        int baseSingles = DynamicRaidHazards.wanderingSingleCount(area);
        int surgeSingles = DynamicRaidHazards.surgeExtraWanderingSingleCount(area);

        RaidLayoutPlan plan = new RaidLayoutPlan(level, boundary, locationTier, serial,
                protectedRegions(level), authoredAnomalyZones(level, dimensionId));

        plan.planClusters(baseClusters);
        int plannedBaseClusters = plan.clusters.size();
        plan.planClusters(surgeClusters);
        plan.planPockets(basePockets);
        int plannedBasePockets = plan.pockets.size();
        plan.planPockets(surgePockets);
        plan.planSingles(baseSingles);
        int plannedBaseSingles = plan.singles.size();
        plan.planSingles(surgeSingles);

        return new RaidAnomalyLayoutStore.RaidLayout(
                dimensionId, boundary.id(), epoch, serial,
                List.copyOf(plan.clusters.subList(0, plannedBaseClusters)),
                List.copyOf(plan.clusters.subList(plannedBaseClusters, plan.clusters.size())),
                List.copyOf(plan.pockets.subList(0, plannedBasePockets)),
                List.copyOf(plan.pockets.subList(plannedBasePockets, plan.pockets.size())),
                List.copyOf(plan.singles.subList(0, plannedBaseSingles)),
                List.copyOf(plan.singles.subList(plannedBaseSingles, plan.singles.size())));
    }

    /**
     * Rolls the complete regular + Anomaly Surge layout for one raid boundary
     * once per blowout epoch. Placement still respects terrain, safe zones and
     * player positions at planning time, but the finished result is persisted
     * so every later entry uses exactly the same coordinates and types.
     */
    private static final class RaidLayoutPlan {
        final ServerLevel level;
        final ZoneRegion boundary;
        final String dimensionId;
        final String boundaryId;
        final int locationTier;
        final long serial;
        final List<ZoneRegion> protectedRegions;
        final List<ZoneRegion> authoredAnomalyZones;
        final Random rng;
        final List<RaidAnomalyLayoutStore.ClusterPlan> clusters = new ArrayList<>();
        final List<DynamicRaidHazards.ExposureZone> clusterZones = new ArrayList<>();
        final List<DynamicRaidHazards.ExposureZone> pockets = new ArrayList<>();
        final List<RaidAnomalyLayoutStore.FieldPlan> singles = new ArrayList<>();
        final List<RaidAnomalyLayoutStore.FieldPlan> allFields = new ArrayList<>();
        int clusterCounter;
        int fieldCounter;
        int pocketCounter;
        int singleCounter;

        RaidLayoutPlan(ServerLevel level, ZoneRegion boundary, int locationTier, long serial,
                       List<ZoneRegion> protectedRegions, List<ZoneRegion> authoredAnomalyZones) {
            this.level = level;
            this.boundary = boundary;
            this.dimensionId = level.dimension().location().toString();
            this.boundaryId = boundary.id();
            this.locationTier = locationTier;
            this.serial = serial;
            this.protectedRegions = protectedRegions;
            this.authoredAnomalyZones = authoredAnomalyZones;
            this.rng = new Random(level.random.nextLong());
        }

        void planClusters(int targetClusters) {
            if (targetClusters <= 0) {
                return;
            }
            List<AnomalyType> plannedTypes = DynamicRaidHazards.pickClusterTypes(rng, targetClusters);
            int minX = boundary.min().getX() + BORDER_MARGIN;
            int maxX = boundary.max().getX() - BORDER_MARGIN;
            int minZ = boundary.min().getZ() + BORDER_MARGIN;
            int maxZ = boundary.max().getZ() - BORDER_MARGIN;
            if (maxX <= minX || maxZ <= minZ) {
                return;
            }
            int spanX = maxX - minX + 1;
            int spanZ = maxZ - minZ + 1;
            SurfaceProbe probe = chunkSurfaceProbe(level);

            for (AnomalyType type : plannedTypes) {
                for (int attempt = 0; attempt < 40; attempt++) {
                    int radius = DynamicRaidHazards.rollClusterRadius(rng);
                    int cx = minX + rng.nextInt(spanX);
                    int cz = minZ + rng.nextInt(spanZ);
                    if (!isValidDynamicCenter(level, boundary, dimensionId, cx, cz, radius,
                            protectedRegions, authoredAnomalyZones)) {
                        continue;
                    }
                    if (!clearOfClusters(clusterZones, cx, cz, DynamicRaidHazards.CLUSTER_SPACING)) {
                        continue;
                    }

                    InfectionTier tier = DynamicRaidHazards.rollTier(rng, locationTier);
                    int fieldTarget = DynamicRaidHazards.rollClusterFieldTarget(rng, radius);
                    List<RaidAnomalyLayoutStore.FieldPlan> placed =
                            planClusterFields(probe, cx, cz, radius, type, tier, fieldTarget);
                    if (placed.size() < DynamicRaidHazards.MIN_CLUSTER_FIELDS) {
                        continue;
                    }

                    int minSurfaceY = Integer.MAX_VALUE;
                    int maxSurfaceY = Integer.MIN_VALUE;
                    for (RaidAnomalyLayoutStore.FieldPlan fieldPlan : placed) {
                        int fy = fieldPlan.region().min().getY();
                        if (fy < minSurfaceY) minSurfaceY = fy;
                        if (fy > maxSurfaceY) maxSurfaceY = fy;
                    }
                    int minY = minSurfaceY - DynamicRaidHazards.SURFACE_BELOW_PAD;
                    int maxY = maxSurfaceY + DynamicRaidHazards.SURFACE_ABOVE_PAD;
                    String clusterId = "dyn_cluster_" + boundaryId + "_l" + serial + "c" + (++clusterCounter);
                    DynamicRaidHazards.ExposureZone zone = DynamicRaidHazards.ExposureZone.cluster(
                            clusterId, dimensionId, boundaryId, cx, cz, radius, minY, maxY, type, tier);
                    clusters.add(new RaidAnomalyLayoutStore.ClusterPlan(zone, placed));
                    clusterZones.add(zone);
                    allFields.addAll(placed);
                    break;
                }
            }
        }

        private List<RaidAnomalyLayoutStore.FieldPlan> planClusterFields(SurfaceProbe probe,
                                                                         int cx, int cz, int radius,
                                                                         AnomalyType type, InfectionTier tier,
                                                                         int targetFields) {
            List<RaidAnomalyLayoutStore.FieldPlan> placed = new ArrayList<>(targetFields);
            List<ZoneRegion> placedRegions = new ArrayList<>(targetFields);
            double maxOffset = Math.max(2.0D, radius - 2.0D);
            double sepSqr = DynamicRaidHazards.CLUSTER_FIELD_SEPARATION
                    * DynamicRaidHazards.CLUSTER_FIELD_SEPARATION;
            int maxAttempts = targetFields * 12;

            for (int attempt = 0; attempt < maxAttempts && placed.size() < targetFields; attempt++) {
                double angle = rng.nextDouble() * Math.PI * 2.0D;
                double dist = Math.sqrt(rng.nextDouble()) * maxOffset;
                int fx = cx + (int) Math.round(Math.cos(angle) * dist);
                int fz = cz + (int) Math.round(Math.sin(angle) * dist);
                BlockPos probePos = new BlockPos(fx, boundary.min().getY(), fz);
                if (!boundary.containsHorizontal(dimensionId, probePos)
                        || intersectsProtected(protectedRegions, dimensionId, probePos)
                        || com.raidpack.world.RaidSpawnSafety.protectedEntry(level, probePos)
                        || com.raidpack.world.RaidSpawnSafety.protectedCharacterSpawn(level, probePos)) {
                    continue;
                }
                if (tooCloseToRegions(placedRegions, fx, fz, sepSqr)) {
                    continue;
                }
                int surface = probe.height(fx, fz);
                if (surface <= level.getMinBuildHeight() + 1 || surface >= level.getMaxBuildHeight() - 2) {
                    continue;
                }
                BlockPos landing = new BlockPos(fx, surface, fz);
                if (type != AnomalyType.KISSEL
                        && (!level.getFluidState(landing).isEmpty()
                        || !level.getFluidState(landing.below()).isEmpty())) {
                    continue;
                }
                int half = 1 + rng.nextInt(2);
                if (!isTreeFreeSpot(probe, fx, surface, fz,
                        level.getMinBuildHeight(), level.getMaxBuildHeight(), type, half)) {
                    continue;
                }
                String id = "az_" + boundaryId + "_l" + serial + "_c" + (++fieldCounter);
                ZoneRegion field = new ZoneRegion(id, "anomaly_" + type.id(), dimensionId,
                        new BlockPos(fx - half, surface, fz - half),
                        new BlockPos(fx + half, surface + FIELD_HEIGHT, fz + half));
                placed.add(new RaidAnomalyLayoutStore.FieldPlan(type, tier, field, true));
                placedRegions.add(field);
            }
            return placed;
        }

        void planPockets(int targetPockets) {
            if (targetPockets <= 0) {
                return;
            }
            int minX = boundary.min().getX() + BORDER_MARGIN;
            int maxX = boundary.max().getX() - BORDER_MARGIN;
            int minZ = boundary.min().getZ() + BORDER_MARGIN;
            int maxZ = boundary.max().getZ() - BORDER_MARGIN;
            if (maxX <= minX || maxZ <= minZ) {
                return;
            }
            int spanX = maxX - minX + 1;
            int spanZ = maxZ - minZ + 1;
            PocketTerrainProbe probe = chunkPocketTerrainProbe(level);

            for (int index = 0; index < targetPockets; index++) {
                for (int attempt = 0; attempt < 96; attempt++) {
                    int radius = DynamicRaidHazards.rollPocketRadius(rng);
                    int cx = minX + rng.nextInt(spanX);
                    int cz = minZ + rng.nextInt(spanZ);
                    if (!isValidDynamicCenter(level, boundary, dimensionId, cx, cz, radius,
                            protectedRegions, authoredAnomalyZones)) {
                        continue;
                    }
                    if (!clearOfClusters(pockets, cx, cz, DynamicRaidHazards.POCKET_SPACING)) {
                        continue;
                    }
                    if (!clearOfCircleEdges(clusterZones, cx, cz, radius,
                            DynamicRaidHazards.POCKET_CLUSTER_CLEARANCE)) {
                        continue;
                    }
                    PocketVerticalBounds bounds = evaluatePocketFootprint(probe, cx, cz, radius);
                    if (bounds == null) {
                        continue;
                    }
                    InfectionTier tier = DynamicRaidHazards.rollTier(rng, locationTier);
                    String id = "dyn_rad_" + boundaryId + "_l" + serial + "p" + (++pocketCounter);
                    pockets.add(DynamicRaidHazards.ExposureZone.radiationPocket(
                            id, dimensionId, boundaryId, cx, cz, radius, bounds.minY(), bounds.maxY(), tier));
                    break;
                }
            }
        }

        void planSingles(int targetSingles) {
            int placed = 0;
            int attempts = SPAWN_ATTEMPTS_PER_TICK * 5;
            while (placed < targetSingles && attempts-- > 0) {
                RaidAnomalyLayoutStore.FieldPlan created = planSingle();
                if (created != null) {
                    singles.add(created);
                    allFields.add(created);
                    placed++;
                }
            }
        }

        private RaidAnomalyLayoutStore.FieldPlan planSingle() {
            int minX = boundary.min().getX() + BORDER_MARGIN;
            int maxX = boundary.max().getX() - BORDER_MARGIN;
            int minZ = boundary.min().getZ() + BORDER_MARGIN;
            int maxZ = boundary.max().getZ() - BORDER_MARGIN;
            if (maxX < minX || maxZ < minZ) {
                return null;
            }
            int spanX = maxX - minX + 1;
            int spanZ = maxZ - minZ + 1;
            SurfaceProbe probe = chunkSurfaceProbe(level);
            for (int attempt = 0; attempt < 4; attempt++) {
                int x = minX + rng.nextInt(spanX);
                int z = minZ + rng.nextInt(spanZ);
                BlockPos position = new BlockPos(x, boundary.min().getY(), z);
                if (!boundary.containsHorizontal(dimensionId, position)
                        || intersectsProtected(protectedRegions, dimensionId, position)
                        || intersectsHorizontal(authoredAnomalyZones, dimensionId, position)
                        || insideAnyExposure(clusterZones, dimensionId, x + 0.5D, z + 0.5D, 6.0D)
                        || com.raidpack.world.RaidSpawnSafety.protectedEntry(level, position)
                        || com.raidpack.world.RaidSpawnSafety.protectedCharacterSpawn(level, position)
                        || tooCloseToPlayer(level, x, z)
                        || tooCloseToPlanFields(allFields, boundary, x, z)) {
                    continue;
                }
                int surface = probe.height(x, z);
                int half = 1 + rng.nextInt(2);
                AnomalyType spawnedType = AnomalyType.values()[rng.nextInt(AnomalyType.values().length)];
                if (!isTreeFreeSpot(probe, x, surface, z,
                        level.getMinBuildHeight(), level.getMaxBuildHeight(), spawnedType, half)) {
                    continue;
                }
                String id = "az_" + boundaryId + "_l" + serial + "_s" + (++singleCounter);
                ZoneRegion field = new ZoneRegion(id, "anomaly_" + spawnedType.id(), dimensionId,
                        new BlockPos(x - half, surface, z - half),
                        new BlockPos(x + half, surface + FIELD_HEIGHT, z + half));
                return new RaidAnomalyLayoutStore.FieldPlan(
                        spawnedType, InfectionTier.DEFAULT, field, false);
            }
            return null;
        }
    }

    enum PocketColumnKind {
        NATURAL_GROUND,
        NATURAL_ROCK,
        FLUID,
        BUILDING_OR_ROOF,
        INVALID
    }

    record PocketColumnSample(int surfaceY, PocketColumnKind kind) { }

    record PocketVerticalBounds(int minY, int maxY) { }

    interface PocketTerrainProbe {
        PocketColumnSample sample(int x, int z);
    }

    /**
     * Evaluates a full circular footprint (plus an outer clearance ring) to ensure
     * dynamic radiation pockets only land on continuous open terrain — never on
     * roofs, bus stops, shelters, concrete yards, cliffs or open water.
     */
    static PocketVerticalBounds evaluatePocketFootprint(PocketTerrainProbe probe, int cx, int cz, int radius) {
        PocketColumnSample center = probe.sample(cx, cz);
        if (center == null || center.kind() != PocketColumnKind.NATURAL_GROUND) {
            return null;
        }
        int minGroundY = center.surfaceY();
        int maxGroundY = center.surfaceY();
        int interiorCount = 1;
        int naturalCount = 1;

        double innerR = Math.max(2.0D, radius * 0.45D);
        for (int i = 0; i < 8; i++) {
            double a = (Math.PI * 2.0D * i) / 8.0D;
            int sx = cx + (int) Math.round(Math.cos(a) * innerR);
            int sz = cz + (int) Math.round(Math.sin(a) * innerR);
            PocketColumnSample s = probe.sample(sx, sz);
            if (s == null || s.kind() == PocketColumnKind.BUILDING_OR_ROOF
                    || s.kind() == PocketColumnKind.INVALID || s.kind() == PocketColumnKind.FLUID) {
                return null;
            }
            interiorCount++;
            if (s.kind() == PocketColumnKind.NATURAL_GROUND) {
                naturalCount++;
            }
            if (s.surfaceY() < minGroundY) minGroundY = s.surfaceY();
            if (s.surfaceY() > maxGroundY) maxGroundY = s.surfaceY();
        }

        double edgeR = Math.max(3.0D, radius * 0.85D);
        for (int i = 0; i < 12; i++) {
            double a = (Math.PI * 2.0D * i) / 12.0D;
            int sx = cx + (int) Math.round(Math.cos(a) * edgeR);
            int sz = cz + (int) Math.round(Math.sin(a) * edgeR);
            PocketColumnSample s = probe.sample(sx, sz);
            if (s == null || s.kind() == PocketColumnKind.BUILDING_OR_ROOF
                    || s.kind() == PocketColumnKind.INVALID || s.kind() == PocketColumnKind.FLUID) {
                return null;
            }
            interiorCount++;
            if (s.kind() == PocketColumnKind.NATURAL_GROUND) {
                naturalCount++;
            }
            if (s.surfaceY() < minGroundY) minGroundY = s.surfaceY();
            if (s.surfaceY() > maxGroundY) maxGroundY = s.surfaceY();
        }

        // Require at least ~85% soft natural ground across the circle so isolated boulders pass
        // while stone ruins or cobbled platforms are rejected.
        if (naturalCount * 20 < interiorCount * 17) {
            return null;
        }
        if (maxGroundY - minGroundY > DynamicRaidHazards.MAX_POCKET_RELIEF_SPAN) {
            return null;
        }

        // Outer clearance ring keeps the field edge away from walls, bus stops and roofs.
        double clearanceR = radius + DynamicRaidHazards.POCKET_EDGE_CLEARANCE;
        for (int i = 0; i < 12; i++) {
            double a = (Math.PI * 2.0D * i) / 12.0D + (Math.PI / 12.0D);
            int sx = cx + (int) Math.round(Math.cos(a) * clearanceR);
            int sz = cz + (int) Math.round(Math.sin(a) * clearanceR);
            PocketColumnSample s = probe.sample(sx, sz);
            if (s == null || s.kind() == PocketColumnKind.BUILDING_OR_ROOF
                    || s.kind() == PocketColumnKind.INVALID) {
                return null;
            }
        }

        return new PocketVerticalBounds(
                minGroundY - DynamicRaidHazards.SURFACE_BELOW_PAD,
                maxGroundY + DynamicRaidHazards.SURFACE_ABOVE_PAD);
    }

    private static PocketTerrainProbe chunkPocketTerrainProbe(ServerLevel level) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int minBuild = level.getMinBuildHeight();
        int maxBuild = level.getMaxBuildHeight();
        return (x, z) -> {
            var chunk = level.getChunk(x >> 4, z >> 4);
            int topBlockY = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15);
            if (topBlockY <= minBuild + 1 || topBlockY >= maxBuild - 2) {
                return new PocketColumnSample(minBuild, PocketColumnKind.INVALID);
            }
            int groundBlockY = Integer.MIN_VALUE;
            BlockState groundState = null;
            // Descend past tree logs, foliage and soft ground plants while catching overhead
            // roofs, props, cables or frames along the column.
            for (int y = Math.min(maxBuild - 1, topBlockY + 2); y >= minBuild + 1; y--) {
                BlockState state = chunk.getBlockState(cursor.set(x, y, z));
                if (state.isAir()) {
                    continue;
                }
                if (isTreeFoliageOrTrunk(state)) {
                    continue;
                }
                if (!state.getFluidState().isEmpty()) {
                    return new PocketColumnSample(y + 1, PocketColumnKind.FLUID);
                }
                if (isManMadeBlock(state)) {
                    return new PocketColumnSample(y + 1, PocketColumnKind.BUILDING_OR_ROOF);
                }
                if (!state.blocksMotion()) {
                    continue;
                }
                groundBlockY = y;
                groundState = state;
                break;
            }
            if (groundState == null || groundBlockY <= minBuild + 1 || groundBlockY >= maxBuild - 2) {
                return new PocketColumnSample(minBuild, PocketColumnKind.INVALID);
            }
            // Reject roofs, canopies, bridges and earth-covered bunkers by checking for air
            // cavities (1..4 blocks down) or buried architectural slabs (1..3 blocks down).
            for (int depth = 1; depth <= 4; depth++) {
                int by = groundBlockY - depth;
                if (by < minBuild) {
                    break;
                }
                BlockState below = chunk.getBlockState(cursor.set(x, by, z));
                if (!below.blocksMotion() && below.getFluidState().isEmpty()) {
                    return new PocketColumnSample(groundBlockY + 1, PocketColumnKind.BUILDING_OR_ROOF);
                }
                if (depth <= 3 && isManMadeBlock(below)) {
                    return new PocketColumnSample(groundBlockY + 1, PocketColumnKind.BUILDING_OR_ROOF);
                }
            }
            int surfaceY = groundBlockY + 1;
            if (isNaturalGround(groundState)) {
                return new PocketColumnSample(surfaceY, PocketColumnKind.NATURAL_GROUND);
            }
            if (isNaturalRock(groundState)) {
                return new PocketColumnSample(surfaceY, PocketColumnKind.NATURAL_ROCK);
            }
            return new PocketColumnSample(surfaceY, PocketColumnKind.BUILDING_OR_ROOF);
        };
    }

    private static boolean isTreeFoliageOrTrunk(BlockState state) {
        return state.is(BlockTags.LOGS) || state.is(BlockTags.LEAVES)
                || state.getBlock() instanceof LeavesBlock;
    }

    private static boolean isNaturalGround(BlockState state) {
        if (state.is(BlockTags.DIRT)
                || state.is(BlockTags.SAND)
                || state.is(Blocks.GRAVEL)
                || state.is(Blocks.DIRT_PATH)
                || state.is(Blocks.FARMLAND)
                || state.is(Blocks.MYCELIUM)
                || state.is(Blocks.SOUL_SAND)
                || state.is(Blocks.SOUL_SOIL)) {
            return true;
        }
        SoundType sound = state.getSoundType();
        return sound == SoundType.GRASS || sound == SoundType.GRAVEL || sound == SoundType.SAND
                || sound == SoundType.MUD || sound == SoundType.ROOTED_DIRT || sound == SoundType.MOSS;
    }

    private static boolean isNaturalRock(BlockState state) {
        return state.is(Blocks.STONE)
                || state.is(Blocks.ANDESITE)
                || state.is(Blocks.DIORITE)
                || state.is(Blocks.GRANITE)
                || state.is(Blocks.DEEPSLATE)
                || state.is(Blocks.TUFF);
    }

    private static boolean isManMadeBlock(BlockState state) {
        if (state.is(BlockTags.PLANKS)
                || state.is(BlockTags.SLABS)
                || state.is(BlockTags.STAIRS)
                || state.is(BlockTags.WOODEN_SLABS)
                || state.is(BlockTags.WOODEN_STAIRS)
                || state.is(BlockTags.FENCES)
                || state.is(BlockTags.FENCE_GATES)
                || state.is(BlockTags.WALLS)
                || state.is(BlockTags.DOORS)
                || state.is(BlockTags.TRAPDOORS)
                || state.is(BlockTags.STONE_BRICKS)
                || state.is(BlockTags.TERRACOTTA)
                || state.is(BlockTags.WOOL)
                || state.is(BlockTags.WOOL_CARPETS)
                || state.is(BlockTags.RAILS)
                || state.is(BlockTags.CLIMBABLE)
                || state.is(BlockTags.ALL_SIGNS)
                || state.is(BlockTags.BEDS)
                || state.is(BlockTags.IMPERMEABLE)
                || state.is(BlockTags.BUTTONS)
                || state.is(BlockTags.PRESSURE_PLATES)
                || state.is(BlockTags.BANNERS)
                // In Project Y's resource pack, snow blocks render as asphalt roads and clay as damp concrete.
                || state.is(BlockTags.SNOW)
                || state.is(Blocks.CLAY)) {
            return true;
        }
        ResourceLocation key = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        return isManMadeBlockId(key == null ? "" : key.toString());
    }

    /** Pure ID classifier for architectural/modded building blocks (unit-testable offline). */
    static boolean isManMadeBlockId(String blockId) {
        if (blockId == null || blockId.isEmpty()) {
            return false;
        }
        String id = blockId.toLowerCase(Locale.ROOT);
        if (id.startsWith("framedblocks:") || id.startsWith("zcraft_decorations:") || id.startsWith("raidpack:")) {
            return true;
        }
        if (id.contains("framed") || id.contains("concrete") || id.contains("brick")
                || id.contains("plank") || id.contains("slab") || id.contains("stair")
                || id.contains("glass") || id.contains("pane") || id.contains("iron")
                || id.contains("copper") || id.contains("metal") || id.contains("steel")
                || id.contains("fence") || id.contains("wall") || id.contains("door")
                || id.contains("bars") || id.contains("chain") || id.contains("lantern")
                || id.contains("lamp") || id.contains("torch") || id.contains("cable")
                || id.contains("wire") || id.contains("pipe") || id.contains("roof")
                || id.contains("tile") || id.contains("crate") || id.contains("barrel")
                || id.contains("bunker") || id.contains("asphalt") || id.contains("road")
                || id.contains("pavement") || id.contains("carpet") || id.contains("wool")
                || id.contains("terracotta") || id.contains("glazed") || id.contains("polished")
                || id.contains("smooth_stone") || id.contains("chiseled") || id.contains("cut_")
                || id.contains("scaffold") || id.contains("ladder") || id.contains("rail")
                || id.contains("anvil") || id.contains("chest") || id.contains("furnace")
                || id.contains("table") || id.contains("bed") || id.contains("sign")
                || id.contains("banner") || id.contains("cobble") || id.contains("obsidian")
                || id.contains("clay") || id.contains("snow")) {
            return true;
        }
        if (!id.startsWith("minecraft:")) {
            // Non-vanilla blocks outside explicitly natural terrain names fail closed as structures.
            return !(id.contains("grass") || id.contains("dirt") || id.contains("soil")
                    || id.contains("mud") || id.contains("sand") || id.contains("gravel")
                    || id.contains("podzol") || id.contains("moss") || id.contains("fern")
                    || id.contains("bush") || id.contains("flower") || id.contains("leaf")
                    || id.contains("leaves") || id.contains("log"));
        }
        return false;
    }

    private static SurfaceProbe chunkSurfaceProbe(ServerLevel level) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        return new SurfaceProbe() {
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
    }

    private static boolean isValidDynamicCenter(ServerLevel level, ZoneRegion boundary,
                                                String dimensionId, int cx, int cz, int radius,
                                                List<ZoneRegion> protectedRegions,
                                                List<ZoneRegion> authoredAnomalyZones) {
        int y = boundary.min().getY();
        BlockPos centerPos = new BlockPos(cx, y, cz);
        if (!boundary.containsHorizontal(dimensionId, centerPos)
                || !boundary.containsHorizontal(dimensionId, new BlockPos(cx + radius, y, cz))
                || !boundary.containsHorizontal(dimensionId, new BlockPos(cx - radius, y, cz))
                || !boundary.containsHorizontal(dimensionId, new BlockPos(cx, y, cz + radius))
                || !boundary.containsHorizontal(dimensionId, new BlockPos(cx, y, cz - radius))) {
            return false;
        }
        if (com.raidpack.world.RaidSpawnSafety.protectedEntry(level, centerPos)
                || com.raidpack.world.RaidSpawnSafety.protectedCharacterSpawn(level, centerPos)) {
            return false;
        }
        double pad = radius + DynamicRaidHazards.PROTECTED_EDGE_PADDING;
        if (nearAnyRegion(protectedRegions, dimensionId, cx + 0.5D, cz + 0.5D, pad)
                || nearAnyRegion(authoredAnomalyZones, dimensionId, cx + 0.5D, cz + 0.5D, pad)) {
            return false;
        }
        double playerClear = radius + DynamicRaidHazards.PLAYER_EDGE_CLEARANCE;
        double playerClearSqr = playerClear * playerClear;
        for (ServerPlayer player : level.players()) {
            double dx = player.getX() - (cx + 0.5D);
            double dz = player.getZ() - (cz + 0.5D);
            if (dx * dx + dz * dz < playerClearSqr) {
                return false;
            }
        }
        return true;
    }

    private static boolean nearAnyRegion(List<ZoneRegion> regions, String dimensionId,
                                         double x, double z, double maxDistance) {
        for (ZoneRegion region : regions) {
            if (Double.isFinite(region.horizontalDistanceWithin(dimensionId, x, z, maxDistance))) {
                return true;
            }
        }
        return false;
    }

    private static boolean intersectsHorizontal(List<ZoneRegion> regions, String dimensionId, BlockPos pos) {
        for (ZoneRegion region : regions) {
            if (region.containsHorizontal(dimensionId, pos)) {
                return true;
            }
        }
        return false;
    }

    private static boolean insideAnyExposure(List<DynamicRaidHazards.ExposureZone> zones,
                                             String dimensionId, double x, double z, double pad) {
        for (DynamicRaidHazards.ExposureZone zone : zones) {
            if (Double.isFinite(zone.horizontalDistanceWithin(dimensionId, x, z, pad))) {
                return true;
            }
        }
        return false;
    }

    private static boolean clearOfClusters(List<DynamicRaidHazards.ExposureZone> existing,
                                           int cx, int cz, double minCenterSpacing) {
        for (DynamicRaidHazards.ExposureZone other : existing) {
            if (!DynamicRaidHazards.circlesClear(cx, cz, other.centerX(), other.centerZ(), minCenterSpacing)) {
                return false;
            }
        }
        return true;
    }

    private static boolean clearOfCircleEdges(List<DynamicRaidHazards.ExposureZone> existing,
                                              int cx, int cz, int radius, double extraClearance) {
        for (DynamicRaidHazards.ExposureZone other : existing) {
            double minDist = radius + other.radius() + extraClearance;
            if (!DynamicRaidHazards.circlesClear(cx, cz, other.centerX(), other.centerZ(), minDist)) {
                return false;
            }
        }
        return true;
    }

    private static boolean tooCloseToRegions(List<ZoneRegion> fields, int x, int z, double minDistSqr) {
        for (ZoneRegion field : fields) {
            double fx = (field.min().getX() + field.max().getX()) * 0.5D;
            double fz = (field.min().getZ() + field.max().getZ()) * 0.5D;
            double dx = fx - x;
            double dz = fz - z;
            if (dx * dx + dz * dz < minDistSqr) {
                return true;
            }
        }
        return false;
    }

    private static boolean tooCloseToPlanFields(List<RaidAnomalyLayoutStore.FieldPlan> fields,
                                                ZoneRegion boundary, int x, int z) {
        int separation = separationFor(boundary);
        double minDistSqr = (double) separation * separation;
        for (RaidAnomalyLayoutStore.FieldPlan field : fields) {
            ZoneRegion region = field.region();
            double fx = (region.min().getX() + region.max().getX()) * 0.5D;
            double fz = (region.min().getZ() + region.max().getZ()) * 0.5D;
            double dx = fx - x;
            double dz = fz - z;
            if (dx * dx + dz * dz < minDistSqr) {
                return true;
            }
        }
        return false;
    }

    private static int locationTierForBoundary(String boundaryId) {
        for (RaidLocations.Location location : RaidLocations.ALL) {
            if (location.boundaryId().equals(boundaryId)) {
                return RaidTier.ratingTier(location.id());
            }
        }
        return 1;
    }

    private static List<ZoneRegion> authoredAnomalyZones(ServerLevel level, String dimensionId) {
        List<ZoneRegion> result = new ArrayList<>();
        for (ZoneRegion region : ZoneRegionStore.get(level).all()) {
            if (region.dimensionId().equals(dimensionId)
                    && !zoneAnomalyTypes(region.type()).isEmpty()) {
                result.add(region);
            }
        }
        return result;
    }

    private static List<ZoneRegion> occupiedRaidBoundaries(ServerLevel level, String dimensionId) {
        List<ZoneRegion> result = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (ZoneRegion region : ZoneRegionStore.get(level).all()) {
            if (region.type().equals("raid")
                    && region.dimensionId().equals(dimensionId)
                    && playerInsideBoundary(level, region, dimensionId)
                    && seen.add(region.id())) {
                result.add(region);
            }
        }
        return result;
    }

    /**
     * Keeps the dynamic raid hazard population alive between blowouts: seeds
     * the raid boundary runtime lazily (free-roam entry, server restart, runtime
     * wipe) while somebody is inside the raid boundary. Returns the current raid
     * field set of the dimension for the simulation loop.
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
        if (!runtime.raidSeeded && now >= runtime.nextCheckGameTime) {
            int locationTier = locationTierForBoundary(boundary.id());
            boolean anomalySurge = ActiveRaidState.current().isAnomalySurge();
            regenerateRaidRuntime(level, boundary, locationTier, anomalySurge);
            broadcast(level.getServer());
        }
        return snapshot(runtime);
    }

    /** Currently active raid-boundary fields (clustered + wandering) of one dimension. */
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

    /** Non-clustered wandering raid fields of one dimension (for blowout aftermath). */
    public static List<AnomalyInstance> wanderingRaidInstances(String dimensionId) {
        List<AnomalyInstance> instances = new ArrayList<>();
        for (Map.Entry<String, ZoneRuntime> entry : RUNTIMES.entrySet()) {
            if (!entry.getKey().contains("\nraid:")
                    || !entry.getValue().dimensionId.equals(dimensionId)) {
                continue;
            }
            for (ActiveField field : entry.getValue().fields) {
                if (!field.clustered) {
                    instances.add(new AnomalyInstance(field.region, field.type, field.tier));
                }
            }
        }
        return instances;
    }

    /** Non-clustered wandering raid fields belonging to one raid boundary. */
    public static List<AnomalyInstance> wanderingRaidInstances(String dimensionId, String boundaryId) {
        if (dimensionId == null || boundaryId == null || boundaryId.isBlank()) {
            return List.of();
        }
        ZoneRuntime runtime = RUNTIMES.get(dimensionId + "\nraid:" + boundaryId);
        if (runtime == null) {
            return List.of();
        }
        List<AnomalyInstance> instances = new ArrayList<>();
        for (ActiveField field : runtime.fields) {
            if (!field.clustered) {
                instances.add(new AnomalyInstance(field.region, field.type, field.tier));
            }
        }
        return instances;
    }

    /** All active dynamic contamination footprints (clusters + floating radiation pockets) in one dimension. */
    public static List<DynamicRaidHazards.ExposureZone> dynamicExposureZones(String dimensionId) {
        List<DynamicRaidHazards.ExposureZone> zones = new ArrayList<>();
        for (Map.Entry<String, ZoneRuntime> entry : RUNTIMES.entrySet()) {
            if (!entry.getKey().contains("\nraid:")
                    || !entry.getValue().dimensionId.equals(dimensionId)) {
                continue;
            }
            zones.addAll(entry.getValue().clusters);
            zones.addAll(entry.getValue().radiationPockets);
        }
        return zones;
    }

    /** All active dynamic anomaly clusters in one dimension (for hazard index and artefacts). */
    public static List<DynamicRaidHazards.ExposureZone> dynamicClusters(String dimensionId) {
        List<DynamicRaidHazards.ExposureZone> clusters = new ArrayList<>();
        for (Map.Entry<String, ZoneRuntime> entry : RUNTIMES.entrySet()) {
            if (!entry.getKey().contains("\nraid:")
                    || !entry.getValue().dimensionId.equals(dimensionId)) {
                continue;
            }
            clusters.addAll(entry.getValue().clusters);
        }
        return clusters;
    }

    /** Active dynamic anomaly clusters belonging to one raid boundary. */
    public static List<DynamicRaidHazards.ExposureZone> dynamicClusters(String dimensionId, String boundaryId) {
        if (dimensionId == null || boundaryId == null || boundaryId.isBlank()) {
            return List.of();
        }
        ZoneRuntime runtime = RUNTIMES.get(dimensionId + "\nraid:" + boundaryId);
        return runtime == null ? List.of() : List.copyOf(runtime.clusters);
    }

    /** Currently active fields of one authored anomaly zone in one dimension. */
    public static List<AnomalyInstance> zoneInstances(String dimensionId, String zoneId) {
        if (dimensionId == null || zoneId == null || zoneId.isBlank()) {
            return List.of();
        }
        ZoneRuntime runtime = RUNTIMES.get(dimensionId + "\n" + zoneId);
        return runtime == null ? List.of() : snapshot(runtime);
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
        ZoneProfile profile = parseProfile(zone.type());
        if (!profile.types().isEmpty() && profile.dense()) {
            double area = contourArea(zone);
            return Math.max(DENSE_MIN_FIELDS,
                    Math.min(DENSE_MAX_FIELDS, (int) (area / DENSE_AREA_PER_FIELD)));
        }
        if (!profile.types().isEmpty() && profile.arch()) {
            double area = contourArea(zone);
            return Math.max(ARCH_MIN_FIELDS,
                    Math.min(ARCH_MAX_FIELDS, (int) (area / ARCH_AREA_PER_FIELD)));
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
            if (!zone.containsHazard(dimensionId, new BlockPos(x, surface, z))) {
                continue;
            }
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
        int separation = separationFor(runtime.zone);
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

    private static List<DynamicExposureSyncPacket.Entry> dynamicExposureData() {
        List<DynamicExposureSyncPacket.Entry> entries = new ArrayList<>();
        for (Map.Entry<String, ZoneRuntime> entry : RUNTIMES.entrySet()) {
            if (!entry.getKey().contains("\nraid:")) {
                continue;
            }
            ZoneRuntime runtime = entry.getValue();
            for (DynamicRaidHazards.ExposureZone zone : runtime.clusters) {
                entries.add(toExposureEntry(zone));
            }
            for (DynamicRaidHazards.ExposureZone zone : runtime.radiationPockets) {
                entries.add(toExposureEntry(zone));
            }
        }
        return entries;
    }

    private static DynamicExposureSyncPacket.Entry toExposureEntry(DynamicRaidHazards.ExposureZone zone) {
        return new DynamicExposureSyncPacket.Entry(
                zone.infectionType().id(),
                zone.anomalyType() == null ? "" : zone.anomalyType().id(),
                zone.dimensionId(),
                zone.centerX(),
                zone.centerZ(),
                zone.radius(),
                zone.minY(),
                zone.maxY(),
                zone.tier().ordinal());
    }

    /** Pushes point placements, spawned fields and dynamic contamination footprints to every online player. */
    public static void broadcast(MinecraftServer server) {
        if (server == null) {
            return;
        }
        AnomalyFieldSyncPacket fieldPacket = new AnomalyFieldSyncPacket(fieldData(server));
        DynamicExposureSyncPacket exposurePacket = new DynamicExposureSyncPacket(dynamicExposureData());
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ModNetworking.sendToPlayer(player, fieldPacket);
            ModNetworking.sendToPlayer(player, exposurePacket);
        }
    }

    public static void sendTo(ServerPlayer player) {
        if (player == null || player.getServer() == null) {
            return;
        }
        ModNetworking.sendToPlayer(player, new AnomalyFieldSyncPacket(fieldData(player.getServer())));
        ModNetworking.sendToPlayer(player, new DynamicExposureSyncPacket(dynamicExposureData()));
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
