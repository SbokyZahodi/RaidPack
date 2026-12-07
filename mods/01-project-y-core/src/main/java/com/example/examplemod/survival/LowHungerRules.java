package com.example.examplemod.survival;

/**
 * Pure-Java hunger thresholds and consequences, deliberately free of Minecraft
 * types so they can be covered by framework-free tests.
 *
 * <p>Food is measured on the vanilla 0..20 scale. "Below 40%" means at most
 * seven points, and "below 15%" at most two; both rules start strictly below
 * their threshold, not at it.</p>
 */
public final class LowHungerRules {
    public static final int MAX_FOOD = 20;

    /** 40% of the bar: food 8 is still unaffected, food 7 already slows. */
    public static final int SPEED_PENALTY_THRESHOLD = 8;
    /**
     * A fifth of the walking speed, the same magnitude as Speed I. With
     * MULTIPLY_TOTAL it exactly cancels a stimulant while the body is running
     * on empty, instead of stacking into an unreadable total.
     */
    public static final double SPEED_PENALTY = 0.20D;

    /** 15% of the bar: food 3 is still safe, food 2 starts starvation damage. */
    public static final int STARVATION_THRESHOLD = 3;
    /** One point of hunger damage every eight seconds keeps the drain slow. */
    public static final int STARVATION_PERIOD_TICKS = 8 * 20;
    public static final float STARVATION_DAMAGE = 1.0F;

    /** A percentage of the bar expressed in tenths of a food point: 7% = 1.4. */
    public static int percentToTenths(int percent) {
        return Math.max(0, percent) * MAX_FOOD * 10 / 100;
    }

    /**
     * Applies a percentage cost and carries the fractional tenths to the next
     * dose. The hunger bar only displays whole points, so 7% cannot be shown
     * as 1.4 directly; carrying 0.4 keeps five caffeine doses at exactly seven
     * food points instead of drifting to five or ten.
     */
    public static FoodCost spendFood(int foodLevel, int percent, int carriedTenths) {
        int debt = Math.max(0, carriedTenths) + percentToTenths(percent);
        int whole = debt / 10;
        int carry = debt % 10;
        int current = Math.max(0, Math.min(MAX_FOOD, foodLevel));
        int remaining = Math.max(0, current - whole);
        if (current < whole) {
            // An empty bar cannot owe fractional points. A later meal must not
            // pay for medicine used while there was nothing left to spend.
            carry = 0;
        }
        return new FoodCost(remaining, carry);
    }

    /** New food level and the fractional tenths reserved for the next dose. */
    public record FoodCost(int foodLevel, int carriedTenths) {
    }

    public static boolean slowsMovement(int foodLevel) {
        return foodLevel < SPEED_PENALTY_THRESHOLD;
    }

    public static boolean starves(int foodLevel) {
        return foodLevel < STARVATION_THRESHOLD;
    }

    private LowHungerRules() {
    }
}
