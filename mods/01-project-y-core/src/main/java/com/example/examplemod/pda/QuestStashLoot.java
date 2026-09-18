package com.example.examplemod.pda;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.ArtefactContent;
import com.example.examplemod.content.TradeLootContent;
import com.example.examplemod.item.CashRoublesItem;
import com.example.examplemod.medical.MedicalContent;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;

/**
 * Random bonus loot for the {@code stash_raid} quest cache ("Расхититель тайников").
 *
 * <p>Slot 0 of the quest backpack is reserved for the mandatory quest cargo and
 * is never touched here. Every other roll is independent, so a cache may hold
 * nothing but the cargo: armor and guns are deliberately rare, the bulk of the
 * stash is consumables and cheap valuables.</p>
 */
public final class QuestStashLoot {
    /** Low-tier cloth suits only: a stash never skips the trader progression. */
    static final List<String> STASH_ARMOR_IDS = List.of(
            "kyrtka", "gorka", "abo", "tonga",
            "albatros_scout", "alba_l", "zarya");

    /** Cheap field guns, same low end as the weapon-crate roll. */
    static final List<String> STASH_GUN_IDS = List.of(
            "tacz:glock_17", "tacz:m1911", "tacz:uzi", "tacz:hk_mp5a5",
            "tacz:ak47", "tacz:sks_tactical", "tacz:m870", "tacz:kar98");

    /** Real TaCZ attachments for the very rare bonus roll. */
    static final List<String> STASH_ATTACHMENT_IDS = List.of(
            "tacz:sight_t1", "tacz:sight_t2", "tacz:sight_552",
            "tacz:sight_acro_rifle", "tacz:muzzle_silencer_mirage",
            "tacz:muzzle_silencer_phantom_s1", "tacz:grip_vertical_military",
            "tacz:grip_rk6", "tacz:scope_acog_ta31", "tacz:laser_compact",
            "tacz:extended_mag_1", "tacz:stock_moe");

    /** Common calibres, no rare 40mm/RPG rounds. */
    static final List<String> STASH_AMMO_IDS = List.of(
            "tacz:9mm", "tacz:45acp", "tacz:22wmr", "tacz:12g",
            "tacz:357mag", "tacz:556x45", "tacz:762x39", "tacz:57x28",
            "tacz:58x42", "tacz:308", "tacz:792x57", "tacz:50ae",
            "tacz:30_06", "tacz:45_70", "tacz:338", "tacz:50bmg", "tacz:500mag");

    /** Vanilla food: id + min/max count. */
    static final List<String[]> STASH_FOOD_IDS = List.of(
            new String[]{"minecraft:bread", "1", "3"},
            new String[]{"minecraft:baked_potato", "1", "3"},
            new String[]{"minecraft:cooked_beef", "1", "2"},
            new String[]{"minecraft:apple", "1", "3"},
            new String[]{"minecraft:golden_carrot", "1", "2"});

    public static final double ARMOR_CHANCE = 0.05D;
    public static final double GUN_CHANCE = 0.03D;
    public static final double ATTACHMENT_CHANCE = 0.02D;
    public static final double ARTEFACT_CHANCE = 0.02D;
    public static final double AMMO_CHANCE = 0.35D;
    public static final double MEDS_CHANCE = 0.35D;
    public static final double FOOD_CHANCE = 0.30D;
    public static final double CASH_CHANCE = 0.25D;
    public static final double JUNK_CHANCE = 0.45D;
    public static final double PDA_CHANCE = 0.03D;

    private static final int AMMO_MIN = 12;
    private static final int AMMO_MAX = 30;
    private static final int CASH_MIN = 200;
    private static final int CASH_MAX = 1_200;

    private QuestStashLoot() {
    }

    /**
     * Rolls every bonus entry and places what dropped into free slots starting
     * after the quest cargo (slot 0). Silently drops a roll when no free slot
     * is left.
     */
    public static void fillExtra(Container container, RandomSource random) {
        if (container == null || random == null || container.getContainerSize() <= 1) {
            return;
        }
        if (random.nextDouble() < JUNK_CHANCE) {
            placeFromOne(container, TradeLootContent.randomCommonLoot(random));
        }
        if (random.nextDouble() < FOOD_CHANCE) {
            placeFromOne(container, rollFood(random));
        }
        if (random.nextDouble() < MEDS_CHANCE) {
            placeFromOne(container, rollMeds(random));
        }
        if (random.nextDouble() < AMMO_CHANCE) {
            placeFromOne(container, rollAmmo(random));
        }
        if (random.nextDouble() < CASH_CHANCE) {
            placeFromOne(container, rollCash(random));
        }
        if (random.nextDouble() < PDA_CHANCE) {
            placeFromOne(container, new ItemStack(ExampleMod.LOOT_PDA.get()));
        }
        if (random.nextDouble() < ARMOR_CHANCE) {
            placeFromOne(container, rollArmor(random));
        }
        if (random.nextDouble() < GUN_CHANCE) {
            placeFromOne(container, rollGun(random));
        }
        if (random.nextDouble() < ATTACHMENT_CHANCE) {
            placeFromOne(container, rollAttachment(random));
        }
        if (random.nextDouble() < ARTEFACT_CHANCE) {
            placeFromOne(container, ArtefactContent.randomRareLoot(random));
        }
    }

    private static void placeFromOne(Container container, ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        for (int slot = 1; slot < container.getContainerSize(); slot++) {
            if (container.getItem(slot).isEmpty() && container.canPlaceItem(slot, stack)) {
                container.setItem(slot, stack);
                return;
            }
        }
    }

    private static ItemStack rollArmor(RandomSource random) {
        String suitId = STASH_ARMOR_IDS.get(random.nextInt(STASH_ARMOR_IDS.size()));
        try {
            var item = ForgeRegistries.ITEMS.getValue(
                    new ResourceLocation(ExampleMod.MODID, "legacy_armor_" + suitId));
            if (item == null || item == net.minecraft.world.item.Items.AIR) {
                return ItemStack.EMPTY;
            }
            return new ItemStack(item);
        } catch (Exception e) {
            return ItemStack.EMPTY;
        }
    }

    private static ItemStack rollGun(RandomSource random) {
        String gunId = STASH_GUN_IDS.get(random.nextInt(STASH_GUN_IDS.size()));
        try {
            ItemStack gun = GunItemBuilder.create()
                    .setId(new ResourceLocation(gunId))
                    .build();
            return gun == null ? ItemStack.EMPTY : gun;
        } catch (Exception e) {
            return ItemStack.EMPTY;
        }
    }

    private static ItemStack rollAttachment(RandomSource random) {
        String attachmentId = STASH_ATTACHMENT_IDS.get(random.nextInt(STASH_ATTACHMENT_IDS.size()));
        try {
            ItemStack attachment = AttachmentItemBuilder.create()
                    .setId(new ResourceLocation(attachmentId))
                    .build();
            return attachment == null ? ItemStack.EMPTY : attachment;
        } catch (Exception e) {
            return ItemStack.EMPTY;
        }
    }

    private static ItemStack rollAmmo(RandomSource random) {
        String ammoId = STASH_AMMO_IDS.get(random.nextInt(STASH_AMMO_IDS.size()));
        int count = AMMO_MIN + random.nextInt(AMMO_MAX - AMMO_MIN + 1);
        try {
            ItemStack ammo = AmmoItemBuilder.create()
                    .setId(new ResourceLocation(ammoId))
                    .setCount(count)
                    .build();
            if (ammo == null || ammo.isEmpty()) {
                return ItemStack.EMPTY;
            }
            if (ammo.getCount() > ammo.getMaxStackSize()) {
                ammo.setCount(ammo.getMaxStackSize());
            }
            return ammo;
        } catch (Exception e) {
            return ItemStack.EMPTY;
        }
    }

    private static ItemStack rollMeds(RandomSource random) {
        double roll = random.nextDouble();
        if (roll < 0.60D) {
            return new ItemStack(MedicalContent.BANDAGE.get(), 1 + random.nextInt(2));
        }
        if (roll < 0.85D) {
            return new ItemStack(MedicalContent.MEDKIT.get());
        }
        if (roll < 0.97D) {
            return new ItemStack(MedicalContent.ARMY_MEDKIT.get());
        }
        return new ItemStack(MedicalContent.SCI_MEDKIT.get());
    }

    private static ItemStack rollCash(RandomSource random) {
        int value = CASH_MIN + random.nextInt(CASH_MAX - CASH_MIN + 1);
        try {
            return CashRoublesItem.create(value);
        } catch (Exception e) {
            return ItemStack.EMPTY;
        }
    }

    private static ItemStack rollFood(RandomSource random) {
        String[] entry = STASH_FOOD_IDS.get(random.nextInt(STASH_FOOD_IDS.size()));
        try {
            var item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(entry[0]));
            if (item == null || item == net.minecraft.world.item.Items.AIR) {
                return ItemStack.EMPTY;
            }
            int min = Integer.parseInt(entry[1]);
            int max = Integer.parseInt(entry[2]);
            int count = min + random.nextInt(max - min + 1);
            ItemStack stack = new ItemStack(item, count);
            if (stack.getCount() > stack.getMaxStackSize()) {
                stack.setCount(stack.getMaxStackSize());
            }
            return stack;
        } catch (Exception e) {
            return ItemStack.EMPTY;
        }
    }
}
