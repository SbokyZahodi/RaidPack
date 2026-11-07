package com.example.examplemod.content.discovery;

import com.example.examplemod.compat.tacz.StashWeaponAttachments;
import com.example.examplemod.compat.tacz.UniqueWeapons;
import com.example.examplemod.content.TradeLootContent;
import com.example.examplemod.content.food.SyntheticDrinkContent;
import com.example.examplemod.discovery.StashLootRules;
import com.example.examplemod.medical.MedicalContent;
import com.example.examplemod.pda.QuestLocation;
import com.example.examplemod.pda.RatingProgression.Rank;
import com.example.examplemod.trade.ProjectYTradeCatalog;
import com.example.examplemod.trade.ProjectYTradeCatalog.Category;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.List;

/** Valuable, finite cache rewards added once to an existing raid crate. */
public final class DiscoveryStashLoot {
    private static final String BONUS_SESSION = "project_y_discovery_bonus";
    private static final int MAX_REWARD_STACKS = 6;
    /** Location whose gear rank and medicine define the random crate jackpot. */
    private static final QuestLocation JACKPOT_LOCATION = QuestLocation.AGROPROM;

    private DiscoveryStashLoot() { }

    /** Stash reward of a discovery clue: tagged so an invalidated clue can take it out again. */
    public static boolean add(ItemStackHandler contents, RandomSource random, String session,
                              QuestLocation location) {
        return fillRewards(contents, random, location, session, true);
    }

    /**
     * Stash-grade bonus of a random crate jackpot. Deliberately untagged: the
     * items belong to the crate itself and must never be swept away when a
     * discovery cache is invalidated.
     */
    public static boolean addJackpot(ItemStackHandler contents, RandomSource random) {
        return fillRewards(contents, random, JACKPOT_LOCATION, null, false);
    }

    /** Radio rewards are permanent, but have the same guaranteed gear as a PDA cache. */
    public static boolean addRadioCache(ItemStackHandler contents, RandomSource random) {
        return fillRewards(contents, random, JACKPOT_LOCATION, null, true);
    }

    private static boolean fillRewards(ItemStackHandler contents, RandomSource random,
                                       QuestLocation location, String session, boolean guaranteedGear) {
        // Ordinary crate loot is retained. Do not turn a crate with higher-tier
        // equipment into a T1 stash, even when its bonus would obey the ceiling.
        if (guaranteedGear && location.level() == 1) {
            for (int slot = 0; slot < contents.getSlots(); slot++) {
                ItemStack stack = contents.getStackInSlot(slot);
                if (stack.isEmpty()) continue;
                var gun = com.tacz.guns.api.item.IGun.getIGunOrNull(stack);
                ResourceLocation gunId = gun == null ? null : gun.getGunId(stack);
                ResourceLocation itemId = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(stack.getItem());
                if (existingGearExceedsCeiling(location, gunId == null ? null : gunId.toString(),
                        itemId == null ? null : itemId.toString())) return false;
            }
        }
        int free = 0;
        for (int slot = 0; slot < contents.getSlots(); slot++) {
            if (contents.getStackInSlot(slot).isEmpty()) free++;
        }
        // Keep the existing six-slot budget for ordinary rewards. Only a
        // successful stimulant roll reserves a seventh slot.
        boolean synthetic = random.nextDouble() < StashLootRules.SYNTHETIC_CHANCE;
        if (free < MAX_REWARD_STACKS + (synthetic ? 1 : 0)) return false;
        Rank localRank = StashLootRules.locationRank(location);
        Rank gearRank = StashLootRules.gearRank(location, random.nextDouble());
        ItemStack gun = guaranteedGear || random.nextDouble() < StashLootRules.GUN_CHANCE
                ? rollGear(random, gearRank, Category.WEAPONS) : ItemStack.EMPTY;
        ItemStack armor = guaranteedGear || random.nextDouble() < StashLootRules.ARMOR_CHANCE
                ? rollGear(random, gearRank, Category.ARMOR) : ItemStack.EMPTY;
        ItemStack ammunition = rollAmmo(random, localRank, gun);
        // Fail before touching the crate if installed content cannot supply the promised kit.
        if (guaranteedGear && (gun.isEmpty() || armor.isEmpty() || ammunition.isEmpty())) return false;
        StashWeaponAttachments.addRandomAttachments(gun, random);
        put(contents, gun, session);
        put(contents, armor, session);
        put(contents, ammunition, session);
        put(contents, new ItemStack(location.level() > 1
                ? MedicalContent.ARMY_MEDKIT.get() : MedicalContent.MEDKIT.get()), session);
        put(contents, TradeLootContent.randomValuableLoot(random), session);
        put(contents, TradeLootContent.randomLoot(random), session);
        if (synthetic) {
            put(contents, new ItemStack(SyntheticDrinkContent.SYNTHETIC.get()), session);
        }
        return true;
    }

    /** Catalog-only check, including gear already present before a crate becomes a stash. */
    public static boolean existingGearExceedsCeiling(QuestLocation location, String gunId, String itemId) {
        if (location.level() != 1) return false;
        return ProjectYTradeCatalog.all().stream().anyMatch(offer -> !location.allows(offer.minRank())
                && ((offer.gunId() != null && offer.gunId().equals(gunId))
                || (offer.category() == Category.ARMOR && offer.itemId().equals(itemId))));
    }

    /** Prefer the rolled rank, falling back only when its content is unavailable. */
    private static ItemStack rollGear(RandomSource random, Rank rank, Category category) {
        if (category == Category.WEAPONS) {
            ItemStack unique = UniqueWeapons.rollReward(UniqueWeapons.forRank(rank), random);
            if (!unique.isEmpty()) return unique;
        }
        for (int tier = rank.ordinal(); tier >= 0; tier--) {
            List<ProjectYTradeCatalog.Offer> remaining = new ArrayList<>(gearOffers(Rank.values()[tier], category));
            while (!remaining.isEmpty()) {
                ItemStack stack = remaining.remove(random.nextInt(remaining.size())).createStack();
                if (!stack.isEmpty()) return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    /** Registry-free catalog pool shared with offline balance checks. */
    public static List<ProjectYTradeCatalog.Offer> gearOffers(Rank rank, Category category) {
        return ProjectYTradeCatalog.all().stream()
                .filter(offer -> offer.category() == category && offer.minRank() == rank
                        && (category == Category.ARMOR || offer.gunId() != null)).toList();
    }

    private static ItemStack rollAmmo(RandomSource random, Rank localRank, ItemStack gun) {
        var iGun = com.tacz.guns.api.item.IGun.getIGunOrNull(gun);
        if (iGun != null) {
            ResourceLocation gunId = iGun.getGunId(gun);
            if (gunId != null) {
                ResourceLocation ammoId = TimelessAPI.getCommonGunIndex(gunId)
                        .map(index -> index.getGunData().getAmmoId()).orElse(null);
                ItemStack ammo = ammo(ammoId, random);
                if (!ammo.isEmpty()) return ammo;
            }
        }
        // No weapon reward: use a calibre consumed by a gun of this location's rank.
        List<ResourceLocation> calibres = ProjectYTradeCatalog.all().stream()
                .filter(offer -> offer.gunId() != null && offer.minRank().ordinal() <= localRank.ordinal())
                .map(offer -> TimelessAPI.getCommonGunIndex(new ResourceLocation(offer.gunId()))
                        .map(index -> index.getGunData().getAmmoId()).orElse(null))
                .filter(java.util.Objects::nonNull).distinct().toList();
        return calibres.isEmpty() ? ItemStack.EMPTY : ammo(calibres.get(random.nextInt(calibres.size())), random);
    }

    private static ItemStack ammo(ResourceLocation id, RandomSource random) {
        if (id == null) return ItemStack.EMPTY;
        try {
            ItemStack stack = AmmoItemBuilder.create().setId(id).setCount(24 + random.nextInt(25)).build();
            if (stack == null || stack.isEmpty()) return ItemStack.EMPTY;
            stack.setCount(Math.min(stack.getCount(), stack.getMaxStackSize()));
            return stack;
        } catch (Exception ignored) {
            return ItemStack.EMPTY;
        }
    }

    private static void put(ItemStackHandler contents, ItemStack stack, String session) {
        if (stack.isEmpty()) return;
        if (session != null) {
            stack.getOrCreateTag().putString(BONUS_SESSION, session);
        }
        for (int slot = 0; slot < contents.getSlots(); slot++) {
            if (contents.getStackInSlot(slot).isEmpty()) {
                contents.setStackInSlot(slot, stack);
                return;
            }
        }
    }

    public static void removeRemaining(ItemStackHandler contents, String session) {
        if (contents == null) return;
        for (int slot = 0; slot < contents.getSlots(); slot++) {
            ItemStack stack = contents.getStackInSlot(slot);
            if (stack.hasTag() && session.equals(stack.getTag().getString(BONUS_SESSION))) {
                contents.setStackInSlot(slot, ItemStack.EMPTY);
            }
        }
    }
}
