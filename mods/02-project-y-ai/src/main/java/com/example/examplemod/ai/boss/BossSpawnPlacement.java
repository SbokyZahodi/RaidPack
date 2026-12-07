package com.example.examplemod.ai.boss;

import com.example.examplemod.anomalies.AnomalyManager;
import com.example.examplemod.region.ZoneRegion;
import com.example.examplemod.region.ZoneRegionStore;
import com.example.examplemod.world.RaidLocations;
import com.example.examplemod.world.RaidSpawnSafety;
import com.example.examplemod.world.StandingSurface;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Boss placement in terrain preloaded by the raid entry transaction.
 * The full squad is validated before the covered transition reveals the field.
 */
final class BossSpawnPlacement {
    private static final int CENTER_ATTEMPTS = 48;
    private static final int NEARBY_ATTEMPTS = 49;
    private static final double MIN_PLAYER_DISTANCE = 32;
    /** Local formation offsets, rotated per encounter. Index 0 is the leader. */
    private static final double[][] FORMATION = {
            {0, 0}, {-4, -3}, {4, -3}, {-4, 4}, {4, 4}, {-6, 0}, {6, 0}, {0, 6}, {0, -6}
    };

    record Squad(List<Vec3> points) {
        Vec3 leader() {
            return points.get(0);
        }
    }

    private BossSpawnPlacement() {
    }

    static Squad find(ServerLevel level, RaidLocations.Location location,
                      BossDefinition.Zone zone, int guardCount, RandomSource random) {
        if (guardCount < 0 || guardCount + 1 > FORMATION.length) {
            throw new IllegalArgumentException("Unsupported boss guard count: " + guardCount);
        }
        ZoneRegion boundary = ZoneRegionStore.get(level).find(location.boundaryId()).orElse(null);
        if (boundary == null) {
            return null;
        }
        List<ZoneRegion> protectedZones = protectedZones(level);
        int rotation = random.nextInt(4);
        for (int attempt = 0; attempt < CENTER_ATTEMPTS; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double distance = Math.sqrt(random.nextDouble()) * zone.radius();
            int x = zone.x() + (int) Math.round(Math.cos(angle) * distance);
            int z = zone.z() + (int) Math.round(Math.sin(angle) * distance);
            Vec3 center = ground(level, x + 0.5, z + 0.5);
            if (center == null || !allowed(level, boundary, protectedZones, BlockPos.containing(center), zone)) {
                continue;
            }
            List<Vec3> points = new ArrayList<>(guardCount + 1);
            points.add(center);
            boolean complete = true;
            for (int guard = 1; guard <= guardCount; guard++) {
                double[] offset = rotate(FORMATION[guard], rotation);
                Vec3 point = nearby(level, center, offset[0], offset[1], boundary, protectedZones, zone, points);
                if (point == null) {
                    complete = false;
                    break;
                }
                points.add(point);
            }
            if (complete) {
                return new Squad(List.copyOf(points));
            }
        }
        return null;
    }

    private static double[] rotate(double[] offset, int quarterTurns) {
        double x = offset[0];
        double z = offset[1];
        for (int turn = 0; turn < quarterTurns; turn++) {
            double next = x;
            x = -z;
            z = next;
        }
        return new double[]{x, z};
    }

    private static Vec3 nearby(ServerLevel level, Vec3 center, double dx, double dz,
                               ZoneRegion boundary, List<ZoneRegion> protectedZones,
                               BossDefinition.Zone zone, List<Vec3> placed) {
        int[] offsets = {0, 1, -1, 2, -2, 3, -3};
        for (int attempt = 0; attempt < NEARBY_ATTEMPTS; attempt++) {
            double x = center.x + dx + offsets[attempt % offsets.length];
            double z = center.z + dz + offsets[(attempt / offsets.length) % offsets.length];
            Vec3 point = ground(level, x, z);
            if (point == null || Math.abs(point.y - center.y) > 3) {
                continue;
            }
            BlockPos pos = BlockPos.containing(point);
            if (!allowed(level, boundary, protectedZones, pos, zone)) {
                continue;
            }
            if (Math.hypot(point.x - center.x, point.z - center.z) > 8) {
                continue;
            }
            boolean crowded = false;
            for (Vec3 other : placed) {
                if (other.distanceToSqr(point) < 2.25) {
                    crowded = true;
                    break;
                }
            }
            if (!crowded) {
                return point;
            }
        }
        return null;
    }

    private static Vec3 ground(ServerLevel level, double x, double z) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        if (!level.hasChunk(bx >> 4, bz >> 4)) {
            return null;
        }
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
        var found = StandingSurface.find(level, x, y, z, 0.8, 2).position();
        return found == null ? null : new Vec3(found.x(), found.y(), found.z());
    }

    private static boolean allowed(ServerLevel level, ZoneRegion boundary, List<ZoneRegion> protectedZones,
                                   BlockPos pos, BossDefinition.Zone zone) {
        String dimensionId = level.dimension().location().toString();
        if (!level.getWorldBorder().isWithinBounds(pos)
                || !boundary.containsHorizontal(dimensionId, pos)
                || AnomalyManager.insideHazard(level, pos)
                || RaidSpawnSafety.protectedEntry(level, pos)) {
            return false;
        }
        double dx = pos.getX() + 0.5 - zone.x();
        double dz = pos.getZ() + 0.5 - zone.z();
        if (dx * dx + dz * dz > Math.pow(zone.radius() + 8, 2)) {
            return false;
        }
        for (ZoneRegion region : protectedZones) {
            if (region.containsHorizontal(dimensionId, pos)) {
                return false;
            }
        }
        for (var player : level.players()) {
            if (!player.isSpectator()
                    && player.distanceToSqr(pos.getX() + 0.5, player.getY(), pos.getZ() + 0.5)
                    < MIN_PLAYER_DISTANCE * MIN_PLAYER_DISTANCE) {
                return false;
            }
        }
        return true;
    }

    private static List<ZoneRegion> protectedZones(ServerLevel level) {
        String dimensionId = level.dimension().location().toString();
        List<ZoneRegion> result = new ArrayList<>();
        for (ZoneRegion region : ZoneRegionStore.get(level).all()) {
            if (region.dimensionId().equals(dimensionId)
                    && (region.type().equalsIgnoreCase("safe") || region.type().equalsIgnoreCase("extraction"))) {
                result.add(region);
            }
        }
        return result;
    }
}
