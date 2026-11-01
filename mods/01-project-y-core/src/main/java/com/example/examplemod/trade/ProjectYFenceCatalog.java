package com.example.examplemod.trade;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.ArtefactContent;
import com.example.examplemod.content.TradeLootContent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Server-authoritative buy-back prices of the fence (Скупщик). The client
 * reads the same static table to display the projected payout, but the
 * server re-prices every staged stack at the moment of the sale.
 */
public final class ProjectYFenceCatalog {
    /** Payout for one loot PDA in roubles. */
    public static final int LOOT_PDA_PRICE = 10_000;

    private ProjectYFenceCatalog() {
    }

    /** Items the fence buys, in price-list order (for the client display). */
    public static List<Item> sellableItems() {
        List<Item> items = new java.util.ArrayList<>();
        items.add(ExampleMod.LOOT_PDA.get());
        TradeLootContent.entries().forEach(entry -> items.add(entry.item().get()));
        ArtefactContent.entries().stream().filter(entry -> entry.definition().price() > 0)
                .forEach(entry -> items.add(entry.item().get()));
        for (com.example.examplemod.ai.mutant.MutantContent.Kind kind
                : com.example.examplemod.ai.mutant.MutantContent.KINDS) {
            items.add(com.example.examplemod.ai.mutant.MutantContent.part(kind.type().get()));
        }
        return java.util.Collections.unmodifiableList(items);
    }

    public static boolean isSellable(ItemStack stack) {
        return !stack.isEmpty() && unitPrice(stack.getItem()) > 0;
    }

    /** Payout for the whole stack in roubles; zero for unlisted items. */
    public static int priceFor(ItemStack stack) {
        return unitPrice(stack.getItem()) * stack.getCount();
    }

    /**
     * Registry objects are resolved per call: this catalog can be consulted
     * before or after registration without a class-load order hazard.
     */
    public static int unitPrice(Item item) {
        if (item == ExampleMod.LOOT_PDA.get()) {
            return LOOT_PDA_PRICE;
        }
        int tradeLootPrice = TradeLootContent.price(item);
        if (tradeLootPrice > 0) {
            return tradeLootPrice;
        }
        int artefactPrice = ArtefactContent.price(item);
        if (artefactPrice > 0) {
            return artefactPrice;
        }
        int partPrice = com.example.examplemod.ai.mutant.MutantContent.partPrice(item);
        if (partPrice > 0) {
            return partPrice;
        }
        // The quest PDA is deliberately absent: it is handed over in the
        // informant's tasks and must not be convertible into roubles.
        return 0;
    }
}
