package com.example.examplemod.detector;

/** Pure distance/cadence rules, in blocks and server ticks. */
public final class ArtefactDetectorSignal {
    public static final double RANGE = 32.0D;
    public static final int SCAN_TICKS = 4;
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
}
