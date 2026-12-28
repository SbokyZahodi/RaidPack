package com.raidpack.content.discovery;

import com.raidpack.armor.ArmorDurability;
import com.raidpack.compat.tacz.StashWeaponAttachments;
import com.raidpack.compat.tacz.UniqueWeapons;
import com.raidpack.content.TradeLootContent;
import com.raidpack.discovery.StashLootRules;
import com.raidpack.medical.MedicalContent;
import com.raidpack.pda.QuestLocation;
import com.raidpack.pda.RatingProgression.Rank;
import com.raidpack.trade.ProjectYTradeCatalog;
import com.raidpack.trade.ProjectYTradeCatalog.Category;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.List;

/** Valuable, finite cache rewards added once to an existing raid crate. */
public final class DiscoveryStashLoot {
    public static final String BONUS_SESSION = "project_y_discovery_bonus";
    private static final int MAX_REWARD_STACKS = 6;
    /** Location whose gear rank and medicine define the random crate jackpot. */
    private static final QuestLocation JACKPOT_LOCATION = QuestLocation.AGROPROM;

    /**
     * Granit special-storage safe: independent 30% rolls for armour, a weapon
     * and each device on top of the ordinary valuables. Gear follows the
     * destination rank, but the weapon slot replaces far more often with a
     * unique gun, so the vault safe is always a rich find. If every gear roll
     * misses, one piece of gear is placed anyway (armour, weapon or device in
     * a uniformly random order).
     */
    public static final double VAULT_ARMOR_CHANCE = 0.30D;
    public static final double VAULT_WEAPON_CHANCE = 0.30D;
    /** 30% for each of the three vault devices, independently. */
    public static final double VAULT_DEVICE_CHANCE = 0.30D;
    /** Vault weapons become unique twice as often as ordinary stash weapons (20% vs 10%). */
    public static final double VAULT_UNIQUE_GUN_CHANCE = 0.20D;
    /** Vault valuables target: 75 000–150 000 roubles in total (inclusive upper bound). */
    public static final int VAULT_VALUABLES_MIN = 75_000;
    public static final int VAULT_VALUABLES_SPAN = 75_001;
    /** Guards the valuable loop against a full container or contentless price table. */
    private static final int VAULT_VALUABLES_MAX_STACKS = 15;
    /** Vault devices, each with its own independent roll. */
    public static final List<String> VAULT_DEVICE_IDS = List.of(
            "raidpack:detector_otklik", "raidpack:makeshift_nvg", "raidpack:detector_radar");

    /** Distinct reward profiles for key-locked room safes across raid locations. */
    public enum VaultProfile {
        GRANIT,
        B12_STORAGE,
        NII_ARCHIVE,
        NII_LAB,
        SVALKA_DEPOT,
        SVALKA_ATP,
        SVALKA_SUBSTATION
    }

    private static final List<String> SVALKA_TROPHY_IDS = List.of(
            "substation_resonator",
            "convoy_cipher");

    private static final List<String> EXCHANGE_RARE_IDS = List.of(
            "sealed_research_container",
            "flight_recorder_module",
            "prototype_night_optics",
            "object_y_folder",
            "encrypted_flash_drive");

    private static final List<String> ARCHIVE_RARE_IDS = List.of(
            "object_y_folder",
            "secret_file",
            "encrypted_flash_drive",
            "flight_recorder_module",
            "dead_laptop",
            "hard_drive");

    private static final List<String> B12_TECH_IDS = List.of(
            "precision_screwdriver_set",
            "army_radio_tube",
            "optical_lens_set",
            "field_radio",
            "dead_laptop",
            "encrypted_flash_drive",
            "armor_parts");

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

    /**
     * Rich haul of the Granit special-storage safe. Adds to whatever the
     * container already holds: independent 30% rolls for armour and a weapon
     * of the location rank (the weapon is unique 20% of the time), three
     * independent 30% device rolls, then valuables worth 75 000–150 000
     * roubles. A total gear miss still places one piece of gear (armour,
     * weapon or device in a uniformly random order). Ordinary crate loot and
     * other safes are not affected.
     */
    public static void addVaultSafeLoot(ItemStackHandler contents, RandomSource random,
                                        QuestLocation location) {
        addVaultSafeLoot(contents, random, location, VaultProfile.GRANIT);
    }

    /**
     * Profile-aware locked-room jackpot: every sealed vault yields meaningful
     * progression items (North Trail Maps, exchange rarities, modification kits,
     * collectible cassettes, high-grade artefacts or unique-capable gear) rather
     * than plain vendor trash.
     */
    public static void addVaultSafeLoot(ItemStackHandler contents, RandomSource random,
                                        QuestLocation location, VaultProfile profile) {
        if (contents == null || random == null) return;
        VaultProfile effective = profile == null ? VaultProfile.GRANIT : profile;
        Rank gearRank = vaultGearRank(location);

        // 1. Signature North Trail Map (T2) drop (guaranteed in Granit & NII Lab, high chance in Archive/B-12, return chance on Svalka).
        double passChance = switch (effective) {
            case GRANIT, NII_LAB -> 1.00D;
            case NII_ARCHIVE -> 0.65D;
            case B12_STORAGE, SVALKA_ATP -> 0.55D;
            case SVALKA_DEPOT, SVALKA_SUBSTATION -> 0.40D;
        };
        if (random.nextDouble() < passChance) {
            put(contents, new ItemStack(com.raidpack.ExampleMod.TIER2_PASS.get()), null);
        }

        // 2. Modification kits (fuel armor specializations and branch upgrades).
        double smallKitChance = switch (effective) {
            case SVALKA_DEPOT -> 0.65D;
            case SVALKA_SUBSTATION -> 0.60D;
            case SVALKA_ATP -> 0.55D;
            case GRANIT -> 0.50D;
            case NII_LAB -> 0.45D;
            case B12_STORAGE -> 0.35D;
            case NII_ARCHIVE -> 0.30D;
        };
        double bigKitChance = switch (effective) {
            case SVALKA_SUBSTATION -> 0.45D;
            case SVALKA_DEPOT -> 0.40D;
            case SVALKA_ATP -> 0.35D;
            case GRANIT, NII_LAB -> 0.25D;
            case B12_STORAGE -> 0.15D;
            case NII_ARCHIVE -> 0.10D;
        };
        if (random.nextDouble() < smallKitChance) {
            put(contents, new ItemStack(com.raidpack.content.ModificationKitContent.SMALL_KIT.get()), null);
        }
        if (random.nextDouble() < bigKitChance) {
            put(contents, new ItemStack(com.raidpack.content.ModificationKitContent.KIT.get()), null);
        }

        // 3. Collectible cassette for hideout radio (permanent progression find).
        double cassetteChance = switch (effective) {
            case SVALKA_ATP -> 0.50D;
            case NII_ARCHIVE -> 0.45D;
            case GRANIT, SVALKA_DEPOT -> 0.40D;
            case B12_STORAGE, SVALKA_SUBSTATION -> 0.35D;
            case NII_LAB -> 0.25D;
        };
        if (random.nextDouble() < cassetteChance) {
            put(contents, com.raidpack.content.RadioCassetteContent.randomCassette(random), null);
        }

        // 4. Room-flavored high-impact items (exchange treasures, Svalka trophies, rare artefacts, cross-keys, sci meds).
        switch (effective) {
            case GRANIT -> {
                placeDistinctTradeLoot(contents, random, EXCHANGE_RARE_IDS, 1 + (random.nextDouble() < 0.55D ? 1 : 0));
                if (random.nextDouble() < 0.40D) {
                    put(contents, new ItemStack(com.raidpack.ExampleMod.GRANIT_DUNGEON_PASS.get()), null);
                }
            }
            case NII_LAB -> {
                placeDistinctTradeLoot(contents, random, EXCHANGE_RARE_IDS, 1 + (random.nextDouble() < 0.65D ? 1 : 0));
                if (random.nextDouble() < 0.60D) {
                    ItemStack artefact = com.raidpack.content.ArtefactContent.randomRareLoot(random);
                    if (!artefact.isEmpty() && artefact.getItem() instanceof com.raidpack.content.artefact.ArtefactItem) {
                        int grade = 2 + (random.nextDouble() < 0.35D ? (random.nextDouble() < 0.25D ? 2 : 1) : 0);
                        com.raidpack.content.artefact.ArtefactItem.withBrightness(artefact, grade);
                    }
                    put(contents, artefact, null);
                }
                put(contents, new ItemStack(MedicalContent.SCI_MEDKIT.get()), null);
                if (random.nextDouble() < 0.65D) {
                    put(contents, new ItemStack(MedicalContent.MED_COCKTAIL.get()), null);
                }
            }
            case NII_ARCHIVE -> {
                placeDistinctTradeLoot(contents, random, ARCHIVE_RARE_IDS, 2 + (random.nextDouble() < 0.50D ? 1 : 0));
                if (random.nextDouble() < 0.35D) {
                    int k = random.nextInt(3);
                    var keyItem = k == 0 ? com.raidpack.ExampleMod.GRANIT_VAULT_KEY.get()
                            : k == 1 ? com.raidpack.ExampleMod.NII_LAB_KEY.get()
                            : com.raidpack.ExampleMod.BUNKER_B12_KEY.get();
                    put(contents, new ItemStack(keyItem), null);
                }
            }
            case B12_STORAGE -> {
                placeDistinctTradeLoot(contents, random, B12_TECH_IDS, 1 + (random.nextDouble() < 0.65D ? 1 : 0));
                if (random.nextDouble() < 0.50D) {
                    put(contents, new ItemStack(MedicalContent.ARMY_MEDKIT.get()), null);
                }
            }
            case SVALKA_DEPOT -> {
                placeDistinctTradeLoot(contents, random, SVALKA_TROPHY_IDS, 1 + (random.nextDouble() < 0.45D ? 1 : 0));
                placeDistinctTradeLoot(contents, random, EXCHANGE_RARE_IDS, 1);
                if (random.nextDouble() < 0.35D) {
                    put(contents, rollDevice(random.nextBoolean()
                            ? "raidpack:stalker_artefact_container" : "raidpack:detector_radar"), null);
                }
                if (random.nextDouble() < 0.40D) {
                    var keyItem = random.nextBoolean()
                            ? com.raidpack.ExampleMod.SVALKA_ATP_KEY.get()
                            : com.raidpack.ExampleMod.SVALKA_SUBSTATION_KEY.get();
                    put(contents, new ItemStack(keyItem), null);
                }
                put(contents, new ItemStack(MedicalContent.ARMY_MEDKIT.get()), null);
            }
            case SVALKA_ATP -> {
                TradeLootContent.find("convoy_cipher")
                        .ifPresent(def -> put(contents, TradeLootContent.stackFor(def), null));
                placeDistinctTradeLoot(contents, random, ARCHIVE_RARE_IDS, 2);
                if (random.nextDouble() < 0.45D) {
                    int k = random.nextInt(3);
                    var keyItem = k == 0 ? com.raidpack.ExampleMod.SVALKA_DEPOT_KEY.get()
                            : k == 1 ? com.raidpack.ExampleMod.SVALKA_SUBSTATION_KEY.get()
                            : com.raidpack.ExampleMod.NII_LAB_KEY.get();
                    put(contents, new ItemStack(keyItem), null);
                }
            }
            case SVALKA_SUBSTATION -> {
                TradeLootContent.find("substation_resonator")
                        .ifPresent(def -> put(contents, TradeLootContent.stackFor(def), null));
                if (random.nextDouble() < 0.60D) {
                    placeDistinctTradeLoot(contents, random, EXCHANGE_RARE_IDS, 1);
                }
                if (random.nextDouble() < 0.85D) {
                    ItemStack artefact = com.raidpack.content.ArtefactContent.randomRareLoot(random);
                    if (!artefact.isEmpty() && artefact.getItem() instanceof com.raidpack.content.artefact.ArtefactItem) {
                        int grade = 3 + (random.nextDouble() < 0.35D ? 1 : 0);
                        com.raidpack.content.artefact.ArtefactItem.withBrightness(artefact, grade);
                    }
                    put(contents, artefact, null);
                }
                if (random.nextDouble() < 0.35D) {
                    put(contents, rollDevice(random.nextDouble() < 0.40D
                            ? "raidpack:masterwork_artefact_container"
                            : "raidpack:stalker_artefact_container"), null);
                }
                put(contents, new ItemStack(MedicalContent.SCI_MEDKIT.get()), null);
                if (random.nextDouble() < 0.70D) {
                    put(contents, new ItemStack(MedicalContent.MED_COCKTAIL.get()), null);
                }
            }
        }

        // 5. Gear, devices & rouble valuables scaled to room prestige.
        boolean svalkaVault = effective == VaultProfile.SVALKA_DEPOT
                || effective == VaultProfile.SVALKA_ATP
                || effective == VaultProfile.SVALKA_SUBSTATION;
        boolean gearPlaced = false;
        double armorChance = effective == VaultProfile.NII_ARCHIVE ? 0.15D
                : svalkaVault ? 0.45D : VAULT_ARMOR_CHANCE;
        double weaponChance = (effective == VaultProfile.B12_STORAGE || effective == VaultProfile.SVALKA_DEPOT) ? 0.55D
                : effective == VaultProfile.NII_ARCHIVE ? 0.15D
                : svalkaVault ? 0.45D : VAULT_WEAPON_CHANCE;
        double uniqueChance = svalkaVault ? 0.30D : VAULT_UNIQUE_GUN_CHANCE;
        if (random.nextDouble() < armorChance) {
            ItemStack armor = rollGear(random, gearRank, Category.ARMOR);
            ArmorDurability.applyStashWear(armor, random);
            if (!armor.isEmpty()) gearPlaced = true;
            put(contents, armor, null);
        }
        if (random.nextDouble() < weaponChance) {
            ItemStack gun = rollGear(random, gearRank, Category.WEAPONS, uniqueChance);
            StashWeaponAttachments.addRandomAttachments(gun, random);
            if (!gun.isEmpty()) gearPlaced = true;
            put(contents, gun, null);
            if ((effective == VaultProfile.B12_STORAGE || effective == VaultProfile.SVALKA_DEPOT) && !gun.isEmpty()) {
                put(contents, rollAmmo(random, gearRank, gun), null);
            }
        }
        for (String deviceId : VAULT_DEVICE_IDS) {
            if (random.nextDouble() < VAULT_DEVICE_CHANCE) {
                ItemStack device = rollDevice(deviceId);
                if (!device.isEmpty()) gearPlaced = true;
                put(contents, device, null);
            }
        }
        if (!gearPlaced && (effective == VaultProfile.GRANIT || effective == VaultProfile.B12_STORAGE || svalkaVault)) {
            addGuaranteedVaultGear(contents, random, gearRank);
        }
        int minVal = svalkaVault ? 90_000 : (effective == VaultProfile.GRANIT ? VAULT_VALUABLES_MIN : 45_000);
        int spanVal = svalkaVault ? 75_001 : (effective == VaultProfile.GRANIT ? VAULT_VALUABLES_SPAN : 50_001);
        int target = minVal + random.nextInt(spanVal);
        int total = 0;
        for (int stack = 0; stack < VAULT_VALUABLES_MAX_STACKS && total < target; stack++) {
            if (!hasFreeSlot(contents)) return;
            ItemStack valuable = TradeLootContent.randomValuableLoot(random);
            int price = valuable.isEmpty() ? 0 : TradeLootContent.price(valuable.getItem());
            if (price <= 0) continue;
            put(contents, valuable, null);
            total += price;
        }
    }

    private static void placeDistinctTradeLoot(ItemStackHandler contents, RandomSource random,
                                               List<String> pool, int count) {
        if (pool == null || pool.isEmpty() || count <= 0) return;
        List<String> available = new ArrayList<>(pool);
        for (int i = 0; i < count && !available.isEmpty() && hasFreeSlot(contents); i++) {
            int idx = random.nextInt(available.size());
            String id = available.remove(idx);
            TradeLootContent.find(id).ifPresent(def -> put(contents, TradeLootContent.stackFor(def), null));
        }
    }

    /**
     * Fallback after a total gear miss: tries the five gear families in a
     * uniformly random order and places the first one that yields a stack.
     */
    private static void addGuaranteedVaultGear(ItemStackHandler contents, RandomSource random,
                                               Rank gearRank) {
        for (int family : vaultGuaranteeOrder(random)) {
            ItemStack stack;
            if (family == 0) {
                stack = rollGear(random, gearRank, Category.ARMOR);
                ArmorDurability.applyStashWear(stack, random);
            } else if (family == 1) {
                stack = rollGear(random, gearRank, Category.WEAPONS, VAULT_UNIQUE_GUN_CHANCE);
                StashWeaponAttachments.addRandomAttachments(stack, random);
            } else {
                stack = rollDevice(VAULT_DEVICE_IDS.get(family - 2));
            }
            if (!stack.isEmpty()) {
                put(contents, stack, null);
                return;
            }
        }
    }

    /** Random permutation of the five gear families: 0 armour, 1 weapon, 2..4 devices. */
    static List<Integer> vaultGuaranteeOrder(RandomSource random) {
        List<Integer> order = new ArrayList<>(List.of(0, 1, 2, 3, 4));
        for (int i = order.size() - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            int swap = order.get(i);
            order.set(i, order.get(j));
            order.set(j, swap);
        }
        return order;
    }

    /** Vault gear follows the destination rank; the unique weapon rate is the real perk. */
    public static Rank vaultGearRank(QuestLocation location) {
        return StashLootRules.locationRank(location == null ? QuestLocation.AGROPROM : location);
    }

    /** Registry lookup for one vault device; a missing id simply skips its own roll. */
    private static ItemStack rollDevice(String id) {
        try {
            var item = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(
                    new ResourceLocation(id));
            if (item != null && item != net.minecraft.world.item.Items.AIR) {
                return new ItemStack(item);
            }
        } catch (Exception ignored) {
            // Unknown id: this device is absent from the pack build.
        }
        return ItemStack.EMPTY;
    }

    private static boolean hasFreeSlot(ItemStackHandler contents) {
        for (int slot = 0; slot < contents.getSlots(); slot++) {
            if (contents.getStackInSlot(slot).isEmpty()) return true;
        }
        return false;
    }

    /** One fixed bonus stack (session-tagged) beside the rolled stash rewards. */
    public static boolean putBonus(ItemStackHandler contents, ItemStack stack, String session) {
        if (stack.isEmpty()) return false;
        for (int slot = 0; slot < contents.getSlots(); slot++) {
            if (contents.getStackInSlot(slot).isEmpty()) {
                put(contents, stack, session);
                return true;
            }
        }
        return false;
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
        if (free < MAX_REWARD_STACKS) return false;
        Rank localRank = StashLootRules.locationRank(location);
        Rank gearRank = StashLootRules.gearRank(location, random.nextDouble());
        ItemStack gun = guaranteedGear || random.nextDouble() < StashLootRules.GUN_CHANCE
                ? rollGear(random, gearRank, Category.WEAPONS) : ItemStack.EMPTY;
        ItemStack armor = guaranteedGear || random.nextDouble() < StashLootRules.ARMOR_CHANCE
                ? rollGear(random, gearRank, Category.ARMOR) : ItemStack.EMPTY;
        // Stash armor arrives worn: random condition, never factory-new.
        ArmorDurability.applyStashWear(armor, random);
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
        return true;
    }

    /** Catalog-only check, including gear already present before a crate becomes a stash. */
    public static boolean existingGearExceedsCeiling(QuestLocation location, String gunId, String itemId) {
        if (location.level() != 1) return false;
        return ProjectYTradeCatalog.all().stream().anyMatch(offer -> !location.allows(offer.minRank())
                && ((offer.gunId() != null && offer.gunId().equals(gunId))
                || (offer.category() == Category.ARMOR && offer.itemId().equals(itemId))));
    }

    /** Ordinary gear roll with the shared stash unique-weapon rate. */
    private static ItemStack rollGear(RandomSource random, Rank rank, Category category) {
        return rollGear(random, rank, category, StashLootRules.UNIQUE_GUN_CHANCE);
    }

    /** Prefer the rolled rank, falling back only when its content is unavailable. */
    private static ItemStack rollGear(RandomSource random, Rank rank, Category category,
                                      double uniqueChance) {
        if (category == Category.WEAPONS) {
            ItemStack unique = UniqueWeapons.rollReward(UniqueWeapons.forRank(rank), random, uniqueChance);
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

    /**
     * Drops the stash-session marker once a reward leaves its stash crate.
     * The tag only exists so {@link #removeRemaining} can sweep unlooted
     * rewards when a raid or event ends; keeping it on a player's items would
     * give every stash find a distinct session UUID and prevent stacking.
     */
    public static boolean clearBonusTag(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.hasTag()) return false;
        CompoundTag tag = stack.getTag();
        if (!tag.contains(BONUS_SESSION)) return false;
        tag.remove(BONUS_SESSION);
        if (tag.isEmpty()) {
            stack.setTag(null);
        }
        return true;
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
