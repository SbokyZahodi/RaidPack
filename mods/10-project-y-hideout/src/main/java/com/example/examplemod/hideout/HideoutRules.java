package com.example.examplemod.hideout;

import java.util.List;

/** Rules independent of registries, world time and rendering. */
public final class HideoutRules {
    public static final int WORKSHOP_PRICE = 100_000;
    public static final int RADIO_PRICE = 50_000;
    public static final int MAX_ORDER_ITEMS = 2;
    public static final List<String> UPGRADES = List.of("radio", "workshop");

    private HideoutRules() { }

    public static int price(String kind) {
        return switch (kind) {
            case "workshop" -> WORKSHOP_PRICE;
            case "radio" -> RADIO_PRICE;
            default -> throw new IllegalArgumentException("Unknown shelter upgrade: " + kind);
        };
    }

    public static String title(String kind) {
        return switch (kind) {
            case "workshop" -> "Мастерская";
            case "radio" -> "Радиостанция";
            default -> kind;
        };
    }
}