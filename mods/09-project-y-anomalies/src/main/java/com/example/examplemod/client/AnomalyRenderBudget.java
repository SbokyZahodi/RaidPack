package com.example.examplemod.client;

/** Fixed presentation costs; gameplay and field population do not depend on these limits. */
final class AnomalyRenderBudget {
    static final double RANGE = 96.0;
    static final int MAX_VOLUMES = 8;

    private AnomalyRenderBudget() { }

    /** Cheap conservative rejection before terrain/collision sampling. Bounds include the last block. */
    static boolean withinHorizontalRange(double cameraX, double cameraZ, int minX, int minZ, int maxX, int maxZ) {
        double dx = Math.max(0, Math.max(minX - cameraX, cameraX - (maxX + 1.0)));
        double dz = Math.max(0, Math.max(minZ - cameraZ, cameraZ - (maxZ + 1.0)));
        return dx * dx + dz * dz < RANGE * RANGE;
    }

    static float volumeFade(double distance) {
        return (float) Math.max(0.0, Math.min(1.0, (48.0 - distance) / 16.0));
    }

    static int surfaceSteps(double distance) {
        return distance <= 16 ? 40 : distance <= 32 ? 24 : distance <= 56 ? 16 : 8;
    }

    static int liquidBands(int steps) {
        return steps >= 40 ? 12 : steps >= 24 ? 8 : steps >= 16 ? 6 : 4;
    }
}
