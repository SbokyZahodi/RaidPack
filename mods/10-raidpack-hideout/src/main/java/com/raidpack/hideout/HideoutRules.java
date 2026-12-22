package com.raidpack.hideout;

import java.util.List;

/** Rules independent of registries, world time and rendering. */
public final class HideoutRules {
    public static final int WORKSHOP_PRICE = 100_000;
    public static final int RADIO_PRICE = 50_000;
    public static final int LAPTOP_PRICE = 45_000;
    public static final int MEDBAY_PRICE = 40_000;
    public static final int MAX_ORDER_ITEMS = 2;
    public static final List<String> UPGRADES = List.of("radio", "workshop", "laptop", "medbay");

    private HideoutRules() { }

    public static int price(String kind) {
        return switch (kind) {
            case "workshop" -> WORKSHOP_PRICE;
            case "radio" -> RADIO_PRICE;
            case "laptop" -> LAPTOP_PRICE;
            case "medbay" -> MEDBAY_PRICE;
            default -> throw new IllegalArgumentException("Unknown shelter upgrade: " + kind);
        };
    }

    public static String title(String kind) {
        return switch (kind) {
            case "workshop" -> "g2.workshop.title";
            case "radio" -> "g2.radio.title";
            case "laptop" -> "g2.laptop.title";
            case "medbay" -> "g2.medbay.title";
            case "tier2_route" -> "g2.routes.tier2_short";
            default -> kind;
        };
    }
}