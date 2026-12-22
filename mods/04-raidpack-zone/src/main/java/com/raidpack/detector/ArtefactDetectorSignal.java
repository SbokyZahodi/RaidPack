package com.raidpack.detector;

/** Pure distance/cadence rules, in blocks and server ticks. */
public final class ArtefactDetectorSignal {
    public static final double RANGE = 32.0D;
    public static final int SCAN_TICKS = 4;
    /** Minimum vertical gap (blocks) at which solid earth/concrete shielding blocks detector signals. */
    public static final double SHIELD_MIN_DY = 6.0D;
    /** Number of full solid blocks along the 3D ray needed to shield an artefact across vertical levels. */
    public static final int SHIELD_MIN_SOLID_BLOCKS = 3;
    private static final int FAST_TICKS = 4;
    private static final int SLOW_TICKS = 40;

    /**
     * How long the lamp stays lit after one beep, in milliseconds. Slightly
     * longer than the fastest beep interval (200 ms) so close-range chatter
     * reads as continuous blinking, while a slow far edge is a single pulse.
     */
    public static final long FLASH_MILLIS = 240L;

    private ArtefactDetectorSignal() { }

    /** Zero means silent; the interval rises continuously with distance. */
    public static int intervalTicks(double distanceSquared) {
        if (!Double.isFinite(distanceSquared) || distanceSquared < 0
                || distanceSquared > RANGE * RANGE) {
            return 0;
        }
        return FAST_TICKS + (int) Math.round(
                (SLOW_TICKS - FAST_TICKS) * Math.sqrt(distanceSquared) / RANGE);
    }

    public static boolean shouldBeep(long now, Long lastBeep, int interval) {
        return interval > 0 && (lastBeep == null || now < lastBeep || now - lastBeep >= interval);
    }

    /**
     * The lens lights only inside the blink window of the most recent flash
     * packet; between blinks it is dark even while contact persists.
     */
    public static boolean lampBlinking(Long lastFlashMillis, long now) {
        return lastFlashMillis != null && now >= lastFlashMillis
                && now - lastFlashMillis <= FLASH_MILLIS;
    }

    /**
     * Underground artefacts (or surface artefacts scanned from underground) are
     * shielded by thick rock/concrete ceilings once vertical separation exceeds
     * {@link #SHIELD_MIN_DY}. Same-level rooms and open outdoor hills remain unaffected.
     */
    public static boolean isSignalReachable(double playerY, double targetY, int solidBlocksBetween) {
        if (!Double.isFinite(playerY) || !Double.isFinite(targetY)) {
            return false;
        }
        if (Math.abs(playerY - targetY) < SHIELD_MIN_DY) {
            return true;
        }
        return solidBlocksBetween < SHIELD_MIN_SOLID_BLOCKS;
    }
}
