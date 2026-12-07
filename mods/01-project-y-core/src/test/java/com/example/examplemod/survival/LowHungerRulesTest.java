package com.example.examplemod.survival;

/** Framework-free regression check for the low-hunger thresholds and costs. */
public final class LowHungerRulesTest {
    private LowHungerRulesTest() {
    }

    public static void main(String[] args) {
        require(LowHungerRules.MAX_FOOD == 20, "food bar must stay on the vanilla 0..20 scale");
        require(LowHungerRules.SPEED_PENALTY_THRESHOLD == 8,
                "40% of twenty food points is eight");
        require(LowHungerRules.STARVATION_THRESHOLD == 3,
                "15% of twenty food points is three");

        require(!LowHungerRules.slowsMovement(8),
                "hunger exactly at 40% must not slow the player");
        require(LowHungerRules.slowsMovement(7),
                "hunger below 40% must slow the player");
        require(!LowHungerRules.slowsMovement(20),
                "a full stomach must never slow the player");

        require(!LowHungerRules.starves(3),
                "hunger exactly at 15% must not damage the player");
        require(LowHungerRules.starves(2),
                "hunger below 15% must slowly damage the player");
        require(!LowHungerRules.starves(20),
                "a full stomach must never starve the player");

        require(LowHungerRules.percentToTenths(10) == 20,
                "10% of the twenty-point bar is two food points");
        require(LowHungerRules.percentToTenths(15) == 30,
                "15% of the twenty-point bar is three food points");
        require(LowHungerRules.percentToTenths(7) == 14,
                "7% of the twenty-point bar is one and four tenths");

        LowHungerRules.FoodCost medkit = LowHungerRules.spendFood(20, 10, 0);
        require(medkit.foodLevel() == 18 && medkit.carriedTenths() == 0,
                "a 10% course must leave eighteen food");
        LowHungerRules.FoodCost cocktail = LowHungerRules.spendFood(20, 15, 0);
        require(cocktail.foodLevel() == 17 && cocktail.carriedTenths() == 0,
                "a 15% course must leave seventeen food");
        LowHungerRules.FoodCost caffeine = LowHungerRules.spendFood(20, 7, 0);
        require(caffeine.foodLevel() == 19 && caffeine.carriedTenths() == 4,
                "a 7% dose removes one point and carries four tenths");

        // The bar is integer-only, so five 7% doses must total exactly seven
        // points through the fractional carry rather than rounding every dose.
        int food = 20;
        int carry = 0;
        for (int dose = 0; dose < 5; dose++) {
            LowHungerRules.FoodCost cost = LowHungerRules.spendFood(food, 7, carry);
            food = cost.foodLevel();
            carry = cost.carriedTenths();
        }
        require(food == 13 && carry == 0,
                "five 7% doses must spend seven food points in total");

        LowHungerRules.FoodCost empty = LowHungerRules.spendFood(1, 10, 0);
        require(empty.foodLevel() == 0 && empty.carriedTenths() == 0,
                "an empty bar must not store fractional debt");
        LowHungerRules.FoodCost clamped = LowHungerRules.spendFood(2, 15, 9);
        require(clamped.foodLevel() == 0,
                "a large cost must clamp the food bar at zero");

        require(LowHungerRules.STARVATION_PERIOD_TICKS >= 20 * 5,
                "starvation damage must stay slow: at least five seconds between hits");
        require(LowHungerRules.STARVATION_DAMAGE > 0.0F && LowHungerRules.STARVATION_DAMAGE <= 1.0F,
                "starvation must chip health rather than burst it");
        require(LowHungerRules.SPEED_PENALTY > 0.0D && LowHungerRules.SPEED_PENALTY < 1.0D,
                "the movement penalty must be a usable fraction");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
