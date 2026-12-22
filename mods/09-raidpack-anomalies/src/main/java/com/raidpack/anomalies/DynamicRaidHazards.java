package com.raidpack.anomalies;

import com.raidpack.infection.InfectionTier;
import com.raidpack.infection.InfectionType;
import com.raidpack.region.ZoneRegion;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Pure-Java model and placement rules for dynamic per-raid anomaly clusters
 * and floating radiation pockets.
 *
 * <p>Floating contamination pockets without visible anomalies are strictly
 * radiation-only so the terrain never looks contradicted by invisible heat,
 * acid or lore-tied psi zones. Compact dynamic anomaly clusters carry the
 * matching profile contamination of their visible anomaly group (bio for
 * Kissel, thermal for Steam/Lighter, radiation for the rest) and require a
 * minimum cluster density before they are accepted.</p>
 */
public final class DynamicRaidHazards {
    /** Standard continuous contamination dose matching authored anomaly zones. */
    public static final int RADIATION_POCKET_DOSE = 5;
    /** Sentinel bounds used when a dynamic exposure has no vertical restriction (legacy saves/tests). */
    public static final int UNBOUNDED_MIN_Y = Integer.MIN_VALUE;
    public static final int UNBOUNDED_MAX_Y = Integer.MAX_VALUE;
    /** Vertical extent below the lowest sampled ground block of a surface hazard. */
    public static final int SURFACE_BELOW_PAD = 2;
    /** Vertical extent above the highest sampled ground block of a surface hazard. */
    public static final int SURFACE_ABOVE_PAD = 8;
    /** Maximum terrain elevation spread tolerated across a radiation pocket footprint. */
    public static final int MAX_POCKET_RELIEF_SPAN = 10;
    /** Extra clearance outside the pocket radius kept clear of buildings and roofs. */
    public static final int POCKET_EDGE_CLEARANCE = 2;

    /** Minimum placed anomalies required for a dynamic cluster to exist. */
    public static final int MIN_CLUSTER_FIELDS = 4;
    /** Minimum separation between anomaly centers inside one dynamic cluster. */
    public static final double CLUSTER_FIELD_SEPARATION = 4.0D;

    /** Minimum center-to-center spacing between dynamic anomaly clusters. */
    public static final double CLUSTER_SPACING = 65.0D;
    /** Minimum center-to-center spacing between floating radiation pockets. */
    public static final double POCKET_SPACING = 55.0D;
    /** Extra edge clearance between radiation pockets and dynamic clusters. */
    public static final double POCKET_CLUSTER_CLEARANCE = 12.0D;
    /** Edge clearance from authored anomaly zones, safe zones and exits. */
    public static final double PROTECTED_EDGE_PADDING = 8.0D;
    /** Clearance from online players when placing new dynamic hazards. */
    public static final double PLAYER_EDGE_CLEARANCE = 20.0D;

    private static final int CLUSTER_MIN_RADIUS = 10;
    private static final int CLUSTER_MAX_RADIUS = 14;
    private static final int POCKET_MIN_RADIUS = 12;
    private static final int POCKET_MAX_RADIUS = 20;

    private static final double AREA_PER_CLUSTER = 55_000.0D;
    private static final int MIN_CLUSTERS = 4;
    private static final int MAX_CLUSTERS = 11;
    private static final int SURGE_EXTRA_CLUSTERS = 2;

    private static final double AREA_PER_POCKET = 36_000.0D;
    private static final int MIN_POCKETS = 5;
    private static final int MAX_POCKETS = 18;
    private static final double SURGE_EXTRA_POCKET_FRACTION = 0.5D;
    private static final int MIN_SURGE_EXTRA_POCKETS = 3;
    private static final int MAX_SURGE_EXTRA_POCKETS = 8;

    private static final int MIN_WANDERING_SINGLES = 10;
    private static final int MAX_WANDERING_SINGLES = 16;
    private static final double AREA_PER_SINGLE = 45_000.0D;
    private static final double SURGE_EXTRA_SINGLE_FRACTION = 0.5D;
    private static final int MIN_SURGE_EXTRA_SINGLES = 4;
    private static final int MAX_SURGE_EXTRA_SINGLES = 8;

    /**
     * Anomaly types allowed to form dense traversable clusters. Black holes are
     * excluded because packed captures can trap players between neighbors; they
     * still occur among wandering single anomalies.
     */
    public static final List<AnomalyType> CLUSTER_TYPES = List.of(
            AnomalyType.ELECTRA,
            AnomalyType.KISSEL,
            AnomalyType.CAROUSEL,
            AnomalyType.TRAMPOLINE,
            AnomalyType.STEAM,
            AnomalyType.LIGHTER
    );

    private static final int POLYGON_SIDES = 12;

    private DynamicRaidHazards() {
    }

    /**
     * One circular dynamic hazard footprint: either a compact anomaly cluster
     * (non-null {@code anomalyType}, {@code cluster == true}) or a pure
     * floating radiation pocket ({@code anomalyType == null},
     * {@code infectionType == InfectionType.RADIATION}, {@code cluster == false}).
     */
    public record ExposureZone(String id, String dimensionId, String boundaryId,
                               int centerX, int centerZ, int radius,
                               int minY, int maxY,
                               InfectionType infectionType, AnomalyType anomalyType,
                               InfectionTier tier, boolean cluster) {
        public ExposureZone {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("Dynamic exposure id must not be blank");
            }
            if (dimensionId == null || dimensionId.isBlank()) {
                throw new IllegalArgumentException("Dynamic exposure dimension must not be blank");
            }
            boundaryId = boundaryId == null ? "" : boundaryId;
            radius = Math.max(1, radius);
            if (minY > maxY) {
                throw new IllegalArgumentException("Dynamic exposure minY must not exceed maxY");
            }
            tier = tier == null ? InfectionTier.DEFAULT : tier;
            if (cluster) {
                if (anomalyType == null) {
                    throw new IllegalArgumentException("Dynamic cluster requires an anomaly type");
                }
                if (anomalyType == AnomalyType.BLACKHOLE) {
                    throw new IllegalArgumentException("Black holes cannot form dense dynamic clusters");
                }
                infectionType = anomalyType.infectionType();
            } else {
                anomalyType = null;
                infectionType = InfectionType.RADIATION;
            }
            if (infectionType == null) {
                throw new IllegalArgumentException("Dynamic exposure requires an infection channel");
            }
        }

        public static ExposureZone cluster(String id, String dimensionId, String boundaryId,
                                           int centerX, int centerZ, int radius,
                                           AnomalyType anomalyType, InfectionTier tier) {
            return cluster(id, dimensionId, boundaryId, centerX, centerZ, radius,
                    UNBOUNDED_MIN_Y, UNBOUNDED_MAX_Y, anomalyType, tier);
        }

        public static ExposureZone cluster(String id, String dimensionId, String boundaryId,
                                           int centerX, int centerZ, int radius,
                                           int minY, int maxY,
                                           AnomalyType anomalyType, InfectionTier tier) {
            return new ExposureZone(id, dimensionId, boundaryId, centerX, centerZ, radius,
                    minY, maxY,
                    anomalyType == null ? null : anomalyType.infectionType(),
                    anomalyType, tier, true);
        }

        public static ExposureZone radiationPocket(String id, String dimensionId, String boundaryId,
                                                   int centerX, int centerZ, int radius,
                                                   InfectionTier tier) {
            return radiationPocket(id, dimensionId, boundaryId, centerX, centerZ, radius,
                    UNBOUNDED_MIN_Y, UNBOUNDED_MAX_Y, tier);
        }

        public static ExposureZone radiationPocket(String id, String dimensionId, String boundaryId,
                                                   int centerX, int centerZ, int radius,
                                                   int minY, int maxY,
                                                   InfectionTier tier) {
            return new ExposureZone(id, dimensionId, boundaryId, centerX, centerZ, radius,
                    minY, maxY, InfectionType.RADIATION, null, tier, false);
        }

        public int infectionPerTick() {
            return anomalyType != null ? anomalyType.infectionPerTick() : RADIATION_POCKET_DOSE;
        }

        public boolean hasVerticalBounds() {
            return minY > UNBOUNDED_MIN_Y || maxY < UNBOUNDED_MAX_Y;
        }

        public boolean containsVertical(double y) {
            return y >= minY && y <= maxY;
        }

        public boolean contains(String currentDimensionId, double x, double z) {
            if (!dimensionId.equals(currentDimensionId)) {
                return false;
            }
            double dx = x - (centerX + 0.5D);
            double dz = z - (centerZ + 0.5D);
            return dx * dx + dz * dz <= (double) radius * radius;
        }

        /** Height-aware hazard check so surface pockets never leak into underground rooms. */
        public boolean contains(String currentDimensionId, double x, double y, double z) {
            return containsVertical(y) && contains(currentDimensionId, x, z);
        }

        /**
         * Horizontal distance to the circle edge, {@code 0.0} when inside, or
         * {@link Double#POSITIVE_INFINITY} beyond {@code maxDistance}.
         */
        public double horizontalDistanceWithin(String currentDimensionId, double x, double z, double maxDistance) {
            if (!dimensionId.equals(currentDimensionId) || maxDistance < 0.0D || Double.isNaN(maxDistance)) {
                return Double.POSITIVE_INFINITY;
            }
            double dist = Math.hypot(x - (centerX + 0.5D), z - (centerZ + 0.5D)) - radius;
            if (dist <= 0.0D) {
                return 0.0D;
            }
            return dist <= maxDistance ? dist : Double.POSITIVE_INFINITY;
        }

        /** Height-aware proximity distance to the circle edge; infinity outside vertical bounds. */
        public double distanceWithin(String currentDimensionId, double x, double y, double z, double maxDistance) {
            if (!containsVertical(y)) {
                return Double.POSITIVE_INFINITY;
            }
            return horizontalDistanceWithin(currentDimensionId, x, z, maxDistance);
        }

        /** Approximate 12-gon footprint for hazard-index and polygon consumers. */
        public ZoneRegion toPolygonRegion() {
            List<BlockPos> points = new ArrayList<>(POLYGON_SIDES);
            int y = 64;
            for (int i = 0; i < POLYGON_SIDES; i++) {
                double angle = (Math.PI * 2.0D * i) / POLYGON_SIDES;
                int px = centerX + (int) Math.round(Math.cos(angle) * radius);
                int pz = centerZ + (int) Math.round(Math.sin(angle) * radius);
                BlockPos candidate = new BlockPos(px, y, pz);
                if (points.stream().noneMatch(p -> p.getX() == candidate.getX() && p.getZ() == candidate.getZ())) {
                    points.add(candidate);
                }
            }
            String regionType = cluster
                    ? "anomaly_zone_" + anomalyType.id()
                    : "dynamic_radiation";
            return ZoneRegion.polygon(id, regionType, dimensionId, points);
        }
    }

    /** Horizontal area of a raid boundary in square blocks. */
    public static double boundaryArea(ZoneRegion boundary) {
        if (boundary == null) {
            return 0.0D;
        }
        if (boundary.shape() == ZoneRegion.Shape.POLYGON) {
            double twiceArea = 0.0D;
            List<BlockPos> points = boundary.polygon();
            for (int i = 0; i < points.size(); i++) {
                BlockPos a = points.get(i);
                BlockPos b = points.get((i + 1) % points.size());
                twiceArea += (double) a.getX() * b.getZ() - (double) b.getX() * a.getZ();
            }
            return Math.abs(twiceArea) / 2.0D;
        }
        if (boundary.shape() == ZoneRegion.Shape.CHUNKS) {
            return boundary.chunkCount() * 256.0D;
        }
        return (double) boundary.sizeX() * boundary.sizeZ();
    }

    public static int clusterCount(double areaSqBlocks, boolean anomalySurge) {
        int base = clamp((int) Math.round(areaSqBlocks / AREA_PER_CLUSTER), MIN_CLUSTERS, MAX_CLUSTERS);
        return anomalySurge ? base + SURGE_EXTRA_CLUSTERS : base;
    }

    public static int radiationPocketCount(double areaSqBlocks) {
        return clamp((int) Math.round(areaSqBlocks / AREA_PER_POCKET), MIN_POCKETS, MAX_POCKETS);
    }

    public static int surgeExtraRadiationPocketCount(double areaSqBlocks) {
        int base = radiationPocketCount(areaSqBlocks);
        return clamp((int) Math.round(base * SURGE_EXTRA_POCKET_FRACTION),
                MIN_SURGE_EXTRA_POCKETS, MAX_SURGE_EXTRA_POCKETS);
    }

    public static int radiationPocketCount(double areaSqBlocks, boolean anomalySurge) {
        int base = radiationPocketCount(areaSqBlocks);
        return anomalySurge ? base + surgeExtraRadiationPocketCount(areaSqBlocks) : base;
    }

    public static int wanderingSingleCount(double areaSqBlocks) {
        return clamp((int) Math.round(areaSqBlocks / AREA_PER_SINGLE), MIN_WANDERING_SINGLES, MAX_WANDERING_SINGLES);
    }

    public static int surgeExtraWanderingSingleCount(double areaSqBlocks) {
        int base = wanderingSingleCount(areaSqBlocks);
        return clamp((int) Math.round(base * SURGE_EXTRA_SINGLE_FRACTION),
                MIN_SURGE_EXTRA_SINGLES, MAX_SURGE_EXTRA_SINGLES);
    }

    public static int wanderingSingleCount(double areaSqBlocks, boolean anomalySurge) {
        int base = wanderingSingleCount(areaSqBlocks);
        return anomalySurge ? base + surgeExtraWanderingSingleCount(areaSqBlocks) : base;
    }

    public static int rollClusterRadius(Random rng) {
        return CLUSTER_MIN_RADIUS + rng.nextInt(CLUSTER_MAX_RADIUS - CLUSTER_MIN_RADIUS + 1);
    }

    public static int rollClusterFieldTarget(Random rng, int radius) {
        int sizeBonus = Math.max(0, (radius - CLUSTER_MIN_RADIUS) / 2);
        return clamp(6 + sizeBonus + rng.nextInt(3), 6, 10);
    }

    public static int rollPocketRadius(Random rng) {
        return POCKET_MIN_RADIUS + rng.nextInt(POCKET_MAX_RADIUS - POCKET_MIN_RADIUS + 1);
    }

    /**
     * Tier 1 locations stay at tier 1 so rookies are not hard-walled on roads;
     * tier 2+ locations mix tier 1 (~65%) and tier 2 (~35%) dynamic hotspots.
     */
    public static InfectionTier rollTier(Random rng, int locationTier) {
        if (locationTier <= 1) {
            return InfectionTier.TIER_1;
        }
        return rng.nextInt(100) < 35 ? InfectionTier.TIER_2 : InfectionTier.TIER_1;
    }

    /**
     * Picks a balanced variety of cluster anomaly types by cycling shuffled
     * decks so a raid never spawns homogeneous clusters.
     */
    public static List<AnomalyType> pickClusterTypes(Random rng, int count) {
        if (count <= 0) {
            return List.of();
        }
        List<AnomalyType> result = new ArrayList<>(count);
        List<AnomalyType> deck = new ArrayList<>(CLUSTER_TYPES);
        while (result.size() < count) {
            Collections.shuffle(deck, rng);
            for (AnomalyType type : deck) {
                if (result.size() >= count) {
                    break;
                }
                result.add(type);
            }
        }
        return List.copyOf(result);
    }

    public static boolean circlesClear(int x1, int z1, int x2, int z2, double minCenterDistance) {
        double dx = x1 - x2;
        double dz = z1 - z2;
        return dx * dx + dz * dz >= minCenterDistance * minCenterDistance;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
