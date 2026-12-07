package com.example.examplemod.detector;

/** Pure distance/cadence/filter rules for the DPA-02 Radar detector. */
public final class RadarSignal {
    public static final double RANGE = 48.0D;
    public static final int SCAN_TICKS = 4;
    public static final int MAX_TARGETS = 16;
    public static final int POWER_ON_TICKS = 10;
    private static final int FAST_TICKS = 6;
    private static final int SLOW_TICKS = 36;

    private RadarSignal() { }

    public static boolean isRareTier(int tier) {
        return tier >= 2;
    }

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
}
