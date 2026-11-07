package com.example.examplemod.pda;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.compat.tacz.StashWeaponAttachments;
import com.example.examplemod.compat.tacz.UniqueWeapons;
import com.example.examplemod.compat.tacz.TaczAttachmentPool;
import com.example.examplemod.content.ArtefactContent;
import com.example.examplemod.content.TradeLootContent;
import com.example.examplemod.content.food.SyntheticDrinkContent;
import com.example.examplemod.discovery.StashLootRules;
import com.example.examplemod.medical.MedicalContent;
import com.example.examplemod.trade.ProjectYTradeCatalog;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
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
    /** Common calibres, no rare 40mm/RPG rounds. */
    static final List<String> STASH_AMMO_IDS = List.of(
            "tacz:9mm", "tacz:45acp", "tacz:22wmr", "tacz:12g",
            "tacz:357mag", "tacz:556x45", "tacz:762x39", "tacz:57x28",
            "tacz:58x42", "tacz:308", "tacz:792x57", "tacz:50ae",
            "tacz:30_06", "tacz:45_70", "tacz:338", "tacz:50bmg", "tacz:500mag");

    /**
     * Field food: id + min/max count. Only foods that have their own
     * eating animations ({@code FoodPresentation} in 05-project-y-content);
     * the energy drink is the Project Y can, not the vanilla milk bucket.
     */
    static final List<String[]> STASH_FOOD_IDS = List.of(
            new String[]{"minecraft:bread", "1", "3"},
            new String[]{"minecraft:cooked_beef", "1", "2"},
            new String[]{"minecraft:golden_carrot", "1", "2"},
            new String[]{"examplemod:energy_drink", "1", "2"});

    public static final double ARMOR_CHANCE = 0.05D;
    public static final double GUN_CHANCE = 0.03D;
    public static final double ATTACHMENT_CHANCE = 0.02D;
    public static final double ARTEFACT_CHANCE = 0.02D;
    public static final double AMMO_CHANCE = 0.35D;
    public static final double MEDS_CHANCE = 0.18D;
    public static final double FOOD_CHANCE = 0.30D;
    public static final double JUNK_CHANCE = 0.45D;
    public static final double PDA_CHANCE = 0.03D;

    private static final int AMMO_MIN = 12;
    private static final int AMMO_MAX = 30;

    private QuestStashLoot() {
    }

    /**
     * Rolls every bonus entry and places what dropped into free slots starting
     * after the quest cargo (slot 0). Silently drops a roll when no free slot
     * is left.
     */
    public static void fillExtra(Container container, RandomSource random, QuestLocation location) {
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
        if (random.nextDouble() < PDA_CHANCE) {
            placeFromOne(container, new ItemStack(ExampleMod.LOOT_PDA.get()));
        }
        if (random.nextDouble() < ARMOR_CHANCE) {
            placeFromOne(container, rollGear(random, location, ProjectYTradeCatalog.Category.ARMOR));
        }
        if (random.nextDouble() < GUN_CHANCE) {
            ItemStack gun = rollGear(random, location, ProjectYTradeCatalog.Category.WEAPONS);
            StashWeaponAttachments.addRandomAttachments(gun, random);
            placeFromOne(container, gun);
        }
        if (random.nextDouble() < ATTACHMENT_CHANCE) {
            placeFromOne(container, rollAttachment(random));
        }
        if (random.nextDouble() < ARTEFACT_CHANCE) {
            placeFromOne(container, ArtefactContent.randomRareLoot(random));
        }
        if (random.nextDouble() < StashLootRules.SYNTHETIC_CHANCE) {
            placeFromOne(container, new ItemStack(SyntheticDrinkContent.SYNTHETIC.get()));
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

    /** Catalog metadata is the single rank source for both rewards and quest caches. */
    static List<ProjectYTradeCatalog.Offer> gearOffers(QuestLocation location,
                                                      ProjectYTradeCatalog.Category category) {
        return ProjectYTradeCatalog.all().stream()
                .filter(offer -> offer.category() == category
                        && offer.sub() != ProjectYTradeCatalog.Sub.AMMO
                        && QuestRewardTable.allows(offer, location))
                .toList();
    }

    private static ItemStack rollGear(RandomSource random, QuestLocation location,
                                      ProjectYTradeCatalog.Category category) {
        if (category == ProjectYTradeCatalog.Category.WEAPONS) {
            var eligible = UniqueWeapons.forRewards().stream().filter(b -> location.allows(b.rank())).toList();
            ItemStack unique = UniqueWeapons.rollReward(eligible, random);
            if (!unique.isEmpty()) return unique;
        }
        List<ProjectYTradeCatalog.Offer> offers = gearOffers(location, category).stream()
                .filter(ProjectYTradeCatalog.Offer::isAvailable).toList();
        return offers.isEmpty() ? ItemStack.EMPTY
                : offers.get(random.nextInt(offers.size())).createStack();
    }

    private static ItemStack rollAttachment(RandomSource random) {
        List<ResourceLocation> ids = TaczAttachmentPool.ids();
        String attachmentId = ids.get(random.nextInt(ids.size())).toString();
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
        if (roll < 0.65D) {
            return new ItemStack(MedicalContent.MEDKIT.get());
        }
        if (roll < 0.93D) {
            return new ItemStack(MedicalContent.ARMY_MEDKIT.get());
        }
        return new ItemStack(MedicalContent.SCI_MEDKIT.get());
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
