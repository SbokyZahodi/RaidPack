package com.example.examplemod.content;

import net.minecraft.world.item.Rarity;

/** Pure catalog checks; does not bootstrap Forge or launch Minecraft. */
public final class TradeLootContentTest {
    private TradeLootContentTest() {
    }

    public static void main(String[] args) {
        var definitions = TradeLootContent.definitions();
        check(definitions.size() == 18, "expected 18 trade-loot definitions");
        check(definitions.stream().filter(value -> value.rarity() == Rarity.COMMON).count() == 10,
                "expected 10 common items");
        check(definitions.stream().filter(value -> value.rarity() == Rarity.UNCOMMON).count() == 5,
                "expected 5 uncommon items");
        check(definitions.stream().filter(value -> value.rarity() == Rarity.RARE).count() == 3,
                "expected 3 rare items");
        check(definitions.stream().mapToInt(TradeLootContent.Definition::weight).sum() == 143,
                "unexpected total loot weight");
        check(TradeLootContent.definitionForTicket(119).rarity() == Rarity.COMMON,
                "common weight boundary is wrong");
        check(TradeLootContent.definitionForTicket(120).rarity() == Rarity.UNCOMMON,
                "uncommon weight boundary is wrong");
        check(TradeLootContent.definitionForTicket(140).rarity() == Rarity.RARE,
                "rare weight boundary is wrong");
        check(definitions.stream().allMatch(value -> value.price() > 0), "all prices must be positive");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
