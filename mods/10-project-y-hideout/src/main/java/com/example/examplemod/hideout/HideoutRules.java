package com.example.examplemod.hideout;

/** Rules independent of registries, world time and rendering. */
public final class HideoutRules {
    public static final int KITCHEN_PRICE = 150_000;
    public static final int LAPTOP_PRICE = 300_000;
    public static final long MEAL_COOLDOWN = 60L * 60L * 20L;
    public static final int MAX_ORDER_ITEMS = 2;
    private HideoutRules() { }
    public static int orderPrice(int unitPrice, int units) {
        if (unitPrice <= 0 || units < 1 || units > MAX_ORDER_ITEMS)
            throw new IllegalArgumentException("Invalid order quantity/price");
        return Math.multiplyExact(Math.multiplyExact(unitPrice, 2), units);
    }
    public static long advanceKitchen(long remaining, long ticks) {
        return Math.max(0, remaining - Math.max(0, ticks));
    }
}
