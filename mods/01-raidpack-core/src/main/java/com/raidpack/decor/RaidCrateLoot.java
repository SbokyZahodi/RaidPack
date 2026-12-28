package com.raidpack.decor;

import com.raidpack.Config;
import com.raidpack.ExampleMod;
import com.raidpack.compat.tacz.TaczAttachmentPool;
import com.raidpack.discovery.api.RaidIntelEvent;
import com.raidpack.content.ArtefactContent;
import com.raidpack.content.TradeLootContent;
import com.raidpack.compat.tacz.GeneratedGunMode;
import com.raidpack.content.discovery.DiscoveryStashLoot;
import com.raidpack.medical.MedicalContent;
import com.raidpack.pda.QuestLocation;
import com.raidpack.region.ZoneRegion;
import com.raidpack.region.ZoneRegionStore;
import com.raidpack.world.RaidLocations;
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
 * <p>Domain: raid rules live in {@code 03-raidpack-extraction}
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
 *   and common real TaCZ attachments, ammo boxes hold big ammo stacks,
 *   toolboxes hold technical junk, safes hold valuables with a rare-artefact
 *   bonus, supply boxes hold food, backpacks hold a personal mix;</li>
 *   <li>independently of the category, one 0.5% roll per filled crate adds a
 *   stash-grade jackpot ({@link CrateJackpotRules}) on top of the ordinary
 *   contents, using the same reward set as a discovery stash; the Granit vault
 *   safe is excepted and gets its own rich haul instead.</li>
 * </ul>
 */
public final class RaidCrateLoot {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** Keep in sync with AgropromRaid.RAID_BOUNDARY_ID. */
    public static final String RAID_BOUNDARY_ID = "raid_boundary";
    /** Keep in sync with AgropromRaid.SAFE_ZONE_ID. */
    public static final String SAFE_ZONE_ID = "safe_zone";

    /** Medicine chance for generic crates: cocktail 45%, medkit 30%, army 20%, sci 5%. */
    private static final double MEDS_CHANCE = 0.08D;
    private static final double MEDS_COCKTAIL = 0.45D;
    private static final double MEDS_MEDKIT = 0.75D;
    private static final double MEDS_ARMY = 0.95D;

    /** Random TaCZ ammo chance for generic crates (10-36 rounds). */
    private static final double AMMO_CHANCE = 0.08D;
    private static final int AMMO_MIN = 10;
    private static final int AMMO_MAX = 36;

    /** Valuable loot-PDA chance for generic crates. */
    private static final double PDA_CHANCE = 0.008D;

    /** Generic food bonus chance: food is a rare find, the crate itself is not a pantry. */
    private static final double GENERIC_FOOD_CHANCE = 0.08D;

    /** Medical crates: 1-2 medicine, junk/food as small bonuses. */
    private static final double MEDICAL_SECOND_CHANCE = 0.35D;
    private static final double MEDICAL_JUNK_CHANCE = 0.15D;
    private static final double MEDICAL_FOOD_CHANCE = 0.04D;

    /**
     * Weapon crates: 1-2 ammo guaranteed, guns very rare, attachments are the
     * main find. A weapon cabinet full of optics and grips is the expected
     * haul, so the first attachment drops in 30% of weapon crates and a second
     * one in 12% of those crates.
     */
    private static final double WEAPON_SECOND_AMMO_CHANCE = 0.25D;
    private static final double WEAPON_GUN_CHANCE = 0.06D;
    private static final double WEAPON_ATTACHMENT_CHANCE = 0.30D;
    private static final double WEAPON_SECOND_ATTACHMENT_CHANCE = 0.12D;
    private static final double WEAPON_JUNK_CHANCE = 0.20D;

    /** Ammo crates: 2-3 big ammo stacks guaranteed, rare gun bonus. */
    private static final int AMMO_CRATE_MIN = 25;
    private static final int AMMO_CRATE_MAX = 60;
    private static final double AMMO_CRATE_THIRD_CHANCE = 0.50D;
    private static final double AMMO_CRATE_GUN_CHANCE = 0.03D;

    /** Tool crates: technical junk only. */
    private static final double TOOL_SECOND_CHANCE = 0.70D;
    private static final double TOOL_THIRD_CHANCE = 0.25D;

    /** One independent 1-in-100 roll per tool/weapon crate, archive or safe refill. */
    private static final double MODIFICATION_KIT_CHANCE = 0.01D;
    /** Independent 2% roll for a compact small modification kit (upgrades one full suit branch). */
    private static final double SMALL_MODIFICATION_KIT_CHANCE = 0.02D;

    /** Safes: valuables, PDA and a rare-artefact bonus. No ammo, meds or cash. */
    private static final double SAFE_VALUABLE_CHANCE = 0.80D;
    private static final double SAFE_PDA_CHANCE = 0.03D;
    private static final double SAFE_ARTEFACT_CHANCE = 0.04D;

    /**
     * One-shot seal keys for the Granit special-storage door. Roughly ten to
     * fifteen matching crates spawn per raid, so one flat percent each yields
     * about one key card every six to eight raids.
     */
    private static final double VAULT_KEY_SAFE_CHANCE = 0.025D;
    private static final double VAULT_KEY_ARCHIVE_CHANCE = 0.025D;
    private static final double VAULT_KEY_WEAPON_CHANCE = 0.018D;
    private static final double VAULT_KEY_TOOL_CHANCE = 0.014D;
    private static final double VAULT_KEY_PERSONAL_CHANCE = 0.010D;
    private static final double SVALKA_KEY_SAFE_CHANCE = 0.032D;
    private static final double SVALKA_KEY_ARCHIVE_CHANCE = 0.032D;
    private static final double SVALKA_KEY_WEAPON_CHANCE = 0.022D;
    private static final double SVALKA_KEY_TOOL_CHANCE = 0.020D;
    private static final double SVALKA_KEY_PERSONAL_CHANCE = 0.012D;
    private static final double SVALKA_TROPHY_SAFE_CHANCE = 0.055D;
    private static final double SVALKA_TROPHY_ARCHIVE_CHANCE = 0.050D;
    private static final double SVALKA_TROPHY_TOOL_CHANCE = 0.035D;
    private static final double TIER2_PASS_SAFE_CHANCE = 0.035D;
    private static final double TIER2_PASS_ARCHIVE_CHANCE = 0.030D;
    private static final double GRANIT_PASS_AGROPROM_CHANCE = 0.005D;
    private static final double GRANIT_PASS_SVALKA_CHANCE = 0.015D;

    /** Supply crates: one food guaranteed, the second stack is much less common. */
    private static final double SUPPLY_SECOND_FOOD_CHANCE = 0.25D;
    private static final double SUPPLY_JUNK_CHANCE = 0.40D;
    private static final double SUPPLY_PDA_CHANCE = 0.004D;

    /** Backpacks and suitcases: personal mix of junk and occasional food, rare PDA. */
    private static final double PERSONAL_FOOD_CHANCE = 0.18D;
    private static final double PERSONAL_JUNK_CHANCE = 0.50D;
    private static final double PERSONAL_PDA_CHANCE = 0.008D;
    private static final double PERSONAL_MEDS_CHANCE = 0.05D;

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
     * Field food for supply and personal crates: id + min/max count.
     * Only foods that have their own eating animations
     * ({@code FoodPresentation} in 05-raidpack-content); the energy drink is
     * the Project Y can, not the vanilla milk bucket.
     */
    private static final List<String[]> FOOD_IDS = List.of(
            new String[]{"minecraft:bread", "1", "3"},
            new String[]{"minecraft:cooked_beef", "1", "2"},
            new String[]{"minecraft:golden_carrot", "1", "2"},
            new String[]{"raidpack:energy_drink", "1", "2"});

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
        return fillOnRaidStart(level, RAID_BOUNDARY_ID);
    }

    public static int fillOnRaidStart(ServerLevel level, String boundaryId) {
        ZoneRegionStore regions = ZoneRegionStore.get(level);
        Optional<ZoneRegion> boundary = regions.find(boundaryId);
        if (boundary.isEmpty()) {
            LOGGER.warn("[RaidLoot] no region '{}', crates left as is", RAID_BOUNDARY_ID);
            return -1;
        }
        Optional<ZoneRegion> safeZone = regions.find(SAFE_ZONE_ID);
        ZoneRegion bounds = boundary.get();
        String dimensionId = level.dimension().location().toString();
        QuestLocation location = questLocationForBoundary(boundaryId);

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
            if (storage.isPlayerPlaced(pos)) {
                continue;
            }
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
                            if (storage.isPlayerPlaced(pos)) {
                                continue;
                            }
                            if (safeZone.isPresent() && safeZone.get().contains(dimensionId, pos)) {
                                skippedSafe++;
                                continue;
                            }
                            if (!bounds.containsHorizontal(dimensionId, pos)) {
                                continue;
                            }
                            ItemStackHandler handler = storage.getOrCreate(pos, CrateCapacity.forBlock(state.getBlock()));
                            clearHandler(handler);
                            storage.clearSearchHistory(pos);
                            fill(handler, level.random, state.getBlock(), location, pos);
                            if (boundaryId.equals(com.raidpack.world.RaidLocations.SVALKA.boundaryId())) {
                                markContractLoot(handler);
                            }
                            RaidIntelEvent.annotateContents(level, handler);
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
        if (storage.isPlayerPlaced(pos) || storage.hasHistory(pos) || !storage.isEmptyAt(pos)) {
            return false;
        }
        ItemStackHandler handler = storage.getOrCreate(pos, CrateCapacity.forBlock(block));
        fill(handler, level.random, block, questLocationForBoundary(activeBoundaryId(level)), pos);
        if (com.raidpack.pda.ContractLoot.insideSvalka(level, pos)) markContractLoot(handler);
        RaidIntelEvent.annotateContents(level, handler);
        return true;
    }

    private static void markContractLoot(ItemStackHandler handler) {
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            ItemStack stack = handler.getStackInSlot(slot);
            if (stack.getItem() instanceof TradeLootContent.LootItem) {
                com.raidpack.pda.ContractLoot.markFound(stack);
            }
        }
    }

    /** A crate takes part in raid loot: inside the boundary, outside safe zone. */
    public static boolean isRaidLootPos(ServerLevel level, BlockPos pos) {
        ZoneRegionStore regions = ZoneRegionStore.get(level);
        String boundaryId = activeBoundaryId(level);
        Optional<ZoneRegion> boundary = regions.find(boundaryId);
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
     * Boundary of the raid currently running in this level; Agroprom when no
     * player carries an active raid. Shared by the position check and the lazy
     * refill so both resolve the same destination.
     */
    private static String activeBoundaryId(ServerLevel level) {
        return level.players().stream()
                .filter(player -> player.getPersistentData().getBoolean("project_y_raid_active"))
                .findFirst().map(player -> RaidLocations.saved(
                        player.getPersistentData().getString(RaidLocations.RAID_ID_KEY))
                        .boundaryId()).orElse(RAID_BOUNDARY_ID);
    }

    /** Quest destination behind a raid boundary; unknown custom boundaries keep Agroprom loot. */
    private static QuestLocation questLocationForBoundary(String boundaryId) {
        if (boundaryId != null) {
            for (RaidLocations.Location location : RaidLocations.ALL) {
                if (boundaryId.equals(location.boundaryId())) {
                    return QuestLocation.fromId(location.id());
                }
            }
        }
        return QuestLocation.AGROPROM;
    }

    /**
     * Rolls crate contents. The handler must be empty (the caller clears it).
     * Empty slots stay empty on purpose: loot is scattered across the available slots
     * instead of being stacked from the first one.
     */
    public static void fill(ItemStackHandler handler, RandomSource random) {
        fill(handler, random, CrateCategory.GENERIC);
    }

    /** Category-aware roll: the block decides which loot table applies. */
    public static void fill(ItemStackHandler handler, RandomSource random, Block block) {
        fill(handler, random, block, QuestLocation.AGROPROM);
    }

    /**
     * Location-aware roll: the vault safe scales its gear and valuables with
     * the raid destination, ordinary crates keep their category table
     * regardless of the location.
     */
    public static void fill(ItemStackHandler handler, RandomSource random, Block block,
                            QuestLocation location) {
        fill(handler, random, block, location, null);
    }

    /** Location- and position-aware roll: resolves distinct locked-room vault safe profiles and Svalka T2 bonuses. */
    public static void fill(ItemStackHandler handler, RandomSource random, Block block,
                            QuestLocation location, BlockPos pos) {
        if (isVaultSafe(block)) {
            DiscoveryStashLoot.VaultProfile profile = profileForVaultSafe(pos);
            DiscoveryStashLoot.addVaultSafeLoot(handler, random, location, profile);
            return;
        }
        fill(handler, random, categoryFor(block), location);
    }

    private static DiscoveryStashLoot.VaultProfile profileForVaultSafe(BlockPos pos) {
        var lock = com.raidpack.content.structures.SecurityVaultDoorBlock.lockForSafe(pos);
        if (lock == null) return DiscoveryStashLoot.VaultProfile.GRANIT;
        return switch (lock) {
            case B12_STORAGE -> DiscoveryStashLoot.VaultProfile.B12_STORAGE;
            case NII_ARCHIVE -> DiscoveryStashLoot.VaultProfile.NII_ARCHIVE;
            case NII_LAB -> DiscoveryStashLoot.VaultProfile.NII_LAB;
            case SVALKA_DEPOT -> DiscoveryStashLoot.VaultProfile.SVALKA_DEPOT;
            case SVALKA_ATP -> DiscoveryStashLoot.VaultProfile.SVALKA_ATP;
            case SVALKA_SUBSTATION -> DiscoveryStashLoot.VaultProfile.SVALKA_SUBSTATION;
            case GRANIT_SHORTCUT -> DiscoveryStashLoot.VaultProfile.GRANIT;
        };
    }

    /** The brass safe of the Granit vault: a rich location-scaled haul. */
    public static boolean isVaultSafe(Block block) {
        ResourceLocation name = ForgeRegistries.BLOCKS.getKey(block);
        return name != null && "raidpack:granit_gold_safe".equals(name.toString());
    }

    /** Category-aware roll, directly by category (tests and bulk fill). */
    public static void fill(ItemStackHandler handler, RandomSource random, CrateCategory category) {
        fill(handler, random, category, QuestLocation.AGROPROM);
    }

    /** Category- and location-aware roll: keeps all Agroprom drops on Svalka and adds Tier-2 Svalka extras. */
    public static void fill(ItemStackHandler handler, RandomSource random, CrateCategory category,
                            QuestLocation location) {
        if (category == null) {
            category = CrateCategory.GENERIC;
        }
        boolean svalka = location == QuestLocation.SVALKA;
        // One roll per filled crate of any category; goes before ordinary loot so
        // the stash-grade rewards are never crowded out (see DiscoveryStashLoot.addJackpot).
        if (CrateJackpotRules.hits(random.nextDouble())) {
            DiscoveryStashLoot.addJackpot(handler, random);
        }
        double kitChance = MODIFICATION_KIT_CHANCE;
        double smallKitChance = svalka ? SMALL_MODIFICATION_KIT_CHANCE * 1.75D : SMALL_MODIFICATION_KIT_CHANCE;
        // Reserve a slot before ordinary loot so a successful rare roll is never lost.
        if ((category == CrateCategory.TOOL || category == CrateCategory.WEAPON
                || category == CrateCategory.SAFE || category == CrateCategory.ARCHIVE)
                && random.nextDouble() < kitChance) {
            placeScatter(handler, new ItemStack(
                    com.raidpack.content.ModificationKitContent.KIT.get()), random);
        }
        if ((category == CrateCategory.TOOL || category == CrateCategory.WEAPON
                || category == CrateCategory.SAFE || category == CrateCategory.ARCHIVE)
                && random.nextDouble() < smallKitChance) {
            placeScatter(handler, new ItemStack(
                    com.raidpack.content.ModificationKitContent.SMALL_KIT.get()), random);
        }
        // Svalka Tier-2 extras layered on top of Agroprom drops (Agroprom keys & rares remain intact).
        if (svalka) {
            double svalkaKeyChance = switch (category) {
                case SAFE -> SVALKA_KEY_SAFE_CHANCE;
                case ARCHIVE -> SVALKA_KEY_ARCHIVE_CHANCE;
                case WEAPON -> SVALKA_KEY_WEAPON_CHANCE;
                case TOOL -> SVALKA_KEY_TOOL_CHANCE;
                case PERSONAL -> SVALKA_KEY_PERSONAL_CHANCE;
                default -> 0.0D;
            };
            if (svalkaKeyChance > 0.0D && random.nextDouble() < svalkaKeyChance) {
                placeScatter(handler, rollSvalkaRoomKey(random, category), random);
            }
            double trophyChance = switch (category) {
                case SAFE -> SVALKA_TROPHY_SAFE_CHANCE;
                case ARCHIVE -> SVALKA_TROPHY_ARCHIVE_CHANCE;
                case TOOL -> SVALKA_TROPHY_TOOL_CHANCE;
                default -> 0.0D;
            };
            if (trophyChance > 0.0D && random.nextDouble() < trophyChance) {
                placeScatter(handler, TradeLootContent.randomSvalkaRareLoot(random), random);
            }
        }
        switch (category) {
            case MEDICAL -> fillMedical(handler, random);
            case WEAPON -> fillWeapon(handler, random);
            case AMMO -> fillAmmoCrate(handler, random);
            case TOOL -> fillTool(handler, random);
            case SAFE -> fillSafe(handler, random, location);
            case ARCHIVE -> fillArchive(handler, random, location);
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
        if (random.nextDouble() < 0.40D) {
            placeScatter(handler, rollInfectionTablet(random), random);
        }
        if (random.nextDouble() < MEDICAL_JUNK_CHANCE) {
            placeScatter(handler, TradeLootContent.randomMedicalJunkLoot(random), random);
        }
        if (random.nextDouble() < MEDICAL_FOOD_CHANCE) {
            placeScatter(handler, rollFood(random), random);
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
            if (random.nextDouble() < WEAPON_SECOND_ATTACHMENT_CHANCE) {
                placeScatter(handler, rollAttachment(random), random);
            }
        }
        if (random.nextDouble() < WEAPON_JUNK_CHANCE) {
            placeScatter(handler, TradeLootContent.randomWeaponJunkLoot(random), random);
        }
        if (random.nextDouble() < VAULT_KEY_WEAPON_CHANCE) {
            placeScatter(handler, rollRoomKey(random, CrateCategory.WEAPON), random);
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
        if (random.nextDouble() < VAULT_KEY_TOOL_CHANCE) {
            placeScatter(handler, rollRoomKey(random, CrateCategory.TOOL), random);
        }
        if (isEmpty(handler)) {
            placeScatter(handler, TradeLootContent.randomTechLoot(random), random);
        }
    }

    static double granitDungeonPassChance(QuestLocation location, CrateCategory category) {
        if (category != CrateCategory.SAFE && category != CrateCategory.ARCHIVE) {
            return 0.0D;
        }
        return location == QuestLocation.SVALKA ? GRANIT_PASS_SVALKA_CHANCE : GRANIT_PASS_AGROPROM_CHANCE;
    }

    private static void fillSafe(ItemStackHandler handler, RandomSource random, QuestLocation location) {
        if (random.nextDouble() < SAFE_VALUABLE_CHANCE) {
            placeScatter(handler, TradeLootContent.randomValuableLoot(random), random);
        }
        if (random.nextDouble() < SAFE_PDA_CHANCE) {
            placeScatter(handler, new ItemStack(ExampleMod.LOOT_PDA.get()), random);
        }
        if (random.nextDouble() < SAFE_ARTEFACT_CHANCE) {
            placeScatter(handler, ArtefactContent.randomRareLoot(random), random);
        }
        if (random.nextDouble() < VAULT_KEY_SAFE_CHANCE) {
            placeScatter(handler, rollRoomKey(random, CrateCategory.SAFE), random);
        }
        if (random.nextDouble() < TIER2_PASS_SAFE_CHANCE) {
            placeScatter(handler, new ItemStack(ExampleMod.TIER2_PASS.get()), random);
        }
        if (random.nextDouble() < granitDungeonPassChance(location, CrateCategory.SAFE)) {
            placeScatter(handler, new ItemStack(ExampleMod.GRANIT_DUNGEON_PASS.get()), random);
        }
        if (isEmpty(handler)) {
            placeScatter(handler, TradeLootContent.randomValuableLoot(random), random);
        }
    }

    private static void fillArchive(ItemStackHandler handler, RandomSource random, QuestLocation location) {
        if (random.nextDouble() < SAFE_VALUABLE_CHANCE) {
            placeScatter(handler, TradeLootContent.randomArchiveLoot(random), random);
        }
        if (random.nextDouble() < SAFE_PDA_CHANCE) {
            placeScatter(handler, new ItemStack(ExampleMod.LOOT_PDA.get()), random);
        }
        if (random.nextDouble() < SAFE_ARTEFACT_CHANCE) {
            placeScatter(handler, ArtefactContent.randomRareLoot(random), random);
        }
        if (random.nextDouble() < VAULT_KEY_ARCHIVE_CHANCE) {
            placeScatter(handler, rollRoomKey(random, CrateCategory.ARCHIVE), random);
        }
        if (random.nextDouble() < TIER2_PASS_ARCHIVE_CHANCE) {
            placeScatter(handler, new ItemStack(ExampleMod.TIER2_PASS.get()), random);
        }
        if (random.nextDouble() < granitDungeonPassChance(location, CrateCategory.ARCHIVE)) {
            placeScatter(handler, new ItemStack(ExampleMod.GRANIT_DUNGEON_PASS.get()), random);
        }
        if (random.nextDouble() < 0.06D) {
            placeScatter(handler, com.raidpack.content.RadioCassetteContent.randomCassette(random), random);
        }
        if (isEmpty(handler)) {
            placeScatter(handler, TradeLootContent.randomArchiveLoot(random), random);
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
        if (random.nextDouble() < PERSONAL_MEDS_CHANCE) {
            placeScatter(handler, rollMeds(random), random);
        }
        if (random.nextDouble() < PERSONAL_PDA_CHANCE) {
            placeScatter(handler, new ItemStack(ExampleMod.LOOT_PDA.get()), random);
        }
        if (random.nextDouble() < 0.03D) {
            placeScatter(handler, com.raidpack.content.RadioCassetteContent.randomCassette(random), random);
        }
        if (random.nextDouble() < VAULT_KEY_PERSONAL_CHANCE) {
            placeScatter(handler, rollRoomKey(random, CrateCategory.PERSONAL), random);
        }
        if (isEmpty(handler)) {
            placeScatter(handler, TradeLootContent.randomCommonLoot(random), random);
        }
    }

    /** Weighted one-shot room key drop matching the container's thematic flavor. */
    private static ItemStack rollRoomKey(RandomSource random, CrateCategory category) {
        int roll = random.nextInt(100);
        return switch (category) {
            case ARCHIVE -> roll < 35 ? new ItemStack(ExampleMod.NII_ARCHIVE_KEY.get())
                    : roll < 60 ? new ItemStack(ExampleMod.NII_LAB_KEY.get())
                    : roll < 80 ? new ItemStack(ExampleMod.GRANIT_VAULT_KEY.get())
                    : new ItemStack(ExampleMod.BUNKER_B12_KEY.get());
            case WEAPON -> roll < 40 ? new ItemStack(ExampleMod.GRANIT_VAULT_KEY.get())
                    : roll < 80 ? new ItemStack(ExampleMod.BUNKER_B12_KEY.get())
                    : new ItemStack(ExampleMod.NII_LAB_KEY.get());
            case TOOL -> roll < 45 ? new ItemStack(ExampleMod.BUNKER_B12_KEY.get())
                    : roll < 80 ? new ItemStack(ExampleMod.NII_LAB_KEY.get())
                    : new ItemStack(ExampleMod.NII_ARCHIVE_KEY.get());
            default -> roll < 30 ? new ItemStack(ExampleMod.BUNKER_B12_KEY.get())
                    : roll < 60 ? new ItemStack(ExampleMod.NII_ARCHIVE_KEY.get())
                    : roll < 80 ? new ItemStack(ExampleMod.NII_LAB_KEY.get())
                    : new ItemStack(ExampleMod.GRANIT_VAULT_KEY.get());
        };
    }

    /** Weighted Tier-2 Svalka room key drop matching the container's thematic flavor. */
    private static ItemStack rollSvalkaRoomKey(RandomSource random, CrateCategory category) {
        int roll = random.nextInt(100);
        return switch (category) {
            case ARCHIVE -> roll < 50 ? new ItemStack(ExampleMod.SVALKA_ATP_KEY.get())
                    : roll < 80 ? new ItemStack(ExampleMod.SVALKA_DEPOT_KEY.get())
                    : new ItemStack(ExampleMod.SVALKA_SUBSTATION_KEY.get());
            case TOOL -> roll < 50 ? new ItemStack(ExampleMod.SVALKA_SUBSTATION_KEY.get())
                    : roll < 85 ? new ItemStack(ExampleMod.SVALKA_DEPOT_KEY.get())
                    : new ItemStack(ExampleMod.SVALKA_ATP_KEY.get());
            case WEAPON -> roll < 45 ? new ItemStack(ExampleMod.SVALKA_DEPOT_KEY.get())
                    : roll < 80 ? new ItemStack(ExampleMod.SVALKA_ATP_KEY.get())
                    : new ItemStack(ExampleMod.SVALKA_SUBSTATION_KEY.get());
            default -> roll < 35 ? new ItemStack(ExampleMod.SVALKA_DEPOT_KEY.get())
                    : roll < 70 ? new ItemStack(ExampleMod.SVALKA_ATP_KEY.get())
                    : new ItemStack(ExampleMod.SVALKA_SUBSTATION_KEY.get());
        };
    }

    private static void fillGeneric(ItemStackHandler handler, RandomSource random) {
        placeScatter(handler, TradeLootContent.randomCommonLoot(random), random);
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
        if (random.nextDouble() < 0.015D) {
            placeScatter(handler, com.raidpack.content.RadioCassetteContent.randomCassette(random), random);
        }
        if (isEmpty(handler)) {
            placeScatter(handler, rollMeds(random), random);
        }
    }

    private static ItemStack rollMeds(RandomSource random) {
        double roll = random.nextDouble();
        if (roll < 0.14D) {
            return rollInfectionTablet(random);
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

    private static ItemStack rollInfectionTablet(RandomSource random) {
        int pick = random.nextInt(100);
        if (pick < 30) return new ItemStack(MedicalContent.ANTIRAD_TABLETS.get());
        if (pick < 55) return new ItemStack(MedicalContent.BIO_SORBENT_TABLETS.get());
        if (pick < 75) return new ItemStack(MedicalContent.PSI_BLOCKER_TABLETS.get());
        return new ItemStack(MedicalContent.ENTEROSORBENT_TABLETS.get());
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
            return GeneratedGunMode.preferAutomatic(gun);
        } catch (Exception e) {
            return ItemStack.EMPTY;
        }
    }

    /**
     * Real-attachment roll for weapon crates: any attachment of the running
     * pack, see {@link TaczAttachmentPool}. Unknown ids are skipped.
     */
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
     * Containers added to the default {@code decorCrateBlocks} list after the
     * first config files were written are always lootable: Forge never
     * overwrites an existing {@code raidpack-common.toml}, so a config-only
     * change would stay invisible for returning players. Includes the shelter
     * backpacks, the fridge, food cabinets, cupboards and the document cabinet.
     */
    private static final java.util.Set<String> ALWAYS_LOOT_CRATES = java.util.Set.of(
            "zcraft_decorations:sfz_dengshanbao",
            "zcraft_decorations:sfz_dengshanbao_2",
            "zcraft_decorations:sfz_heisebeibao",
            "zcraft_decorations:sfz_heisebeibao_2",
            "zcraft_decorations:sfz_lvsebeibao",
            "zcraft_decorations:sfz_bingxiang",
            "zcraft_decorations:sfz_lengdongcang",
            "zcraft_decorations:sfz_shipingui",
            "zcraft_decorations:sfz_daxingshipingui",
            "zcraft_decorations:sfz_kongshipingui",
            "zcraft_decorations:sfz_ju_zi",
            "zcraft_decorations:sfz_kong_ju_zi",
            "zcraft_decorations:sfz_mu_yi_ju_guan",
            "zcraft_decorations:sfz_wenjiangui",
            "zcraft_decorations:sfz_caidanxiang",
            "zcraft_decorations:tie_gui_2",
            "raidpack:granit_gold_safe",
            "raidpack:hideout_junk_box",
            "raidpack:hideout_ammo_box",
            "raidpack:hideout_med_cabinet",
            "raidpack:hideout_vault_safe");

    public static boolean isLootCrate(Block block) {
        ResourceLocation name = ForgeRegistries.BLOCKS.getKey(block);
        if (name == null) {
            return false;
        }
        if (ALWAYS_LOOT_CRATES.contains(name.toString())) {
            return true;
        }
        if (Config.decorCrateBlocks == null) {
            return false;
        }
        return Config.decorCrateBlocks.contains(name.toString());
    }
}
