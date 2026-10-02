package com.example.examplemod.decor;

import com.example.examplemod.Config;
import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.ArtefactContent;
import com.example.examplemod.content.TradeLootContent;
import com.example.examplemod.item.CashRoublesItem;
import com.example.examplemod.medical.MedicalContent;
import com.example.examplemod.region.ZoneRegion;
import com.example.examplemod.region.ZoneRegionStore;
import com.mojang.logging.LogUtils;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;

import java.util.List;
import java.util.Optional;

/**
 * Random raid loot for Zcraft decorative crates.
 *
 * <p>Domain: raid rules live in {@code 03-project-y-extraction}
 * ({@code AgropromRaid}), this class is a shared storage primitive
 * (hence Core, next to {@link DecorCrateStorage}).
 * Zone id strings are duplicated so Core does not depend on the
 * extraction module: canonical constants are
 * {@code AgropromRaid.RAID_BOUNDARY_ID} and {@code AgropromRaid.SAFE_ZONE_ID}.</p>
 *
 * <p>Rules:</p>
 * <ul>
 *   <li>only decor crates from {@code Config.decorCrateBlocks} are filled;</li>
 *   <li>only inside {@code raid_boundary} (horizontal check, like the raid border);</li>
 *   <li>crates inside {@code safe_zone} are never touched;</li>
 *   <li>every raid start fully refills the crates (leftovers are overwritten);</li>
 *   <li>contents depend on the logical crate type ({@link CrateCategory}):
 *   medical boxes hold medicine, weapon boxes hold ammo with very rare guns
 *   and real TaCZ attachments, ammo boxes hold big ammo stacks, toolboxes hold
 *   technical junk, safes hold cash/valuables with a rare-artefact bonus,
 *   supply boxes hold food, backpacks hold a personal mix.</li>
 * </ul>
 */
public final class RaidCrateLoot {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** Keep in sync with AgropromRaid.RAID_BOUNDARY_ID. */
    public static final String RAID_BOUNDARY_ID = "raid_boundary";
    /** Keep in sync with AgropromRaid.SAFE_ZONE_ID. */
    public static final String SAFE_ZONE_ID = "safe_zone";

    /** Generic cash roll, 500-3000 roubles face value. */
    private static final double CASH_CHANCE = 0.25D;
    private static final int CASH_MIN = 500;
    private static final int CASH_MAX = 3_000;

    /** Medicine chance for generic crates: bandage 60%, medkit 25%, army 12%, sci 3%. */
    private static final double MEDS_CHANCE = 0.15D;
    private static final double MEDS_BANDAGE = 0.55D;
    private static final double MEDS_COCKTAIL = 0.75D;
    private static final double MEDS_MEDKIT = 0.88D;
    private static final double MEDS_ARMY = 0.97D;

    /** Random TaCZ ammo chance for generic crates (10-36 rounds). */
    private static final double AMMO_CHANCE = 0.15D;
    private static final int AMMO_MIN = 10;
    private static final int AMMO_MAX = 36;

    /** Valuable loot-PDA chance for generic crates. */
    private static final double PDA_CHANCE = 0.04D;

    /** Generic food bonus chance. */
    private static final double GENERIC_FOOD_CHANCE = 0.15D;

    /** Medical crates: 1-2 medicine guaranteed, junk/food/cash as small bonuses. */
    private static final double MEDICAL_SECOND_CHANCE = 0.60D;
    private static final double MEDICAL_JUNK_CHANCE = 0.15D;
    private static final double MEDICAL_FOOD_CHANCE = 0.10D;
    private static final double MEDICAL_CASH_CHANCE = 0.10D;
    private static final int MEDICAL_CASH_MIN = 200;
    private static final int MEDICAL_CASH_MAX = 800;

    /** Weapon crates: 1-2 ammo guaranteed, guns and attachments very rare. */
    private static final double WEAPON_SECOND_AMMO_CHANCE = 0.50D;
    private static final double WEAPON_GUN_CHANCE = 0.06D;
    private static final double WEAPON_ATTACHMENT_CHANCE = 0.06D;
    private static final double WEAPON_JUNK_CHANCE = 0.20D;
    private static final double WEAPON_BANDAGE_CHANCE = 0.05D;

    /** Ammo crates: 2-3 big ammo stacks guaranteed, rare gun bonus. */
    private static final int AMMO_CRATE_MIN = 25;
    private static final int AMMO_CRATE_MAX = 60;
    private static final double AMMO_CRATE_THIRD_CHANCE = 0.50D;
    private static final double AMMO_CRATE_GUN_CHANCE = 0.03D;

    /** Tool crates: technical junk only plus a small cash bonus. */
    private static final double TOOL_SECOND_CHANCE = 0.70D;
    private static final double TOOL_THIRD_CHANCE = 0.25D;
    private static final double TOOL_CASH_CHANCE = 0.20D;
    private static final int TOOL_CASH_MIN = 200;
    private static final int TOOL_CASH_MAX = 1_200;

    /** Safes: cash, valuables, PDA and a rare-artefact bonus. No ammo or meds. */
    private static final double SAFE_CASH_CHANCE = 0.70D;
    private static final int SAFE_CASH_MIN = 2_000;
    private static final int SAFE_CASH_MAX = 8_000;
    private static final double SAFE_VALUABLE_CHANCE = 0.80D;
    private static final double SAFE_PDA_CHANCE = 0.15D;
    private static final double SAFE_ARTEFACT_CHANCE = 0.04D;

    /** Supply crates: food guaranteed plus common junk and small cash. */
    private static final double SUPPLY_SECOND_FOOD_CHANCE = 0.60D;
    private static final double SUPPLY_JUNK_CHANCE = 0.40D;
    private static final double SUPPLY_CASH_CHANCE = 0.30D;
    private static final int SUPPLY_CASH_MIN = 200;
    private static final int SUPPLY_CASH_MAX = 1_200;
    private static final double SUPPLY_PDA_CHANCE = 0.02D;

    /** Backpacks and suitcases: personal mix, small cash/food/junk, rare PDA. */
    private static final double PERSONAL_CASH_CHANCE = 0.40D;
    private static final int PERSONAL_CASH_MIN = 200;
    private static final int PERSONAL_CASH_MAX = 1_500;
    private static final double PERSONAL_FOOD_CHANCE = 0.45D;
    private static final double PERSONAL_JUNK_CHANCE = 0.50D;
    private static final double PERSONAL_PDA_CHANCE = 0.04D;
    private static final double PERSONAL_MEDS_CHANCE = 0.10D;

    /**
     * Common calibres for crates: no gun context like in
     * {@code NpcLootTable}. Rare 40mm/RPG rounds are excluded.
     */
    private static final List<String> CRATE_AMMO_IDS = List.of(
            "tacz:9mm", "tacz:45acp", "tacz:22wmr", "tacz:12g",
            "tacz:357mag", "tacz:556x45", "tacz:762x39", "tacz:57x28",
            "tacz:58x42", "tacz:308", "tacz:792x57", "tacz:50ae",
            "tacz:30_06", "tacz:45_70", "tacz:338", "tacz:50bmg", "tacz:500mag");

    /**
     * Cheap field guns for the very rare weapon-crate roll. Prices mirror the
     * low end of {@code ProjectYTradeCatalog} so a lucky find never replaces
     * the trader progression.
     */
    private static final List<String> RARE_GUN_IDS = List.of(
            "tacz:glock_17", "tacz:m1911", "tacz:uzi", "tacz:hk_mp5a5",
            "tacz:ak47", "tacz:sks_tactical", "tacz:m870", "tacz:kar98");

    /**
     * Real TaCZ attachments for the very rare weapon-crate roll: sights,
     * silencers, grips, a scope, a laser, a mag and a stock. Unknown ids
     * resolve to empty and are skipped, so pack drift never breaks loot.
     */
    private static final List<String> RARE_ATTACHMENT_IDS = List.of(
            "tacz:sight_t1", "tacz:sight_t2", "tacz:sight_552",
            "tacz:sight_acro_rifle", "tacz:muzzle_silencer_mirage",
            "tacz:muzzle_silencer_phantom_s1", "tacz:grip_vertical_military",
            "tacz:grip_rk6", "tacz:scope_acog_ta31", "tacz:laser_compact",
            "tacz:extended_mag_1", "tacz:stock_moe");

    /** Vanilla food for supply and personal crates: id + min/max count. */
    private static final List<String[]> FOOD_IDS = List.of(
            new String[]{"minecraft:bread", "1", "3"},
            new String[]{"minecraft:baked_potato", "1", "3"},
            new String[]{"minecraft:cooked_beef", "1", "2"},
            new String[]{"minecraft:apple", "1", "3"},
            new String[]{"minecraft:golden_carrot", "1", "2"});

    private RaidCrateLoot() {
    }

    /**
     * Bulk fill on raid start: scans only loaded chunks inside the boundary
     * box, then checks the polygon and the safe-zone exclusion. Crates stored
     * by previous sessions in chunks that are unloaded right now are reset
     * (contents and search history) so {@link #fillIfNeeded} refills them on
     * first open; without the reset the old search history would block the
     * lazy refill forever.
     *
     * @return crates prepared for the raid (filled now + rearmed for lazy
     *         refill), or -1 when {@code raid_boundary} is missing.
     */
    public static int fillOnRaidStart(ServerLevel level) {
        ZoneRegionStore regions = ZoneRegionStore.get(level);
        Optional<ZoneRegion> boundary = regions.find(RAID_BOUNDARY_ID);
        if (boundary.isEmpty()) {
            LOGGER.warn("[RaidLoot] no region '{}', crates left as is", RAID_BOUNDARY_ID);
            return -1;
        }
        Optional<ZoneRegion> safeZone = regions.find(SAFE_ZONE_ID);
        ZoneRegion bounds = boundary.get();
        String dimensionId = level.dimension().location().toString();

        long started = System.nanoTime();
        int filled = 0;
        int skippedSafe = 0;

        int chunkMinX = Math.floorDiv(bounds.min().getX(), 16);
        int chunkMaxX = Math.floorDiv(bounds.max().getX(), 16);
        int chunkMinZ = Math.floorDiv(bounds.min().getZ(), 16);
        int chunkMaxZ = Math.floorDiv(bounds.max().getZ(), 16);
        int yFrom = Math.max(bounds.min().getY(), level.getMinBuildHeight());
        int yTo = Math.min(bounds.max().getY(), level.getMaxBuildHeight() - 1);

        DecorCrateStorage storage = DecorCrateStorage.get(level);

        // Ящики, сохранённые прошлыми сессиями (в том числе в сейчас
        // выгруженных чанках), сбрасываем по сохранённым позициям: старая
        // история обыска и старые остатки иначе навсегда блокируют
        // fillIfNeeded(). Загруженные ящики сразу перезаполнит скан ниже,
        // выгруженные дозаполнятся при первом открытии.
        int rearmed = 0;
        for (BlockPos pos : storage.storedPositions()) {
            if (safeZone.isPresent() && safeZone.get().contains(dimensionId, pos)) {
                continue;
            }
            if (!bounds.containsHorizontal(dimensionId, pos)) {
                continue;
            }
            ItemStackHandler handler = storage.getIfExists(pos);
            if (handler != null) {
                clearHandler(handler);
            }
            storage.clearSearchHistory(pos);
            if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) {
                rearmed++;
            }
        }

        for (int chunkX = chunkMinX; chunkX <= chunkMaxX; chunkX++) {
            for (int chunkZ = chunkMinZ; chunkZ <= chunkMaxZ; chunkZ++) {
                if (!level.hasChunk(chunkX, chunkZ)) {
                    continue;
                }
                int xFrom = Math.max(bounds.min().getX(), chunkX << 4);
                int xTo = Math.min(bounds.max().getX(), (chunkX << 4) + 15);
                int zFrom = Math.max(bounds.min().getZ(), chunkZ << 4);
                int zTo = Math.min(bounds.max().getZ(), (chunkZ << 4) + 15);
                for (int x = xFrom; x <= xTo; x++) {
                    for (int z = zFrom; z <= zTo; z++) {
                        for (int y = yFrom; y <= yTo; y++) {
                            BlockPos pos = new BlockPos(x, y, z);
                            BlockState state = level.getBlockState(pos);
                            if (!isLootCrate(state.getBlock())) {
                                continue;
                            }
                            if (safeZone.isPresent() && safeZone.get().contains(dimensionId, pos)) {
                                skippedSafe++;
                                continue;
                            }
                            if (!bounds.containsHorizontal(dimensionId, pos)) {
                                continue;
                            }
                            ItemStackHandler handler = storage.getOrCreate(pos);
                            clearHandler(handler);
                            storage.clearSearchHistory(pos);
                            fill(handler, level.random, state.getBlock());
                            filled++;
                        }
                    }
                }
            }
        }

        long millis = (System.nanoTime() - started) / 1_000_000L;
        LOGGER.info("[RaidLoot] filled {} crates in loaded chunks, rearmed {} stored crates in {} ms (skipped {} in safe zone)",
                filled, rearmed, millis, skippedSafe);
        return filled + rearmed;
    }

    /**
     * Lazy fill on open: covers crates from chunks that were unloaded at raid
     * start. Only untouched empty crates inside the raid outside the safe zone
     * are filled; player storage and already searched crates are kept as is.
     *
     * @return {@code true} when the crate was filled by this call.
     */
    public static boolean fillIfNeeded(ServerLevel level, BlockPos pos) {
        Block block = level.getBlockState(pos).getBlock();
        if (!isLootCrate(block)) {
            return false;
        }
        if (!isRaidLootPos(level, pos)) {
            return false;
        }
        DecorCrateStorage storage = DecorCrateStorage.get(level);
        if (storage.hasHistory(pos) || !storage.isEmptyAt(pos)) {
            return false;
        }
        ItemStackHandler handler = storage.getOrCreate(pos);
        fill(handler, level.random, block);
        return true;
    }

    /** A crate takes part in raid loot: inside the boundary, outside safe zone. */
    public static boolean isRaidLootPos(ServerLevel level, BlockPos pos) {
        ZoneRegionStore regions = ZoneRegionStore.get(level);
        Optional<ZoneRegion> boundary = regions.find(RAID_BOUNDARY_ID);
        if (boundary.isEmpty()) {
            return false;
        }
        String dimensionId = level.dimension().location().toString();
        Optional<ZoneRegion> safeZone = regions.find(SAFE_ZONE_ID);
        if (safeZone.isPresent() && safeZone.get().contains(dimensionId, pos)) {
            return false;
        }
        return boundary.get().containsHorizontal(dimensionId, pos);
    }

    /**
     * Rolls crate contents. The handler must be empty (the caller clears it).
     * Empty slots stay empty on purpose: loot is scattered across the 27 slots
     * instead of being stacked from the first one.
     */
    public static void fill(ItemStackHandler handler, RandomSource random) {
        fill(handler, random, CrateCategory.GENERIC);
    }

    /** Category-aware roll: the block decides which loot table applies. */
    public static void fill(ItemStackHandler handler, RandomSource random, Block block) {
        fill(handler, random, categoryFor(block));
    }

    /** Category-aware roll, directly by category (tests and bulk fill). */
    public static void fill(ItemStackHandler handler, RandomSource random, CrateCategory category) {
        if (category == null) {
            category = CrateCategory.GENERIC;
        }
        switch (category) {
            case MEDICAL -> fillMedical(handler, random);
            case WEAPON -> fillWeapon(handler, random);
            case AMMO -> fillAmmoCrate(handler, random);
            case TOOL -> fillTool(handler, random);
            case SAFE -> fillSafe(handler, random);
            case SUPPLY -> fillSupply(handler, random);
            case PERSONAL -> fillPersonal(handler, random);
            default -> fillGeneric(handler, random);
        }
    }

    /** Resolves a block to its logical loot category via registry path. */
    public static CrateCategory categoryFor(Block block) {
        ResourceLocation name = ForgeRegistries.BLOCKS.getKey(block);
        if (name == null) {
            return CrateCategory.GENERIC;
        }
        return CrateCategory.categoryForId(name.toString());
    }

    private static void fillMedical(ItemStackHandler handler, RandomSource random) {
        placeScatter(handler, rollMeds(random), random);
        if (random.nextDouble() < MEDICAL_SECOND_CHANCE) {
            placeScatter(handler, rollMeds(random), random);
        }
        if (random.nextDouble() < MEDICAL_JUNK_CHANCE) {
            placeScatter(handler, TradeLootContent.randomMedicalJunkLoot(random), random);
        }
        if (random.nextDouble() < MEDICAL_FOOD_CHANCE) {
            placeScatter(handler, rollFood(random), random);
        }
        if (random.nextDouble() < MEDICAL_CASH_CHANCE) {
            placeScatter(handler, rollCash(random, MEDICAL_CASH_MIN, MEDICAL_CASH_MAX), random);
        }
        if (isEmpty(handler)) {
            placeScatter(handler, rollMeds(random), random);
        }
    }

    private static void fillWeapon(ItemStackHandler handler, RandomSource random) {
        placeScatter(handler, rollAmmo(random, AMMO_MIN, AMMO_MAX), random);
        if (random.nextDouble() < WEAPON_SECOND_AMMO_CHANCE) {
            placeScatter(handler, rollAmmo(random, AMMO_MIN, AMMO_MAX), random);
        }
        if (random.nextDouble() < WEAPON_GUN_CHANCE) {
            placeScatter(handler, rollGun(random), random);
        }
        if (random.nextDouble() < WEAPON_ATTACHMENT_CHANCE) {
            placeScatter(handler, rollAttachment(random), random);
        }
        if (random.nextDouble() < WEAPON_JUNK_CHANCE) {
            placeScatter(handler, TradeLootContent.randomWeaponJunkLoot(random), random);
        }
        if (random.nextDouble() < WEAPON_BANDAGE_CHANCE) {
            placeScatter(handler, new ItemStack(MedicalContent.BANDAGE.get()), random);
        }
        if (isEmpty(handler)) {
            placeScatter(handler, rollAmmo(random, AMMO_MIN, AMMO_MAX), random);
        }
    }

    private static void fillAmmoCrate(ItemStackHandler handler, RandomSource random) {
        placeScatter(handler, rollAmmo(random, AMMO_CRATE_MIN, AMMO_CRATE_MAX), random);
        placeScatter(handler, rollAmmo(random, AMMO_CRATE_MIN, AMMO_CRATE_MAX), random);
        if (random.nextDouble() < AMMO_CRATE_THIRD_CHANCE) {
            placeScatter(handler, rollAmmo(random, AMMO_CRATE_MIN, AMMO_CRATE_MAX), random);
        }
        if (random.nextDouble() < AMMO_CRATE_GUN_CHANCE) {
            placeScatter(handler, rollGun(random), random);
        }
        if (isEmpty(handler)) {
            placeScatter(handler, rollAmmo(random, AMMO_CRATE_MIN, AMMO_CRATE_MAX), random);
        }
    }

    private static void fillTool(ItemStackHandler handler, RandomSource random) {
        placeScatter(handler, TradeLootContent.randomTechLoot(random), random);
        if (random.nextDouble() < TOOL_SECOND_CHANCE) {
            placeScatter(handler, TradeLootContent.randomTechLoot(random), random);
        }
        if (random.nextDouble() < TOOL_THIRD_CHANCE) {
            placeScatter(handler, TradeLootContent.randomTechLoot(random), random);
        }
        if (random.nextDouble() < TOOL_CASH_CHANCE) {
            placeScatter(handler, rollCash(random, TOOL_CASH_MIN, TOOL_CASH_MAX), random);
        }
        if (isEmpty(handler)) {
            placeScatter(handler, TradeLootContent.randomTechLoot(random), random);
        }
    }

    private static void fillSafe(ItemStackHandler handler, RandomSource random) {
        if (random.nextDouble() < SAFE_VALUABLE_CHANCE) {
            placeScatter(handler, TradeLootContent.randomValuableLoot(random), random);
        }
        if (random.nextDouble() < SAFE_CASH_CHANCE) {
            placeScatter(handler, rollCash(random, SAFE_CASH_MIN, SAFE_CASH_MAX), random);
        }
        if (random.nextDouble() < SAFE_PDA_CHANCE) {
            placeScatter(handler, new ItemStack(ExampleMod.LOOT_PDA.get()), random);
        }
        if (random.nextDouble() < SAFE_ARTEFACT_CHANCE) {
            placeScatter(handler, ArtefactContent.randomRareLoot(random), random);
        }
        if (isEmpty(handler)) {
            placeScatter(handler, rollCash(random, SAFE_CASH_MIN, SAFE_CASH_MAX), random);
        }
    }

    private static void fillSupply(ItemStackHandler handler, RandomSource random) {
        placeScatter(handler, rollFood(random), random);
        if (random.nextDouble() < SUPPLY_SECOND_FOOD_CHANCE) {
            placeScatter(handler, rollFood(random), random);
        }
        if (random.nextDouble() < SUPPLY_JUNK_CHANCE) {
            placeScatter(handler, TradeLootContent.randomCommonLoot(random), random);
        }
        if (random.nextDouble() < SUPPLY_CASH_CHANCE) {
            placeScatter(handler, rollCash(random, SUPPLY_CASH_MIN, SUPPLY_CASH_MAX), random);
        }
        if (random.nextDouble() < SUPPLY_PDA_CHANCE) {
            placeScatter(handler, new ItemStack(ExampleMod.LOOT_PDA.get()), random);
        }
        if (isEmpty(handler)) {
            placeScatter(handler, rollFood(random), random);
        }
    }

    private static void fillPersonal(ItemStackHandler handler, RandomSource random) {
        if (random.nextDouble() < PERSONAL_JUNK_CHANCE) {
            placeScatter(handler, TradeLootContent.randomCommonLoot(random), random);
        }
        if (random.nextDouble() < PERSONAL_FOOD_CHANCE) {
            placeScatter(handler, rollFood(random), random);
        }
        if (random.nextDouble() < PERSONAL_CASH_CHANCE) {
            placeScatter(handler, rollCash(random, PERSONAL_CASH_MIN, PERSONAL_CASH_MAX), random);
        }
        if (random.nextDouble() < PERSONAL_MEDS_CHANCE) {
            placeScatter(handler, new ItemStack(MedicalContent.BANDAGE.get()), random);
        }
        if (random.nextDouble() < PERSONAL_PDA_CHANCE) {
            placeScatter(handler, new ItemStack(ExampleMod.LOOT_PDA.get()), random);
        }
        if (isEmpty(handler)) {
            placeScatter(handler, TradeLootContent.randomCommonLoot(random), random);
        }
    }

    private static void fillGeneric(ItemStackHandler handler, RandomSource random) {
        placeScatter(handler, TradeLootContent.randomCommonLoot(random), random);
        if (random.nextDouble() < CASH_CHANCE) {
            placeScatter(handler, rollCash(random, CASH_MIN, CASH_MAX), random);
        }
        if (random.nextDouble() < MEDS_CHANCE) {
            placeScatter(handler, rollMeds(random), random);
        }
        if (random.nextDouble() < AMMO_CHANCE) {
            placeScatter(handler, rollAmmo(random, AMMO_MIN, AMMO_MAX), random);
        }
        if (random.nextDouble() < GENERIC_FOOD_CHANCE) {
            placeScatter(handler, rollFood(random), random);
        }
        if (random.nextDouble() < PDA_CHANCE) {
            placeScatter(handler, new ItemStack(ExampleMod.LOOT_PDA.get()), random);
        }
        if (isEmpty(handler)) {
            placeScatter(handler, rollMeds(random), random);
        }
    }

    private static ItemStack rollMeds(RandomSource random) {
        double roll = random.nextDouble();
        if (roll < MEDS_BANDAGE) {
            return new ItemStack(MedicalContent.BANDAGE.get(), 1 + random.nextInt(2));
        }
        if (roll < MEDS_COCKTAIL) {
            return new ItemStack(MedicalContent.MED_COCKTAIL.get());
        }
        if (roll < MEDS_MEDKIT) {
            return new ItemStack(MedicalContent.MEDKIT.get());
        }
        if (roll < MEDS_ARMY) {
            return new ItemStack(MedicalContent.ARMY_MEDKIT.get());
        }
        return new ItemStack(MedicalContent.SCI_MEDKIT.get());
    }

    private static ItemStack rollCash(RandomSource random, int min, int max) {
        int value = min + random.nextInt(max - min + 1);
        try {
            return CashRoublesItem.create(value);
        } catch (Exception e) {
            return ItemStack.EMPTY;
        }
    }

    private static ItemStack rollFood(RandomSource random) {
        String[] entry = FOOD_IDS.get(random.nextInt(FOOD_IDS.size()));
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

    /** Very rare whole-gun roll for weapon and ammo crates. Unknown ids are skipped. */
    private static ItemStack rollGun(RandomSource random) {
        String gunId = RARE_GUN_IDS.get(random.nextInt(RARE_GUN_IDS.size()));
        try {
            ItemStack gun = GunItemBuilder.create()
                    .setId(new ResourceLocation(gunId))
                    .build();
            return gun == null ? ItemStack.EMPTY : gun;
        } catch (Exception e) {
            return ItemStack.EMPTY;
        }
    }

    /** Very rare real-attachment roll for weapon crates. Unknown ids are skipped. */
    private static ItemStack rollAttachment(RandomSource random) {
        String attachmentId = RARE_ATTACHMENT_IDS.get(random.nextInt(RARE_ATTACHMENT_IDS.size()));
        try {
            ItemStack attachment = AttachmentItemBuilder.create()
                    .setId(new ResourceLocation(attachmentId))
                    .build();
            return attachment == null ? ItemStack.EMPTY : attachment;
        } catch (Exception e) {
            return ItemStack.EMPTY;
        }
    }

    private static ItemStack rollAmmo(RandomSource random, int min, int max) {
        String ammoId = CRATE_AMMO_IDS.get(random.nextInt(CRATE_AMMO_IDS.size()));
        int count = min + random.nextInt(max - min + 1);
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

    /** Scattered placement: random empty slot first, then first-fit. */
    private static void placeScatter(ItemStackHandler handler, ItemStack stack, RandomSource random) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        int slots = handler.getSlots();
        for (int attempt = 0; attempt < 10; attempt++) {
            int slot = random.nextInt(slots);
            if (handler.getStackInSlot(slot).isEmpty()) {
                handler.setStackInSlot(slot, stack);
                return;
            }
        }
        for (int slot = 0; slot < slots; slot++) {
            if (handler.getStackInSlot(slot).isEmpty()) {
                handler.setStackInSlot(slot, stack);
                return;
            }
        }
    }

    private static boolean isEmpty(ItemStackHandler handler) {
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            if (!handler.getStackInSlot(slot).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static void clearHandler(ItemStackHandler handler) {
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            handler.setStackInSlot(slot, ItemStack.EMPTY);
        }
    }

    /**
     * Backpack blocks are always lootable, even when an old
     * {@code examplemod-common.toml} predates their addition to the default
     * {@code decorCrateBlocks} list: existing configs are never overwritten
     * by Forge, so a config-only change would stay invisible there.
     */
    private static final java.util.Set<String> ALWAYS_LOOT_BACKPACKS = java.util.Set.of(
            "zcraft_decorations:sfz_dengshanbao",
            "zcraft_decorations:sfz_dengshanbao_2",
            "zcraft_decorations:sfz_heisebeibao",
            "zcraft_decorations:sfz_heisebeibao_2",
            "zcraft_decorations:sfz_lvsebeibao");

    static boolean isLootCrate(Block block) {
        ResourceLocation name = ForgeRegistries.BLOCKS.getKey(block);
        if (name == null) {
            return false;
        }
        if (ALWAYS_LOOT_BACKPACKS.contains(name.toString())) {
            return true;
        }
        if (Config.decorCrateBlocks == null) {
            return false;
        }
        return Config.decorCrateBlocks.contains(name.toString());
    }
}
