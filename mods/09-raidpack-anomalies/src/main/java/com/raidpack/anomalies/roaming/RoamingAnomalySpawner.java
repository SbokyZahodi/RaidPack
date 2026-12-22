package com.raidpack.anomalies.roaming;

import com.raidpack.anomalies.AnomalyGround;
import com.raidpack.anomalies.AnomalyManager;
import com.raidpack.region.ZoneRegion;
import com.raidpack.world.ActiveRaidState;
import com.raidpack.region.ZoneRegionStore;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Populates active raid boundaries and authored {@code roaming_<type>} regions
 * with roaming predator anomalies, keeping clear of safe zones, extraction points,
 * static anomaly fields, water, and initial player spawn positions.
 */
public final class RoamingAnomalySpawner {
    private static final int CHECK_INTERVAL_TICKS = 100;
    private static final double MIN_PLAYER_SPAWN_DIST_SQR = 32.0D * 32.0D;
    private static final double MIN_PREDATOR_SPACING_SQR = 42.0D * 42.0D;
    private static final long RAID_LIFETIME_TICKS = 20L * 60L * 18L; // 18 minutes before respawn rotation

    private static final Map<String, Set<String>> SEEDED_BOUNDARIES = new HashMap<>();
    private static final Map<String, Set<String>> AUTHORED_SPAWNED = new HashMap<>();

    private RoamingAnomalySpawner() {
    }

    /** Called when a raid begins or refreshes after a blowout. */
    public static void regenerateRaid(ServerLevel level, String boundaryId) {
        regenerateRaid(level, boundaryId, ActiveRaidState.current().isAnomalySurge());
    }

    /** Re-seeds a raid boundary, adding extra roaming predators during Anomaly Surge. */
    public static void regenerateRaid(ServerLevel level, String boundaryId, boolean anomalySurge) {
        if (level == null || boundaryId == null || boundaryId.isEmpty()) {
            return;
        }
        String dim = level.dimension().location().toString();
        RoamingAnomalyManager.clearDimension(level, false, boundaryId);
        SEEDED_BOUNDARIES.computeIfAbsent(dim, ignored -> new HashSet<>()).remove(boundaryId);
        ZoneRegion boundary = findBoundary(level, dim, boundaryId);
        if (boundary != null) {
            seedBoundary(level, dim, boundary, anomalySurge);
            SEEDED_BOUNDARIES.computeIfAbsent(dim, ignored -> new HashSet<>()).add(boundaryId);
        }
    }

    /** Clears non-persistent roaming predators belonging to a finished raid boundary. */
    public static void clearRaidBoundary(ServerLevel level, String boundaryId) {
        if (level == null || boundaryId == null || boundaryId.isEmpty()) {
            return;
        }
        String dim = level.dimension().location().toString();
        RoamingAnomalyManager.clearDimension(level, false, boundaryId);
        Set<String> set = SEEDED_BOUNDARIES.get(dim);
        if (set != null) {
            set.remove(boundaryId);
        }
    }

    static void resetAll() {
        SEEDED_BOUNDARIES.clear();
        AUTHORED_SPAWNED.clear();
    }

    static void tickLevel(ServerLevel level) {
        if (level.getGameTime() % CHECK_INTERVAL_TICKS != 0L) {
            return;
        }
        if (level.players().isEmpty()) {
            return;
        }
        String dim = level.dimension().location().toString();
        ensureAuthoredPredators(level, dim);

        // Lazily seed any occupied raid boundary that does not yet have predators.
        Set<String> seeded = SEEDED_BOUNDARIES.computeIfAbsent(dim, ignored -> new HashSet<>());
        for (ZoneRegion region : ZoneRegionStore.get(level).all()) {
            if (!region.dimensionId().equals(dim) || !"raid".equalsIgnoreCase(region.type())) {
                continue;
            }
            if (!anyPlayerInRegion(level, dim, region)) {
                continue;
            }
            if (!seeded.contains(region.id())) {
                seedBoundary(level, dim, region, ActiveRaidState.current().isAnomalySurge());
                seeded.add(region.id());
            }
        }
    }

    private static void ensureAuthoredPredators(ServerLevel level, String dim) {
        Set<String> spawnedIds = AUTHORED_SPAWNED.computeIfAbsent(dim, ignored -> new HashSet<>());
        for (ZoneRegion region : ZoneRegionStore.get(level).all()) {
            if (!region.dimensionId().equals(dim)) {
                continue;
            }
            RoamingAnomalyType type = RoamingAnomalyType.resolveRegionType(region.type());
            if (type == null || spawnedIds.contains(region.id())) {
                continue;
            }
            double cx = region.min().getX() + region.sizeX() * 0.5D;
            double cz = region.min().getZ() + region.sizeZ() * 0.5D;
            BlockPos col = BlockPos.containing(cx, region.min().getY(), cz);
            if (!level.hasChunkAt(col)) {
                continue;
            }
            double leash = Math.max(24.0D, Math.max(region.sizeX(), region.sizeZ()) * 0.6D);
            RoamingAnomalyManager.spawn(level, type, new Vec3(cx, region.min().getY(), cz),
                    leash, region.id(), true, Long.MAX_VALUE);
            spawnedIds.add(region.id());
        }
    }

    /**
     * Roaming predators per type: small sector 1, large sector 2; Anomaly Surge
     * adds one more of every type so roaming threats are clearly more common.
     */
    public static int predatorCountPerType(double areaSqBlocks, boolean anomalySurge) {
        int base = areaSqBlocks >= 180_000.0D ? 2 : 1;
        return anomalySurge ? base + 1 : base;
    }

    private static void seedBoundary(ServerLevel level, String dim, ZoneRegion boundary, boolean anomalySurge) {
        double area = (double) boundary.sizeX() * boundary.sizeZ();
        int perType = predatorCountPerType(area, anomalySurge);
        RandomSource random = level.random;
        List<Vec3> chosen = new ArrayList<>();
        for (RoamingAnomalyInstance existing : RoamingAnomalyManager.activeInDimension(dim)) {
            chosen.add(existing.pos());
        }

        for (RoamingAnomalyType type : RoamingAnomalyType.values()) {
            for (int n = 0; n < perType; n++) {
                Vec3 spot = findSpawnSpot(level, dim, boundary, type, chosen, random);
                if (spot != null) {
                    RoamingAnomalyManager.spawn(level, type, spot, 44.0D, boundary.id(),
                            false, RAID_LIFETIME_TICKS);
                    chosen.add(spot);
                }
            }
        }
    }

    private static Vec3 findSpawnSpot(ServerLevel level, String dim, ZoneRegion boundary,
                                      RoamingAnomalyType type, List<Vec3> existing, RandomSource random) {
        int minX = boundary.min().getX() + 12;
        int minZ = boundary.min().getZ() + 12;
        int spanX = Math.max(1, boundary.sizeX() - 24);
        int spanZ = Math.max(1, boundary.sizeZ() - 24);

        for (int attempt = 0; attempt < 48; attempt++) {
            double x = minX + random.nextInt(spanX) + 0.5D;
            double z = minZ + random.nextInt(spanZ) + 0.5D;
            int bx = (int) Math.floor(x);
            int bz = (int) Math.floor(z);
            if (!level.hasChunk(bx >> 4, bz >> 4)) {
                continue;
            }
            if (!boundary.containsHorizontal(dim, new BlockPos(bx, boundary.min().getY(), bz))) {
                continue;
            }
            if (RoamingAnomalyPhysics.isInProtectedZone(level, x, z)) {
                continue;
            }
            double openGround = AnomalyGround.openGroundInSlice(level, bx, bz, Integer.MIN_VALUE, Integer.MAX_VALUE);
            if (!Double.isFinite(openGround) || openGround <= level.getMinBuildHeight() + 2) {
                continue;
            }
            int topY = (int) Math.floor(openGround);
            if (AnomalyManager.insideHazardFast(level, bx, topY, bz, 6)) {
                continue;
            }
            double groundY = RoamingAnomalyPhysics.sampleGround(level, x, z, openGround);
            if (!RoamingAnomalyPhysics.hasClearSpace(level, x, groundY, z)) {
                continue;
            }
            // Mole prefers natural soft earth territory so it can patrol and hunt organically.
            if (type == RoamingAnomalyType.MOLE && !RoamingAnomalyPhysics.isSoftGroundAt(level, x, z, groundY)) {
                continue;
            }
            Vec3 candidate = new Vec3(x, groundY, z);
            if (tooCloseToPlayers(level, candidate) || tooCloseToOthers(existing, candidate)) {
                continue;
            }
            return candidate;
        }
        return null;
    }

    private static boolean tooCloseToPlayers(ServerLevel level, Vec3 pos) {
        for (ServerPlayer player : level.players()) {
            if (player.position().distanceToSqr(pos) < MIN_PLAYER_SPAWN_DIST_SQR) {
                return true;
            }
        }
        return false;
    }

    private static boolean tooCloseToOthers(List<Vec3> existing, Vec3 pos) {
        for (Vec3 other : existing) {
            double dx = other.x - pos.x;
            double dz = other.z - pos.z;
            if (dx * dx + dz * dz < MIN_PREDATOR_SPACING_SQR) {
                return true;
            }
        }
        return false;
    }

    private static boolean anyPlayerInRegion(ServerLevel level, String dim, ZoneRegion region) {
        for (ServerPlayer player : level.players()) {
            if (region.containsHorizontal(dim, player.blockPosition())) {
                return true;
            }
        }
        return false;
    }

    private static ZoneRegion findBoundary(ServerLevel level, String dim, String boundaryId) {
        for (ZoneRegion region : ZoneRegionStore.get(level).all()) {
            if (region.dimensionId().equals(dim) && region.id().equals(boundaryId)) {
                return region;
            }
        }
        return null;
    }
}
