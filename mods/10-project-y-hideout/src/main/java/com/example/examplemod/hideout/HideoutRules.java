package com.example.examplemod.hideout;

/** Rules independent of registries, world time and rendering. */
public final class HideoutRules {
    public static final int KITCHEN_PRICE = 150_000;
    public static final int LAPTOP_PRICE = 300_000;
    public static final int WORKSHOP_PRICE = 250_000;
    public static final int RADIO_PRICE = 100_000;
    public static final int LABORATORY_PRICE = 500_000;
    public static final long RADIO_MIN_COOLDOWN = 60L * 60 * 20;
    public static final int RADIO_COOLDOWN_RANGE = 60 * 60 * 20;
    public static final java.util.List<String> UPGRADES = java.util.List.of("kitchen", "laptop", "workshop", "radio", "laboratory");
    public static final long MEAL_COOLDOWN = 60L * 60L * 20L;
    public static final int MAX_ORDER_ITEMS = 2;
    private HideoutRules() { }
    public static int price(String kind) {
        return switch (kind) {
            case "kitchen" -> KITCHEN_PRICE;
            case "laptop" -> LAPTOP_PRICE;
            case "workshop" -> WORKSHOP_PRICE;
            case "radio" -> RADIO_PRICE;
            case "laboratory" -> LABORATORY_PRICE;
            default -> throw new IllegalArgumentException("Unknown shelter upgrade: " + kind);
        };
    }
    public static String title(String kind) {
        return switch (kind) {
            case "kitchen" -> "Кухня";
            case "laptop" -> "Ноутбук";
            case "workshop" -> "Мастерская";
            case "radio" -> "Радиостанция";
            case "laboratory" -> "Лаборатория";
            default -> kind;
        };
    }
    public static int orderPrice(int unitPrice, int units) {
        if (unitPrice <= 0 || units < 1 || units > MAX_ORDER_ITEMS)
            throw new IllegalArgumentException("Invalid order quantity/price");
        return Math.multiplyExact(Math.multiplyExact(unitPrice, 2), units);
    }
    public static long advanceKitchen(long remaining, long ticks) {
        return Math.max(0, remaining - Math.max(0, ticks));
    }
    public static long advanceRadio(long remaining, long ticks, boolean pending) {
        return pending ? Math.max(0, remaining) : advanceKitchen(remaining, ticks);
    }
}
