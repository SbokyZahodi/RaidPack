package com.example.examplemod.infection;

/**
 * Pure-Java rules for drug-induced toxicity (0..1000) and timed 15-second detox courses.
 */
public final class ToxicityRules {
    public static final int MAX_VALUE = 1000;
    /** High accumulation threshold where toxicity begins draining health. */
    public static final int DAMAGE_THRESHOLD = 500;
    public static final int CRITICAL_THRESHOLD = 750;
    /** Passive clearance cadence: 1 unit every 5 ticks (4 units/sec). */
    public static final int CLEAR_PERIOD_TICKS = 5;

    private ToxicityRules() {
    }

    public static int clamp(int value) {
        return Math.max(0, Math.min(MAX_VALUE, value));
    }

    public static int add(int current, int amount) {
        if (amount <= 0) {
            return clamp(current);
        }
        return clamp((int) Math.min(MAX_VALUE, (long) clamp(current) + amount));
    }

    /** Units cleared naturally during {@code elapsedTicks} ending at {@code endTick}. */
    public static int clearanceFor(int elapsedTicks, long endTick) {
        if (elapsedTicks <= 0) {
            return 0;
        }
        long units = Math.floorDiv(endTick, CLEAR_PERIOD_TICKS)
                - Math.floorDiv(endTick - elapsedTicks, CLEAR_PERIOD_TICKS);
        return (int) Math.min(MAX_VALUE, Math.max(0L, units));
    }

    /** Reference HP lost per second (at 20 max HP) when toxicity reaches high accumulation. */
    public static float damageFor(int value) {
        if (value < DAMAGE_THRESHOLD) {
            return 0.0F;
        }
        if (value < 700) {
            return 1.0F;
        }
        if (value < 900) {
            return 2.0F;
        }
        return 3.5F;
    }

    /** Fractional health lost per server tick (20 TPS), scaled by player's max health. */
    public static float damagePerTick(int value, float maxHealth) {
        if (maxHealth <= 0.0F) {
            return 0.0F;
        }
        return maxHealth * damageFor(value) / 400.0F;
    }

    /**
     * Exact integer units cleared at tick {@code step} (1..durationTicks) of a linear
     * {@code totalUnits} detox spread across {@code durationTicks}, preserving total sum.
     */
    public static int detoxStepUnits(int step, int totalUnits, int durationTicks) {
        if (step < 1 || step > durationTicks || totalUnits <= 0 || durationTicks <= 0) {
            return 0;
        }
        int prev = (int) (((long) (step - 1) * totalUnits) / durationTicks);
        int curr = (int) (((long) step * totalUnits) / durationTicks);
        return Math.max(0, curr - prev);
    }
}
