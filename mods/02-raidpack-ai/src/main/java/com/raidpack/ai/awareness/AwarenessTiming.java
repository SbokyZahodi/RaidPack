package com.raidpack.ai.awareness;

/**
 * Pure timing and hop math for combat awareness. Kept Minecraft-free so
 * standalone checks can lock the reaction curve without loading Forge.
 */
public final class AwarenessTiming {
    public static final long INVESTIGATE_TICKS = 300;
    public static final int SEARCH_HOPS = 3;
    public static final long ALERT_TICKS = 400;
    public static final double IMPACT_RADIUS = 28.0;
    public static final double MOVE_HOP = 8.0;
    public static final double INVESTIGATION_LEG = 16.0;
    public static final double PERSONAL_SPREAD = 3.0;
    public static final long INVESTIGATION_STALL_TICKS = 120L;
    public static final int INVESTIGATION_MAX_FAILURES = 3;
    public static final double SEARCH_RADIUS = 6.0;
    public static final double FLINCH_CRAWL_RANGE = 16.0;

    private AwarenessTiming() {
    }

    /** Give distant listeners time to cover ground before abandoning the search. */
    public static long investigationTicks(double distance) {
        if (!Double.isFinite(distance) || distance < 0) {
            throw new IllegalArgumentException("Invalid noise distance");
        }
        return Math.max(INVESTIGATE_TICKS, (long) Math.ceil(distance * 5.0) + 100);
    }

    /**
     * Delay before the NPC starts walking toward the noise. Flinch/look-at
     * happens immediately; this only gates movement. Closer shots move sooner.
     */
    public static int movementDelayTicks(double distance, boolean squadmate, int jitter) {
        if (!Double.isFinite(distance) || distance < 0) {
            throw new IllegalArgumentException("Invalid noise distance");
        }
        int base;
        int span;
        if (distance <= 24) {
            base = 0;
            span = 4;
        } else if (distance <= 48) {
            base = 4;
            span = 8;
        } else if (distance <= 80) {
            base = 8;
            span = 12;
        } else {
            base = 12;
            span = 16;
        }
        int delay = base + Math.floorMod(jitter, span + 1);
        if (squadmate) {
            delay /= 2;
        }
        return delay;
    }

    public static long flinchTicks(double distance) {
        if (!Double.isFinite(distance) || distance < 0) {
            throw new IllegalArgumentException("Invalid flinch distance");
        }
        if (distance <= 16) {
            return 12;
        }
        if (distance <= 32) {
            return 8;
        }
        return 0;
    }

    public static boolean shouldCrawl(double distance) {
        return distance <= FLINCH_CRAWL_RANGE;
    }

    /**
     * XZ hop toward {@code (tx, tz)} capped at {@code maxHop}, plus a
     * perpendicular sidestep so the path is not a straight line.
     */
    public static double[] hop(double x, double z, double tx, double tz, double maxHop, double side) {
        if (!Double.isFinite(x) || !Double.isFinite(z) || !Double.isFinite(tx) || !Double.isFinite(tz)
                || !Double.isFinite(maxHop) || maxHop <= 0 || !Double.isFinite(side)) {
            throw new IllegalArgumentException("Invalid hop");
        }
        double dx = tx - x;
        double dz = tz - z;
        double length = Math.hypot(dx, dz);
        if (length < 1) {
            return new double[]{x, z};
        }
        double scale = Math.min(maxHop, length) / length;
        double nx = dx / length;
        double nz = dz / length;
        return new double[]{x + dx * scale + (-nz) * side, z + dz * scale + nx * side};
    }

    /** Circle the noise after arrival so the NPC searches instead of staring and leaving. */
    public static double[] searchHop(double noiseX, double noiseZ, int hopIndex, double radius) {
        if (!Double.isFinite(noiseX) || !Double.isFinite(noiseZ) || !Double.isFinite(radius) || radius <= 0) {
            throw new IllegalArgumentException("Invalid search hop");
        }
        double angle = Math.floorMod(hopIndex, SEARCH_HOPS) * (Math.PI * 2.0 / SEARCH_HOPS) + 0.4;
        return new double[]{noiseX + Math.cos(angle) * radius, noiseZ + Math.sin(angle) * radius};
    }

    /**
     * Deterministic personal offset around a noise source so squadmates fan out
     * on approach instead of converging and colliding on one exact coordinate.
     */
    public static double[] personalTarget(double noiseX, double noiseZ, long seed, double spread) {
        if (!Double.isFinite(noiseX) || !Double.isFinite(noiseZ) || !Double.isFinite(spread) || spread < 0) {
            throw new IllegalArgumentException("Invalid personal target");
        }
        if (spread == 0) {
            return new double[]{noiseX, noiseZ};
        }
        double angle = (Math.floorMod(seed, 360L) * Math.PI) / 180.0;
        double radius = spread * (0.55 + Math.floorMod(seed >>> 9, 5L) * 0.11);
        return new double[]{noiseX + Math.cos(angle) * radius, noiseZ + Math.sin(angle) * radius};
    }

    /**
     * Abandon an unreachable investigation (noise behind an anomaly zone, cliff, or
     * restricted boundary) instead of pacing back and forth until the full timer expires.
     */
    public static boolean shouldAbandonInvestigation(long ticksWithoutProgress, int consecutiveFailures) {
        return consecutiveFailures >= INVESTIGATION_MAX_FAILURES
                || ticksWithoutProgress >= INVESTIGATION_STALL_TICKS;
    }
}
