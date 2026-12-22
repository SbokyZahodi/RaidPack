package com.raidpack.ai.mutant;

/**
 * Pure 3D territory containment rules for underground facility mutants (e.g. NII Agroprom lab
 * snorks and bloodsuckers). Keeps them inside the underground complex so surface gunfire,
 * surface targets, and upward stairs never draw them out onto the surface.
 */
public final class UndergroundMutantRules {
    /** Ceiling margin above maxY before a mutant starts returning downward. */
    public static final double CEILING_SOFT_MARGIN = 0.25D;
    /** Hard ceiling margin above maxY that triggers an immediate return to its underground home. */
    public static final double CEILING_HARD_MARGIN = 1.75D;
    /** Horizontal outer buffer outside [minX..maxX+1, minZ..maxZ+1] triggering hard return. */
    public static final double HORIZONTAL_HARD_MARGIN = 3.0D;

    private UndergroundMutantRules() { }

    /** Inclusive block-coordinate 3D territory volume for an underground mutant. */
    public record Bounds(int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {
        public boolean contains(double x, double y, double z) {
            return x >= minX && x <= maxX + 1.0D
                    && y >= minY && y <= maxY + 1.0D
                    && z >= minZ && z <= maxZ + 1.0D;
        }

        public boolean exceedsSoftCeiling(double y) {
            return y > maxY + CEILING_SOFT_MARGIN;
        }

        public boolean isHardBreach(double x, double y, double z) {
            return y > maxY + CEILING_HARD_MARGIN
                    || y < minY - 3.0D
                    || x < minX - HORIZONTAL_HARD_MARGIN
                    || x > maxX + 1.0D + HORIZONTAL_HARD_MARGIN
                    || z < minZ - HORIZONTAL_HARD_MARGIN
                    || z > maxZ + 1.0D + HORIZONTAL_HARD_MARGIN;
        }
    }

    /** Surface/outside targets and gunfire are ignored by underground-bound mutants. */
    public static boolean allowsThreat(Bounds bounds, double threatX, double threatY, double threatZ) {
        return bounds == null || (bounds.contains(threatX, threatY, threatZ) && !bounds.exceedsSoftCeiling(threatY));
    }

    /** Idle wandering must stay strictly inside the underground territory. */
    public static boolean allowsStrollTarget(Bounds bounds, double x, double y, double z) {
        return bounds == null || (bounds.contains(x, y, z) && !bounds.exceedsSoftCeiling(y));
    }

    /** Returns true when a mutant should drop combat and return to its underground home. */
    public static boolean shouldReturnHome(Bounds bounds, double x, double y, double z) {
        return bounds != null && (!bounds.contains(x, y, z) || bounds.exceedsSoftCeiling(y));
    }

    /** True once a returning underground mutant is safely back inside its comfortable interior margin. */
    public static boolean safeInsideInterior(Bounds bounds, double x, double y, double z) {
        if (bounds == null) return true;
        return x >= bounds.minX() + 0.5D && x <= bounds.maxX() + 0.5D
                && z >= bounds.minZ() + 0.5D && z <= bounds.maxZ() + 0.5D
                && y >= bounds.minY() && y <= bounds.maxY() - 0.5D;
    }
}
