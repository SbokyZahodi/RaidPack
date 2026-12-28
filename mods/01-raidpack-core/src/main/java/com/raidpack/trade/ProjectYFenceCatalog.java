package com.raidpack.trade;

import com.raidpack.ExampleMod;
import com.raidpack.armor.ArmorDurability;
import com.raidpack.armor.ArmorProfile;
import com.raidpack.armor.ArmorStats;
import com.raidpack.content.ArtefactContent;
import com.raidpack.content.TradeLootContent;
import com.raidpack.content.artefact.ArtefactItem;
import com.raidpack.content.artefact.ArtefactProperties;
import com.tacz.guns.api.item.IGun;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.SwordItem;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;

/**
 * Server-authoritative buy-back prices of the fence (Скупщик). The client
 * reads the same static table to display the projected payout, but the
 * server re-prices every staged stack at the moment of the sale.
 */
public final class ProjectYFenceCatalog {
    /** Payout for one loot PDA in roubles. */
    public static final int LOOT_PDA_PRICE = 10_000;
    /** Payout for the automated emergency data carrier recovered from Level III of the Granit dungeon. */
    public static final int GRANIT_INCIDENT_REPORT_PRICE = 250_000;
    /** Maximum fence buy-back share of a suit's trader price at 100% condition. */
    public static final double ARMOR_BUYBACK_SHARE = 0.50D;
    /** Minimum condition share retained at 0% durability (scrap value); repair costs 45% so repairing to sell never profits. */
    private static final double ARMOR_SCRAP_FLOOR = 0.20D;
    private static final int ARMOR_SELL_STEP = 100;
    /** Fence buy-back share of a standard gun's trader price (attachments are excluded). */
    public static final double WEAPON_BUYBACK_SHARE = 0.35D;
    /** Fence buy-back share for locked unique weapon blueprints relative to their base gun price. */
    public static final double UNIQUE_WEAPON_BUYBACK_SHARE = 0.50D;
    private static final int WEAPON_SELL_STEP = 100;

    private ProjectYFenceCatalog() {
    }

    /** Items the fence buys, in price-list order (for the client display). */
    public static List<Item> sellableItems() {
        List<Item> items = new java.util.ArrayList<>();
        items.add(ExampleMod.LOOT_PDA.get());
        items.add(ExampleMod.GRANIT_INCIDENT_REPORT.get());
        TradeLootContent.entries().forEach(entry -> items.add(entry.item().get()));
        com.raidpack.content.RadioCassetteContent.entries().forEach(entry -> items.add(entry.item().get()));
        ArtefactContent.entries().stream().filter(entry -> entry.definition().price() > 0)
                .forEach(entry -> items.add(entry.item().get()));
        for (com.raidpack.ai.mutant.MutantContent.Kind kind
                : com.raidpack.ai.mutant.MutantContent.KINDS) {
            items.add(com.raidpack.ai.mutant.MutantContent.part(kind.type().get()));
        }
        return java.util.Collections.unmodifiableList(items);
    }

    public static boolean isSellable(ItemStack stack) {
        return !stack.isEmpty() && unitPrice(stack) > 0;
    }

    /** True for items eligible for the fence's one-click "stage all" button (never armor, weapons or unique quest carriers). */
    public static boolean isBulkSellable(ItemStack stack) {
        if (!isSellable(stack)) {
            return false;
        }
        if (stack.getItem() == ExampleMod.GRANIT_INCIDENT_REPORT.get()) {
            return false;
        }
        return !isProtectedGear(stack);
    }

    /** Armor and weapons must be staged manually so players never dump equipped or spare gear by accident. */
    public static boolean isProtectedGear(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        if (stack.getItem() instanceof ArmorItem || ArmorStats.suitIdOf(stack) != null) {
            return true;
        }
        if (IGun.getIGunOrNull(stack) != null
                || stack.getItem() instanceof SwordItem
                || stack.getItem() instanceof ProjectileWeaponItem) {
            return true;
        }
        return false;
    }

    /** Payout for the whole stack in roubles; artefact brightness and armor condition scale the payout. */
    public static int priceFor(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0;
        }
        return unitPrice(stack) * stack.getCount();
    }

    /** Stack-aware unit price: artefacts scale by brightness (70%..180%), armor by condition (10%..50%), weapons by catalog price (35% standard / 50% unique). */
    public static int unitPrice(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0;
        }
        ArmorProfile armor = ArmorProfile.get(ArmorStats.suitIdOf(stack));
        if (armor != null) {
            return armorSellPrice(armor, ArmorDurability.conditionRatio(stack));
        }
        com.tacz.guns.api.item.IGun gun = com.tacz.guns.api.item.IGun.getIGunOrNull(stack);
        if (gun != null) {
            net.minecraft.resources.ResourceLocation gunId = gun.getGunId(stack);
            if (gunId == null) {
                return 0;
            }
            boolean unique = com.raidpack.compat.tacz.UniqueWeapons.of(stack) != null;
            return weaponSellPrice(gunId.toString(), unique);
        }
        int base = unitPrice(stack.getItem());
        if (base > 0 && stack.getItem() instanceof ArtefactItem) {
            return ArtefactProperties.scalePrice(base, ArtefactItem.brightness(stack));
        }
        return base;
    }

    /** Fence payout for one TaCZ gun: 35% of its trader price, or 50% for a unique blueprint. */
    public static int weaponSellPrice(String gunId, boolean unique) {
        int traderPrice = ProjectYTradeCatalog.gunPrice(gunId);
        if (traderPrice <= 0) {
            return 0;
        }
        double share = unique ? UNIQUE_WEAPON_BUYBACK_SHARE : WEAPON_BUYBACK_SHARE;
        int rounded = (int) Math.round(traderPrice * share / WEAPON_SELL_STEP) * WEAPON_SELL_STEP;
        return Math.max(WEAPON_SELL_STEP, rounded);
    }

    /** Fence payout for one suit: 50% of trader price intact, down to 10% at zero durability. */
    public static int armorSellPrice(ArmorProfile profile, float conditionRatio) {
        if (profile == null) {
            return 0;
        }
        double clamped = Math.max(0.0D, Math.min(1.0D, conditionRatio));
        double factor = ARMOR_SCRAP_FLOOR + (1.0D - ARMOR_SCRAP_FLOOR) * clamped;
        int rounded = (int) Math.round(profile.price() * ARMOR_BUYBACK_SHARE * factor / ARMOR_SELL_STEP) * ARMOR_SELL_STEP;
        return Math.max(ARMOR_SELL_STEP, rounded);
    }

    /**
     * Registry objects are resolved per call: this catalog can be consulted
     * before or after registration without a class-load order hazard.
     */
    public static int unitPrice(Item item) {
        if (item == ExampleMod.LOOT_PDA.get()) {
            return LOOT_PDA_PRICE;
        }
        if (item == ExampleMod.GRANIT_INCIDENT_REPORT.get()) {
            return GRANIT_INCIDENT_REPORT_PRICE;
        }
        int tradeLootPrice = TradeLootContent.price(item);
        if (tradeLootPrice > 0) {
            return tradeLootPrice;
        }
        if (item instanceof com.raidpack.content.RadioCassetteContent.CassetteItem) {
            return com.raidpack.content.RadioCassetteContent.FENCE_PRICE;
        }
        int artefactPrice = ArtefactContent.price(item);
        if (artefactPrice > 0) {
            return artefactPrice;
        }
        int partPrice = com.raidpack.ai.mutant.MutantContent.partPrice(item);
        if (partPrice > 0) {
            return partPrice;
        }
        try {
            var key = ForgeRegistries.ITEMS.getKey(item);
            if (key != null && "raidpack".equals(key.getNamespace())
                    && key.getPath().startsWith("legacy_armor_")) {
                ArmorProfile armor = ArmorProfile.get(key.getPath().substring("legacy_armor_".length()));
                if (armor != null) {
                    return armorSellPrice(armor, 1.0F);
                }
            }
        } catch (Exception ignored) {
            // Registry not bootstrapped in pure unit tests.
        }
        // The quest PDA is deliberately absent: it is handed over in the
        // informant's tasks and must not be convertible into roubles.
        return 0;
    }
}
