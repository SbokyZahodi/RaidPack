package com.raidpack.extraction.granit;

import com.raidpack.ExampleMod;
import com.raidpack.armor.ArmorDurability;
import com.raidpack.compat.tacz.GeneratedGunMode;
import com.raidpack.compat.tacz.StashWeaponAttachments;
import com.raidpack.compat.tacz.TaczAttachmentPool;
import com.raidpack.compat.tacz.UniqueWeapons;
import com.raidpack.content.ArtefactContent;
import com.raidpack.content.ArtefactDetectorContent;
import com.raidpack.content.ModificationKitContent;
import com.raidpack.content.NvgContent;
import com.raidpack.content.artefact.ArtefactItem;
import com.raidpack.decor.CrateCapacity;
import com.raidpack.decor.CrateCategory;
import com.raidpack.decor.DecorCrateStorage;
import com.raidpack.decor.RaidCrateLoot;
import com.raidpack.medical.MedicalContent;
import com.raidpack.pda.RatingProgression;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Thematic three-tier underground research-laboratory loot table for Object "Granit":
 * <ul>
 *   <li><b>Level I (Y &gt;= 40 — Checkpoint, Guard Barracks, Armory, Filtration):</b> Guard weapons/armor/ammo/attachments,
 *       mid-tier laboratory &amp; security salvage (dosimeters, encrypted flash drives, armor parts, optical lenses,
 *       radios, vacuum tubes, building plans, secret files) and field chem/med supplies.</li>
 *   <li><b>Level II (24 &lt;= Y &lt; 40 — Bio-Theater, Research Labs, Server &amp; Med Blocks):</b> High-value NII
 *       research containers, prototype night optics, classified Object Y folders, scientific devices
 *       (detectors, armor mod kits, headlamps), veteran/master guns
 *       (with unique blueprint roll) &amp; suits, plus bright rare artefacts in safes (cryo capsules excluded).</li>
 *   <li><b>Level III (Y &lt; 24 — Catastrophe Hall &amp; Adjoining Secret Archive):</b> Guaranteed
 *       {@code raidpack:granit_incident_report} (250 000 RUB) + 2 bright rare artefacts + large mod kit +
 *       sealed NII research container + Object Y folder in the Archive gold safe, plus classified archive dossiers,
 *       safes and deep-tier bio/psi survival refills.</li>
 * </ul>
 * Strictly excludes physical cash, bandit/civilian jewelry, surface junk and Svalka-exclusive trophies.
 */
public final class GranitDungeonLoot {
    /** Decorative lab props that happen to be in global loot lists but must stay non-loot in Granit. */
    private static final Set<String> EXCLUDED_DUNGEON_PROPS = Set.of(
            "zcraft_decorations:sfz_lengdongcang"
    );

    // Active container counts per floor on the v4 layout (L1=32, L2=34, L3=48 + 1 gold vault safe).
    public static final int LEVEL1_CRATE_MIN = 25;
    public static final int LEVEL1_CRATE_MAX = 30;
    public static final int LEVEL2_CRATE_MIN = 27;
    public static final int LEVEL2_CRATE_MAX = 32;
    public static final int LEVEL3_CRATE_MIN = 26;
    public static final int LEVEL3_CRATE_MAX = 34;

    public static final int MAX_GUNS_PER_RUN = 5;
    public static final int MAX_GUNS_L1 = 2;
    public static final int MAX_GUNS_L2 = 3;
    public static final int MAX_ARMORS_PER_RUN = 4;
    public static final int MAX_ARMORS_L1 = 2;
    public static final int MAX_ARMORS_L2 = 2;
    public static final int MAX_DEVICES_PER_RUN = 8;
    public static final int MAX_BONUS_ARTEFACTS_PER_RUN = 3;

    private static final List<String> LEVEL1_GUNS = List.of(
            "tacz:hk_mp5a5", "tacz:ump45", "tacz:m870", "tacz:m4a1", "tacz:ak47", "tacz:sks_tactical");
    private static final List<String> LEVEL2_GUNS = List.of(
            "tacz:ak47", "tacz:scar_l", "tacz:fn_fal", "tacz:aug", "tacz:m1014", "tacz:spas_12", "tacz:p90", "tacz:vector45");

    private static final List<String> LEVEL1_ARMORS = List.of(
            "raidpack:legacy_armor_zarya", "raidpack:legacy_armor_berill",
            "raidpack:legacy_armor_ao2", "raidpack:legacy_armor_seva");
    private static final List<String> LEVEL2_ARMORS = List.of(
            "raidpack:legacy_armor_ao3", "raidpack:legacy_armor_ao4",
            "raidpack:legacy_armor_albatros_scout", "raidpack:legacy_armor_bulat",
            "raidpack:legacy_armor_altyn", "raidpack:legacy_armor_tonga");

    private static final List<String> VETERAN_AMMO = List.of(
            "tacz:556x45", "tacz:762x39", "tacz:12g", "tacz:308", "tacz:9mm", "tacz:45acp", "tacz:57x28");

    /** Level I core lab & security-garrison salvage (3 200 - 12 000 RUB; strictly underground-lab themed). */
    public static final List<String> LEVEL1_VALUABLE_IDS = List.of(
            "encrypted_flash_drive",
            "pocket_dosimeter",
            "armor_parts",
            "dead_laptop",
            "optical_lens_set",
            "building_plan",
            "field_radio",
            "army_radio_tube",
            "audio_cassette",
            "secret_file");

    /** Level I armory & ammo-room salvage (4 200 - 22 000 RUB). */
    public static final List<String> LEVEL1_GUARD_IDS = List.of(
            "armor_parts",
            "optical_lens_set",
            "field_radio",
            "pocket_dosimeter",
            "prototype_night_optics");

    /** Level I safe-specific high-value dossiers & lab prototypes (7 000 - 28 000 RUB). */
    public static final List<String> LEVEL1_SAFE_IDS = List.of(
            "encrypted_flash_drive",
            "secret_file",
            "object_y_folder",
            "prototype_night_optics",
            "sealed_research_container");

    /** Level I medical-block lab instruments & filters (1 600 - 7 000 RUB). */
    public static final List<String> LEVEL1_MED_LAB_IDS = List.of(
            "pocket_dosimeter",
            "optical_lens_set",
            "encrypted_flash_drive",
            "gas_mask_filter");

    /** Secondary lab consumables/documents added only as bonus slots (1 200 - 1 600 RUB). */
    public static final List<String> LEVEL1_SUPPORT_IDS = List.of(
            "gas_mask_filter",
            "hard_drive",
            "technical_blueprints",
            "facility_pass",
            "precision_screwdriver_set");

    /** Level II research-sector valuables (3 500 - 28 000 RUB). */
    public static final List<String> LEVEL2_VALUABLE_IDS = List.of(
            "sealed_research_container",
            "prototype_night_optics",
            "object_y_folder",
            "secret_file",
            "encrypted_flash_drive",
            "pocket_dosimeter",
            "armor_parts",
            "dead_laptop",
            "optical_lens_set",
            "building_plan",
            "army_radio_tube");

    /** Level II filing cabinets & office archives (3 200 - 20 000 RUB). */
    public static final List<String> LEVEL2_ARCHIVE_IDS = List.of(
            "object_y_folder",
            "secret_file",
            "encrypted_flash_drive",
            "dead_laptop",
            "building_plan",
            "audio_cassette");

    /** Level II & III bio-theater / medical-lab specimen salvage (1 600 - 28 000 RUB). */
    public static final List<String> LEVEL2_BIO_IDS = List.of(
            "sealed_research_container",
            "pocket_dosimeter",
            "encrypted_flash_drive",
            "optical_lens_set",
            "gas_mask_filter");

    /** Level III high-tier classified trophies & lab prototypes (7 000 - 28 000 RUB). */
    public static final List<String> LEVEL3_VALUABLE_IDS = List.of(
            "sealed_research_container",
            "prototype_night_optics",
            "object_y_folder",
            "secret_file",
            "encrypted_flash_drive");

    /** Level III Secret Archive filing cabinets (3 200 - 28 000 RUB, biased toward classified dossiers). */
    public static final List<String> LEVEL3_ARCHIVE_IDS = List.of(
            "object_y_folder",
            "secret_file",
            "sealed_research_container",
            "encrypted_flash_drive",
            "building_plan",
            "audio_cassette");

    private record CrateSpot(BlockPos pos, Block block) { }

    /** Per-run rare-drop cap tracker balancing generous rewards with progression integrity. */
    static final class RunBudget {
        int gunsTotal;
        int gunsL1;
        int gunsL2;
        int armorsTotal;
        int armorsL1;
        int armorsL2;
        int devices;
        int bonusArtefacts;

        boolean takeGun(int floor) {
            if (gunsTotal >= MAX_GUNS_PER_RUN) return false;
            if (floor == 1 && gunsL1 >= MAX_GUNS_L1) return false;
            if (floor == 2 && gunsL2 >= MAX_GUNS_L2) return false;
            gunsTotal++;
            if (floor == 1) gunsL1++;
            else if (floor == 2) gunsL2++;
            return true;
        }

        boolean takeArmor(int floor) {
            if (armorsTotal >= MAX_ARMORS_PER_RUN) return false;
            if (floor == 1 && armorsL1 >= MAX_ARMORS_L1) return false;
            if (floor == 2 && armorsL2 >= MAX_ARMORS_L2) return false;
            armorsTotal++;
            if (floor == 1) armorsL1++;
            else if (floor == 2) armorsL2++;
            return true;
        }

        boolean takeDevice() {
            if (devices >= MAX_DEVICES_PER_RUN) return false;
            devices++;
            return true;
        }

        boolean takeBonusArtefact() {
            if (bonusArtefacts >= MAX_BONUS_ARTEFACTS_PER_RUN) return false;
            bonusArtefacts++;
            return true;
        }
    }

    private GranitDungeonLoot() { }

    /** Every TradeLootContent id referenced by any Granit floor/category pool (for unit verification). */
    public static Set<String> allCuratedTradeLootIds() {
        Set<String> all = new LinkedHashSet<>();
        all.addAll(LEVEL1_VALUABLE_IDS);
        all.addAll(LEVEL1_GUARD_IDS);
        all.addAll(LEVEL1_SAFE_IDS);
        all.addAll(LEVEL1_MED_LAB_IDS);
        all.addAll(LEVEL1_SUPPORT_IDS);
        all.addAll(LEVEL2_VALUABLE_IDS);
        all.addAll(LEVEL2_ARCHIVE_IDS);
        all.addAll(LEVEL2_BIO_IDS);
        all.addAll(LEVEL3_VALUABLE_IDS);
        all.addAll(LEVEL3_ARCHIVE_IDS);
        return Collections.unmodifiableSet(all);
    }

    /** True when a globally lootable block id is decorative set-dressing in Granit (e.g. cryo capsules). */
    public static boolean isExcludedPropId(String blockId) {
        return blockId != null && EXCLUDED_DUNGEON_PROPS.contains(blockId);
    }

    private static boolean isExcludedDungeonProp(Block block) {
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(block);
        return id != null && isExcludedPropId(id.toString());
    }

    /** Clamps a rolled stack count to the item's valid max stack size. */
    public static int clampStackCount(int rolledCount, int maxStackSize) {
        int max = Math.max(1, maxStackSize);
        return Math.max(1, Math.min(rolledCount, max));
    }

    /**
     * Refills a generous, randomized subset of containers per floor inside the Granit
     * dungeon bounds for a fresh run; excluded cryo props stay empty and safes are prioritized.
     */
    public static int refillDungeon(ServerLevel level) {
        GranitDungeonLayout.Box3D b = GranitDungeonLayout.DUNGEON_BOUNDS;
        DecorCrateStorage storage = DecorCrateStorage.get(level);
        RandomSource random = level.random;

        for (BlockPos stored : storage.storedPositions()) {
            if (!storage.isPlayerPlaced(stored) && b.contains(stored)) {
                ItemStackHandler h = storage.getIfExists(stored);
                if (h != null) clearHandler(h);
                storage.clearSearchHistory(stored);
            }
        }

        List<CrateSpot> level1 = new ArrayList<>();
        List<CrateSpot> level2 = new ArrayList<>();
        List<CrateSpot> level3 = new ArrayList<>();
        List<CrateSpot> vaultSafes = new ArrayList<>();

        for (int x = b.minX(); x <= b.maxX(); x++) {
            for (int z = b.minZ(); z <= b.maxZ(); z++) {
                if (!level.hasChunk(x >> 4, z >> 4)) continue;
                for (int y = b.minY(); y <= b.maxY(); y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    BlockState state = level.getBlockState(pos);
                    Block block = state.getBlock();
                    if (!RaidCrateLoot.isLootCrate(block) || storage.isPlayerPlaced(pos)) {
                        continue;
                    }
                    if (isExcludedDungeonProp(block)) {
                        ItemStackHandler existing = storage.getIfExists(pos);
                        if (existing != null) clearHandler(existing);
                        storage.clearSearchHistory(pos);
                        continue;
                    }
                    if (pos.equals(GranitDungeonLayout.ARCHIVE_REPORT_SAFE_POS) || RaidCrateLoot.isVaultSafe(block)) {
                        vaultSafes.add(new CrateSpot(pos, block));
                        continue;
                    }
                    int floor = GranitDungeonLayout.levelOfY(y);
                    switch (floor) {
                        case 1 -> level1.add(new CrateSpot(pos, block));
                        case 2 -> level2.add(new CrateSpot(pos, block));
                        default -> level3.add(new CrateSpot(pos, block));
                    }
                }
            }
        }

        RunBudget budget = new RunBudget();
        int filled = 0;

        for (CrateSpot safe : vaultSafes) {
            ItemStackHandler handler = storage.getOrCreate(safe.pos(), CrateCapacity.forBlock(safe.block()));
            clearHandler(handler);
            storage.clearSearchHistory(safe.pos());
            fillLevel3ReportSafe(handler, random);
            filled++;
        }

        filled += refillFloorSubset(storage, random, level1, 1,
                LEVEL1_CRATE_MIN + random.nextInt(LEVEL1_CRATE_MAX - LEVEL1_CRATE_MIN + 1), budget);
        filled += refillFloorSubset(storage, random, level2, 2,
                LEVEL2_CRATE_MIN + random.nextInt(LEVEL2_CRATE_MAX - LEVEL2_CRATE_MIN + 1), budget);
        filled += refillFloorSubset(storage, random, level3, 3,
                LEVEL3_CRATE_MIN + random.nextInt(LEVEL3_CRATE_MAX - LEVEL3_CRATE_MIN + 1), budget);

        storage.setDirty();
        return filled;
    }

    private static int refillFloorSubset(DecorCrateStorage storage, RandomSource random,
                                         List<CrateSpot> spots, int floor, int targetCount, RunBudget budget) {
        if (spots.isEmpty() || targetCount <= 0) return 0;
        // Always prioritize safes on each floor so a locked lab safe is never skipped by random thinning.
        List<CrateSpot> safes = new ArrayList<>();
        List<CrateSpot> others = new ArrayList<>();
        for (CrateSpot spot : spots) {
            if (RaidCrateLoot.categoryFor(spot.block()) == CrateCategory.SAFE) {
                safes.add(spot);
            } else {
                others.add(spot);
            }
        }
        shuffle(safes, random);
        shuffle(others, random);
        List<CrateSpot> ordered = new ArrayList<>(spots.size());
        ordered.addAll(safes);
        ordered.addAll(others);

        int limit = Math.min(targetCount, ordered.size());
        int filled = 0;
        for (int i = 0; i < ordered.size(); i++) {
            CrateSpot spot = ordered.get(i);
            if (i < limit) {
                ItemStackHandler handler = storage.getOrCreate(spot.pos(), CrateCapacity.forBlock(spot.block()));
                clearHandler(handler);
                storage.clearSearchHistory(spot.pos());
                CrateCategory cat = RaidCrateLoot.categoryFor(spot.block());
                switch (floor) {
                    case 1 -> fillLevel1Gear(handler, random, cat, budget);
                    case 2 -> fillLevel2Lab(handler, random, cat, budget);
                    default -> fillLevel3Archive(handler, random, cat, budget);
                }
                filled++;
            } else {
                ItemStackHandler existing = storage.getIfExists(spot.pos());
                if (existing != null) clearHandler(existing);
                storage.clearSearchHistory(spot.pos());
            }
        }
        return filled;
    }

    private static void fillLevel1Gear(ItemStackHandler handler, RandomSource random,
                                       CrateCategory cat, RunBudget budget) {
        switch (cat) {
            case WEAPON -> {
                if (random.nextDouble() < 0.38D && budget.takeGun(1)) {
                    placeScatter(handler, rollGun(random, LEVEL1_GUNS, false), random);
                }
                if (random.nextDouble() < 0.26D && budget.takeArmor(1)) {
                    placeScatter(handler, rollArmor(random, LEVEL1_ARMORS), random);
                }
                placeScatter(handler, rollAttachment(random), random);
                placeScatter(handler, rollAmmo(random, 24, 48), random);
                if (random.nextDouble() < 0.65D) {
                    placeScatter(handler, rollCuratedValuable(random, LEVEL1_GUARD_IDS), random);
                }
            }
            case AMMO -> {
                placeScatter(handler, rollAmmo(random, 32, 56), random);
                placeScatter(handler, rollAmmo(random, 24, 44), random);
                if (random.nextDouble() < 0.50D) {
                    placeScatter(handler, rollAttachment(random), random);
                }
                if (random.nextDouble() < 0.55D) {
                    placeScatter(handler, rollCuratedValuable(random, LEVEL1_GUARD_IDS), random);
                }
            }
            case MEDICAL -> {
                placeScatter(handler, rollDungeonMed(random, false), random);
                placeScatter(handler, rollChem(random), random);
                if (random.nextDouble() < 0.60D) {
                    placeScatter(handler, rollCuratedValuable(random, LEVEL1_MED_LAB_IDS), random);
                }
                if (random.nextDouble() < 0.30D) {
                    placeScatter(handler, rollChem(random), random);
                }
            }
            case TOOL -> {
                if (random.nextDouble() < 0.40D && budget.takeDevice()) {
                    placeScatter(handler, rollLevel1Device(random), random);
                }
                placeScatter(handler, rollCuratedValuable(random, LEVEL1_VALUABLE_IDS), random);
                if (random.nextDouble() < 0.65D) {
                    placeScatter(handler, rollCuratedValuable(random, LEVEL1_SUPPORT_IDS), random);
                }
            }
            case SAFE -> {
                placeScatter(handler, rollCuratedValuable(random, LEVEL1_SAFE_IDS), random);
                if (random.nextDouble() < 0.85D) {
                    placeScatter(handler, rollCuratedValuable(random, LEVEL1_VALUABLE_IDS), random);
                }
                if (random.nextDouble() < 0.45D) {
                    placeScatter(handler, rollCuratedValuable(random, LEVEL1_SAFE_IDS), random);
                }
                if (random.nextDouble() < 0.35D && budget.takeArmor(1)) {
                    placeScatter(handler, rollArmor(random, LEVEL1_ARMORS), random);
                } else if (random.nextDouble() < 0.40D && budget.takeDevice()) {
                    placeScatter(handler, rollLevel1Device(random), random);
                }
            }
            case ARCHIVE -> {
                placeScatter(handler, rollCuratedValuable(random, LEVEL2_ARCHIVE_IDS), random);
                if (random.nextDouble() < 0.75D) {
                    placeScatter(handler, rollCuratedValuable(random, LEVEL1_VALUABLE_IDS), random);
                }
                if (random.nextDouble() < 0.55D) {
                    placeScatter(handler, rollCuratedValuable(random, LEVEL1_SUPPORT_IDS), random);
                }
            }
            default -> {
                placeScatter(handler, rollCuratedValuable(random, LEVEL1_VALUABLE_IDS), random);
                if (random.nextDouble() < 0.50D) {
                    placeScatter(handler, rollCuratedValuable(random, LEVEL1_SUPPORT_IDS), random);
                }
                if (random.nextDouble() < 0.55D) {
                    placeScatter(handler, rollAmmo(random, 18, 36), random);
                }
                if (random.nextDouble() < 0.45D) {
                    placeScatter(handler, rollDungeonMed(random, false), random);
                }
                if (random.nextDouble() < 0.30D) {
                    placeScatter(handler, rollAttachment(random), random);
                }
            }
        }
    }

    private static void fillLevel2Lab(ItemStackHandler handler, RandomSource random,
                                      CrateCategory cat, RunBudget budget) {
        switch (cat) {
            case SAFE -> {
                placeScatter(handler, rollCuratedValuable(random, LEVEL3_VALUABLE_IDS), random);
                if (random.nextDouble() < 0.80D) {
                    placeScatter(handler, rollCuratedValuable(random, LEVEL2_VALUABLE_IDS), random);
                }
                if (random.nextDouble() < 0.42D && budget.takeDevice()) {
                    placeScatter(handler, rollDevice(random), random);
                }
                if (random.nextDouble() < 0.35D) {
                    placeScatter(handler, rollCuratedValuable(random, LEVEL3_VALUABLE_IDS), random);
                }
                if (random.nextDouble() < 0.40D && budget.takeBonusArtefact()) {
                    placeScatter(handler, rollRareArtefact(random), random);
                }
                if (random.nextDouble() < 0.36D && budget.takeGun(2)) {
                    placeScatter(handler, rollGun(random, LEVEL2_GUNS, true), random);
                } else if (random.nextDouble() < 0.32D && budget.takeArmor(2)) {
                    placeScatter(handler, rollArmor(random, LEVEL2_ARMORS), random);
                }
            }
            case ARCHIVE -> {
                placeScatter(handler, rollCuratedValuable(random, LEVEL2_ARCHIVE_IDS), random);
                if (random.nextDouble() < 0.80D) {
                    placeScatter(handler, rollCuratedValuable(random, LEVEL2_ARCHIVE_IDS), random);
                }
                if (random.nextDouble() < 0.22D && budget.takeDevice()) {
                    placeScatter(handler, rollDevice(random), random);
                }
            }
            case WEAPON, AMMO -> {
                if (cat == CrateCategory.WEAPON && random.nextDouble() < 0.40D && budget.takeGun(2)) {
                    placeScatter(handler, rollGun(random, LEVEL2_GUNS, true), random);
                }
                if (random.nextDouble() < 0.30D && budget.takeArmor(2)) {
                    placeScatter(handler, rollArmor(random, LEVEL2_ARMORS), random);
                }
                placeScatter(handler, rollAmmo(random, 30, 56), random);
                if (random.nextDouble() < 0.55D) {
                    placeScatter(handler, rollAttachment(random), random);
                }
                placeScatter(handler, rollCuratedValuable(random, LEVEL2_VALUABLE_IDS), random);
            }
            case TOOL -> {
                if (random.nextDouble() < 0.55D && budget.takeDevice()) {
                    placeScatter(handler, rollDevice(random), random);
                }
                placeScatter(handler, rollCuratedValuable(random, LEVEL2_VALUABLE_IDS), random);
                if (random.nextDouble() < 0.60D) {
                    placeScatter(handler, rollCuratedValuable(random, LEVEL2_VALUABLE_IDS), random);
                }
                if (random.nextDouble() < 0.35D) {
                    placeScatter(handler, rollAttachment(random), random);
                }
            }
            case MEDICAL -> {
                placeScatter(handler, rollDungeonMed(random, true), random);
                placeScatter(handler, rollChem(random), random);
                if (random.nextDouble() < 0.50D) {
                    placeScatter(handler, rollChem(random), random);
                }
                if (random.nextDouble() < 0.65D) {
                    placeScatter(handler, rollCuratedValuable(random, LEVEL2_BIO_IDS), random);
                }
            }
            default -> {
                placeScatter(handler, rollCuratedValuable(random, LEVEL2_VALUABLE_IDS), random);
                if (random.nextDouble() < 0.65D) {
                    placeScatter(handler, rollCuratedValuable(random, LEVEL2_VALUABLE_IDS), random);
                }
                if (random.nextDouble() < 0.55D) {
                    placeScatter(handler, rollChem(random), random);
                }
                if (random.nextDouble() < 0.30D && budget.takeDevice()) {
                    placeScatter(handler, rollDevice(random), random);
                }
                if (random.nextDouble() < 0.35D && budget.takeGun(2)) {
                    placeScatter(handler, rollGun(random, LEVEL2_GUNS, true), random);
                } else if (random.nextDouble() < 0.30D && budget.takeArmor(2)) {
                    placeScatter(handler, rollArmor(random, LEVEL2_ARMORS), random);
                }
            }
        }
    }

    private static void fillLevel3ReportSafe(ItemStackHandler handler, RandomSource random) {
        // Guaranteed centerpiece reward: 250 000 RUB automated emergency data carrier + 2 bright rare artefacts +
        // large mod kit + sealed NII research container (28k) + Object Y dossier (20k).
        placeScatter(handler, new ItemStack(ExampleMod.GRANIT_INCIDENT_REPORT.get()), random);
        placeScatter(handler, rollRareArtefact(random), random);
        placeScatter(handler, rollRareArtefact(random), random);
        placeScatter(handler, new ItemStack(ModificationKitContent.KIT.get()), random);
        placeScatter(handler, resolveTradeLoot("sealed_research_container"), random);
        placeScatter(handler, resolveTradeLoot("object_y_folder"), random);
    }

    private static void fillLevel3Archive(ItemStackHandler handler, RandomSource random,
                                          CrateCategory cat, RunBudget budget) {
        switch (cat) {
            case MEDICAL -> {
                placeScatter(handler, new ItemStack(MedicalContent.SCI_MEDKIT.get()), random);
                placeScatter(handler, rollChem(random), random);
                placeScatter(handler, new ItemStack(MedicalContent.ENTEROSORBENT_TABLETS.get()), random);
                if (random.nextDouble() < 0.50D) {
                    placeScatter(handler, new ItemStack(random.nextBoolean()
                            ? MedicalContent.MORPHINE.get()
                            : MedicalContent.MED_COCKTAIL.get()), random);
                }
                if (random.nextDouble() < 0.50D) {
                    placeScatter(handler, rollCuratedValuable(random, LEVEL2_BIO_IDS), random);
                }
            }
            case AMMO, WEAPON -> {
                placeScatter(handler, rollAmmo(random, 32, 56), random);
                placeScatter(handler, rollAmmo(random, 24, 44), random);
                if (random.nextDouble() < 0.50D) {
                    placeScatter(handler, new ItemStack(MedicalContent.MED_COCKTAIL.get()), random);
                }
                placeScatter(handler, rollCuratedValuable(random, LEVEL3_VALUABLE_IDS), random);
            }
            case SAFE -> {
                placeScatter(handler, rollCuratedValuable(random, LEVEL3_VALUABLE_IDS), random);
                placeScatter(handler, rollCuratedValuable(random, LEVEL3_VALUABLE_IDS), random);
                if (random.nextDouble() < 0.50D) {
                    placeScatter(handler, rollCuratedValuable(random, LEVEL3_VALUABLE_IDS), random);
                }
                if (random.nextDouble() < 0.55D && budget.takeBonusArtefact()) {
                    placeScatter(handler, rollRareArtefact(random), random);
                }
                if (random.nextDouble() < 0.45D && budget.takeDevice()) {
                    placeScatter(handler, rollDevice(random), random);
                }
            }
            case ARCHIVE -> {
                placeScatter(handler, rollCuratedValuable(random, LEVEL3_ARCHIVE_IDS), random);
                if (random.nextDouble() < 0.65D) {
                    placeScatter(handler, rollCuratedValuable(random, LEVEL3_ARCHIVE_IDS), random);
                }
                if (random.nextDouble() < 0.50D) {
                    placeScatter(handler, rollChem(random), random);
                }
            }
            case TOOL -> {
                placeScatter(handler, rollCuratedValuable(random, LEVEL3_VALUABLE_IDS), random);
                if (random.nextDouble() < 0.55D) {
                    placeScatter(handler, rollCuratedValuable(random, LEVEL3_VALUABLE_IDS), random);
                }
                if (random.nextDouble() < 0.50D && budget.takeDevice()) {
                    placeScatter(handler, rollDevice(random), random);
                }
                if (random.nextDouble() < 0.60D) {
                    placeScatter(handler, rollChem(random), random);
                }
            }
            default -> {
                placeScatter(handler, rollCuratedValuable(random, LEVEL3_VALUABLE_IDS), random);
                if (random.nextDouble() < 0.55D) {
                    placeScatter(handler, rollCuratedValuable(random, LEVEL3_VALUABLE_IDS), random);
                }
                if (random.nextDouble() < 0.60D) {
                    placeScatter(handler, rollChem(random), random);
                }
            }
        }
    }

    private static ItemStack rollCuratedValuable(RandomSource random, List<String> pool) {
        if (pool == null || pool.isEmpty()) {
            return ItemStack.EMPTY;
        }
        return resolveTradeLoot(pool.get(random.nextInt(pool.size())));
    }

    private static ItemStack resolveTradeLoot(String id) {
        if (id == null || id.isBlank()) {
            return ItemStack.EMPTY;
        }
        Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(ExampleMod.MODID, id));
        if (item == null || item == net.minecraft.world.item.Items.AIR) {
            return ItemStack.EMPTY;
        }
        return new ItemStack(item);
    }

    private static ItemStack rollLevel1Device(RandomSource random) {
        int r = random.nextInt(100);
        if (r < 38) return new ItemStack(NvgContent.HEADLAMP.get());
        if (r < 70) return new ItemStack(ArtefactDetectorContent.OTKLIK.get());
        return new ItemStack(ModificationKitContent.SMALL_KIT.get());
    }

    private static ItemStack rollDevice(RandomSource random) {
        int r = random.nextInt(100);
        if (r < 18) return new ItemStack(ArtefactDetectorContent.OTKLIK.get());
        if (r < 48) return new ItemStack(ArtefactDetectorContent.RADAR.get());
        if (r < 62) return new ItemStack(NvgContent.HEADLAMP.get());
        if (r < 82) return new ItemStack(ModificationKitContent.SMALL_KIT.get());
        return new ItemStack(ModificationKitContent.KIT.get());
    }

    private static ItemStack rollDungeonMed(RandomSource random, boolean deep) {
        int r = random.nextInt(100);
        if (deep) {
            if (r < 50) return new ItemStack(MedicalContent.SCI_MEDKIT.get());
            if (r < 75) return new ItemStack(MedicalContent.MED_COCKTAIL.get());
            if (r < 88) return new ItemStack(MedicalContent.ARMY_MEDKIT.get());
            return new ItemStack(MedicalContent.MORPHINE.get());
        }
        if (r < 45) return new ItemStack(MedicalContent.ARMY_MEDKIT.get());
        if (r < 80) return new ItemStack(MedicalContent.SCI_MEDKIT.get());
        return new ItemStack(MedicalContent.MED_COCKTAIL.get());
    }

    private static ItemStack rollChem(RandomSource random) {
        int r = random.nextInt(100);
        if (r < 35) return new ItemStack(MedicalContent.BIO_SORBENT_TABLETS.get());
        if (r < 70) return new ItemStack(MedicalContent.PSI_BLOCKER_TABLETS.get());
        if (r < 88) return new ItemStack(MedicalContent.ENTEROSORBENT_TABLETS.get());
        return new ItemStack(MedicalContent.ADRENALINE.get());
    }

    private static ItemStack rollRareArtefact(RandomSource random) {
        ItemStack stack = ArtefactContent.randomRareLoot(random);
        if (!stack.isEmpty() && stack.getItem() instanceof ArtefactItem) {
            int grade = 2 + (random.nextDouble() < 0.45D ? 1 : 0);
            // ArtefactItem.withBrightness returns a new copy; always return its result!
            return ArtefactItem.withBrightness(stack, grade);
        }
        return stack;
    }

    private static ItemStack rollGun(RandomSource random, List<String> pool, boolean allowUnique) {
        if (allowUnique && random.nextDouble() < 0.18D) {
            List<UniqueWeapons.Blueprint> uniques = new ArrayList<>();
            uniques.addAll(UniqueWeapons.forRank(RatingProgression.Rank.VETERAN));
            uniques.addAll(UniqueWeapons.forRank(RatingProgression.Rank.MASTER));
            ItemStack unique = UniqueWeapons.rollReward(uniques, random, 1.0D);
            if (!unique.isEmpty()) {
                return unique;
            }
        }
        try {
            String id = pool.get(random.nextInt(pool.size()));
            ItemStack stack = GunItemBuilder.create().setId(new ResourceLocation(id)).build();
            if (stack.isEmpty()) return ItemStack.EMPTY;
            StashWeaponAttachments.addRandomAttachments(stack, random);
            return GeneratedGunMode.preferAutomatic(stack);
        } catch (RuntimeException e) {
            return ItemStack.EMPTY;
        }
    }

    private static ItemStack rollArmor(RandomSource random, List<String> pool) {
        String id = pool.get(random.nextInt(pool.size()));
        Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(id));
        if (item == null) return ItemStack.EMPTY;
        ItemStack stack = new ItemStack(item);
        ArmorDurability.applyStashWear(stack, random);
        return stack;
    }

    private static ItemStack rollAttachment(RandomSource random) {
        try {
            List<ResourceLocation> ids = TaczAttachmentPool.ids();
            if (ids.isEmpty()) return ItemStack.EMPTY;
            ResourceLocation id = ids.get(random.nextInt(ids.size()));
            return AttachmentItemBuilder.create().setId(id).build();
        } catch (RuntimeException e) {
            return ItemStack.EMPTY;
        }
    }

    private static ItemStack rollAmmo(RandomSource random, int min, int max) {
        try {
            String id = VETERAN_AMMO.get(random.nextInt(VETERAN_AMMO.size()));
            int count = min + random.nextInt(Math.max(1, max - min + 1));
            ItemStack ammo = AmmoItemBuilder.create().setId(new ResourceLocation(id)).setCount(count).build();
            if (ammo == null || ammo.isEmpty()) return ItemStack.EMPTY;
            ammo.setCount(clampStackCount(ammo.getCount(), ammo.getMaxStackSize()));
            return ammo;
        } catch (RuntimeException e) {
            return ItemStack.EMPTY;
        }
    }

    private static <T> void shuffle(List<T> list, RandomSource random) {
        for (int i = list.size() - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            Collections.swap(list, i, j);
        }
    }

    private static void clearHandler(ItemStackHandler handler) {
        for (int i = 0; i < handler.getSlots(); i++) {
            handler.setStackInSlot(i, ItemStack.EMPTY);
        }
    }

    private static void placeScatter(ItemStackHandler handler, ItemStack stack, RandomSource random) {
        if (stack == null || stack.isEmpty()) return;
        int slots = handler.getSlots();
        if (slots <= 0) return;
        for (int attempt = 0; attempt < 16; attempt++) {
            int idx = random.nextInt(slots);
            if (handler.getStackInSlot(idx).isEmpty()) {
                handler.setStackInSlot(idx, stack);
                return;
            }
        }
        for (int i = 0; i < slots; i++) {
            if (handler.getStackInSlot(i).isEmpty()) {
                handler.setStackInSlot(i, stack);
                return;
            }
        }
    }
}
