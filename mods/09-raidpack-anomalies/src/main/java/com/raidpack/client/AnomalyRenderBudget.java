package com.raidpack.client;

/** Fixed presentation costs; gameplay and field population do not depend on these limits. */
public final class AnomalyRenderBudget {
    public static final double RANGE = 96.0;
    static final int MAX_VOLUMES = 8;
    static final int MAX_TERRAIN_UPDATES_PER_FRAME = 4;

    private AnomalyRenderBudget() { }

    /** Cheap conservative rejection before terrain/collision sampling. Bounds include the last block. */
    static boolean withinHorizontalRange(double cameraX, double cameraZ, int minX, int minZ, int maxX, int maxZ) {
        double dx = Math.max(0, Math.max(minX - cameraX, cameraX - (maxX + 1.0)));
        double dz = Math.max(0, Math.max(minZ - cameraZ, cameraZ - (maxZ + 1.0)));
        return dx * dx + dz * dz < RANGE * RANGE;
    }

    public static float volumeFade(double distance) {
        return (float) Math.max(0.0, Math.min(1.0, (48.0 - distance) / 16.0));
    }

    /**
     * Scales presentation LOD smoothly when many anomalies are simultaneously in view.
     * The closest fields always keep their native detail; deeper crowd rows degrade progressively.
     */
    static double effectiveDistance(double distance, int visibleRank, int totalVisible) {
        if (totalVisible <= 14 || visibleRank < 10) {
            return distance;
        }
        double slope = totalVisible > 28 ? 2.4 : 1.5;
        return Math.min(RANGE, distance + (visibleRank - 10) * slope);
    }

    static int maxVolumes(int totalVisible) {
        if (totalVisible > 28) return 2;
        if (totalVisible > 14) return 3;
        return 4;
    }

    public static int volumeSlices(double distance) {
        return distance > 24.0 ? 10 : 14;
    }

    public static int volumeStacks(double distance) {
        return distance > 24.0 ? 6 : 9;
    }

    static boolean showSecondaryDetail(double effectiveDistance) {
        return effectiveDistance <= 36.0;
    }

    static int surfaceSteps(double distance) {
        return distance <= 12 ? 40 : distance <= 24 ? 24 : distance <= 44 ? 16 : 8;
    }

    static int liquidBands(int steps) {
        return steps >= 40 ? 12 : steps >= 24 ? 8 : steps >= 16 ? 6 : 4;
    }

    static int steamVeilCount(int steps) {
        return steps >= 40 ? 9 : steps >= 24 ? 5 : steps >= 16 ? 4 : 3;
    }

    static int steamVentCount(int steps) {
        return steps >= 40 ? 5 : steps >= 24 ? 4 : steps >= 16 ? 3 : 2;
    }

    static int steamWispsPerVent(int steps) {
        return steps >= 40 ? 9 : steps >= 24 ? 5 : steps >= 16 ? 4 : 3;
    }

    static int zharkaGroundSegments(int steps) {
        return steps >= 40 ? 24 : steps >= 24 ? 16 : steps >= 16 ? 12 : 8;
    }

    static int zharkaGroundBands(int steps) {
        return steps >= 24 ? 3 : 2;
    }

    static int heatHazeSheets(int steps) {
        return steps >= 40 ? 6 : steps >= 24 ? 4 : steps >= 16 ? 3 : 2;
    }

    static int heatHazeSteps(int steps) {
        return steps >= 40 ? 6 : steps >= 24 ? 5 : steps >= 16 ? 4 : 3;
    }

    static int haloSegments(int steps) {
        return steps >= 40 ? 20 : steps >= 24 ? 16 : steps >= 16 ? 12 : 8;
    }

    static int haloBands(int steps) {
        return steps >= 40 ? 3 : steps >= 16 ? 2 : 1;
    }
}
