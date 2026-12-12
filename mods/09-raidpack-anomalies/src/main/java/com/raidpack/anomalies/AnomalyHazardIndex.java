package com.raidpack.anomalies;

import com.raidpack.region.ZoneRegion;
import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.function.BiPredicate;

/**
 * Immutable, Minecraft-tick-safe spatial snapshot of anomaly hazards in one
 * dimension. Separates authored anomaly-zone footprints (large areas that
 * virtual routes and POIs must stay clear of) from individual anomaly fields
 * (single traps/auras that active pathfinding and combat steering route around).
 */
public final class AnomalyHazardIndex {
    public static final AnomalyHazardIndex EMPTY = new AnomalyHazardIndex("", List.of(), List.of());

    private final String dimensionId;
    private final List<ZoneRegion> zones;
    private final List<ZoneRegion> fields;

    public AnomalyHazardIndex(String dimensionId, List<ZoneRegion> zones, List<ZoneRegion> fields) {
        this.dimensionId = dimensionId == null ? "" : dimensionId;
        this.zones = zones == null ? List.of() : List.copyOf(zones);
        this.fields = fields == null ? List.of() : List.copyOf(fields);
    }

    public boolean isEmpty() {
        return zones.isEmpty() && fields.isEmpty();
    }

    public boolean hasZones() {
        return !zones.isEmpty();
    }

    /** Whether (x, z) lies inside or within {@code margin} blocks of any anomaly zone or individual field. */
    public boolean containsAny(int x, int z, int margin) {
        if (isEmpty()) return false;
        int pad = Math.max(0, margin);
        return matchesAny(zones, x, z, pad) || matchesAny(fields, x, z, pad);
    }

    /** Whether (x, z) lies inside or within {@code margin} blocks of an authored anomaly zone footprint. */
    public boolean containsZone(int x, int z, int margin) {
        if (zones.isEmpty()) return false;
        return matchesAny(zones, x, z, Math.max(0, margin));
    }

    /** Whether (x, z) lies inside or within {@code margin} blocks of an individual anomaly field. */
    public boolean containsField(int x, int z, int margin) {
        if (fields.isEmpty()) return false;
        return matchesAny(fields, x, z, Math.max(0, margin));
    }

    /** Whether the straight 2D segment crosses any anomaly hazard (zone or individual field). */
    public boolean segmentCrossesAny(double x0, double z0, double x1, double z1, int margin, double step) {
        if (isEmpty()) return false;
        return segmentCrosses(x0, z0, x1, z1, Math.max(0, margin), step, false);
    }

    /** Whether the straight 2D segment crosses an authored anomaly zone footprint. */
    public boolean segmentCrossesZone(double x0, double z0, double x1, double z1, int margin, double step) {
        if (zones.isEmpty()) return false;
        return segmentCrosses(x0, z0, x1, z1, Math.max(0, margin), step, true);
    }

    /**
     * Concentric ring search for the nearest column outside anomaly hazards
     * (all hazards when {@code zonesOnly} is false, or authored anomaly zones
     * when true) that also satisfies {@code accept}.
     */
    public int[] nearestSafePoint(int startX, int startZ, int margin, int maxRadius, int step,
                                  boolean zonesOnly, BiPredicate<Integer, Integer> accept) {
        int pad = Math.max(0, margin);
        int stride = Math.max(1, step);
        if (!blocked(startX, startZ, pad, zonesOnly) && (accept == null || accept.test(startX, startZ))) {
            return new int[]{startX, startZ};
        }
        int[] best = null;
        double bestDistSqr = Double.MAX_VALUE;
        for (int radius = stride; radius <= maxRadius; radius += stride) {
            int samples = Math.max(12, Math.min(36, (int) Math.round((2.0 * Math.PI * radius) / Math.max(2.0, stride))));
            for (int i = 0; i < samples; i++) {
                double angle = (2.0 * Math.PI * i) / samples;
                int x = startX + (int) Math.round(Math.cos(angle) * radius);
                int z = startZ + (int) Math.round(Math.sin(angle) * radius);
                if (blocked(x, z, pad, zonesOnly)) continue;
                if (accept != null && !accept.test(x, z)) continue;
                double dx = x - startX;
                double dz = z - startZ;
                double distSqr = dx * dx + dz * dz;
                if (distSqr < bestDistSqr) {
                    bestDistSqr = distSqr;
                    best = new int[]{x, z};
                }
            }
            if (best != null) return best;
        }
        return null;
    }

    private boolean blocked(int x, int z, int pad, boolean zonesOnly) {
        return zonesOnly ? containsZone(x, z, pad) : containsAny(x, z, pad);
    }

    private boolean segmentCrosses(double x0, double z0, double x1, double z1, int pad,
                                   double step, boolean zonesOnly) {
        double dx = x1 - x0;
        double dz = z1 - z0;
        double length = Math.hypot(dx, dz);
        double sampleStep = Math.max(0.5D, step);
        int samples = Math.max(1, (int) Math.ceil(length / sampleStep));
        for (int i = 0; i <= samples; i++) {
            double t = i / (double) samples;
            int bx = (int) Math.floor(x0 + dx * t);
            int bz = (int) Math.floor(z0 + dz * t);
            if (blocked(bx, bz, pad, zonesOnly)) {
                return true;
            }
        }
        return false;
    }

    private boolean matchesAny(List<ZoneRegion> regions, int x, int z, int margin) {
        BlockPos.MutableBlockPos cursor = null;
        for (int i = 0, size = regions.size(); i < size; i++) {
            ZoneRegion region = regions.get(i);
            if (region.shape() == ZoneRegion.Shape.CHUNKS) {
                if (cursor == null) cursor = new BlockPos.MutableBlockPos();
                if (containsChunks(region, cursor, x, z, margin)) return true;
                continue;
            }
            BlockPos min = region.min();
            BlockPos max = region.max();
            if (x < min.getX() - margin || x > max.getX() + margin
                    || z < min.getZ() - margin || z > max.getZ() + margin) {
                continue;
            }
            if (region.shape() == ZoneRegion.Shape.BOX) {
                return true;
            }
            // POLYGON: exact interior test, then exact distance to polygon edges for margin > 0.
            if (cursor == null) cursor = new BlockPos.MutableBlockPos();
            cursor.set(x, min.getY(), z);
            if (region.containsHorizontal(dimensionId, cursor)) {
                return true;
            }
            if (margin > 0 && withinPolygonMargin(region.polygon(), x + 0.5D, z + 0.5D, margin)) {
                return true;
            }
        }
        return false;
    }

    private boolean containsChunks(ZoneRegion region, BlockPos.MutableBlockPos cursor, int x, int z, int margin) {
        cursor.set(x, 0, z);
        if (region.containsHorizontal(dimensionId, cursor)) return true;
        if (margin <= 0) return false;
        return region.containsHorizontal(dimensionId, cursor.set(x + margin, 0, z))
                || region.containsHorizontal(dimensionId, cursor.set(x - margin, 0, z))
                || region.containsHorizontal(dimensionId, cursor.set(x, 0, z + margin))
                || region.containsHorizontal(dimensionId, cursor.set(x, 0, z - margin));
    }

    private static boolean withinPolygonMargin(List<BlockPos> polygon, double px, double pz, int margin) {
        int count = polygon.size();
        if (count < 2) return false;
        double limitSqr = (double) margin * margin;
        for (int i = 0, prev = count - 1; i < count; prev = i++) {
            BlockPos a = polygon.get(prev);
            BlockPos b = polygon.get(i);
            double ax = a.getX() + 0.5D;
            double az = a.getZ() + 0.5D;
            double bx = b.getX() + 0.5D;
            double bz = b.getZ() + 0.5D;
            if (pointToSegmentSqr(px, pz, ax, az, bx, bz) <= limitSqr) {
                return true;
            }
        }
        return false;
    }

    private static double pointToSegmentSqr(double px, double pz, double ax, double az, double bx, double bz) {
        double abx = bx - ax;
        double abz = bz - az;
        double lenSqr = abx * abx + abz * abz;
        if (lenSqr <= 1.0E-9D) {
            double dx = px - ax;
            double dz = pz - az;
            return dx * dx + dz * dz;
        }
        double t = ((px - ax) * abx + (pz - az) * abz) / lenSqr;
        if (t < 0.0D) t = 0.0D;
        else if (t > 1.0D) t = 1.0D;
        double cx = ax + abx * t;
        double cz = az + abz * t;
        double dx = px - cx;
        double dz = pz - cz;
        return dx * dx + dz * dz;
    }
}
