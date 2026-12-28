package com.raidpack.hideout;

import net.minecraft.nbt.CompoundTag;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure progression rules for shelter stations (levels 1..3) and craftable
 * specialized storage containers. Keeps every recipe independent of Forge
 * registries so offline tests can verify budgets and item references.
 */
public final class HideoutProgression {
    public static final int MAX_LEVEL = 3;
    public static final int MAX_BARTER_LEVEL = 3;
    public static final String TIER2_ROUTE_STATION = "tier2_route";
    public static final String TIER2_UNLOCKED_KEY = "Tier2RouteUnlocked";
    public static final int TIER2_REQUIRED_RADIO_LEVEL = 2;
    public static final String TIER2_PASS_ITEM_ID = "raidpack:tier2_pass";
    public static final String GRANIT_DUNGEON_PASS_ITEM_ID = "raidpack:granit_dungeon_pass";
    public static final String RARE_ARTEFACT_PACK_ITEM_ID = "raidpack:rare_artefact_pack";

    public record PassExchangeRecipe(String id, int roubles, List<Requirement> items) {
        public PassExchangeRecipe {
            items = items == null ? List.of() : List.copyOf(items);
        }
    }

    /** Barter order placed through the hideout laptop terminal (gated by laptop level 1..3). */
    public record BarterRecipe(
            String id,
            String outputItemId,
            int outputCount,
            int requiredLaptopLevel,
            int roubles,
            List<Requirement> items) {
        public BarterRecipe {
            if (outputItemId == null || outputItemId.isBlank()) throw new IllegalArgumentException("Blank barter output");
            if (outputCount <= 0) throw new IllegalArgumentException("Barter output count must be positive");
            items = items == null ? List.of() : List.copyOf(items);
        }
    }

    public record Requirement(String itemId, int count) {
        public Requirement {
            if (itemId == null || itemId.isBlank()) throw new IllegalArgumentException("Blank requirement item");
            if (count <= 0) throw new IllegalArgumentException("Requirement count must be positive");
        }
    }

    public record Stage(String station, int level, int roubles, List<Requirement> items) {
        public Stage {
            items = items == null ? List.of() : List.copyOf(items);
        }
    }

    public record StorageRecipe(
            String id,
            String blockId,
            int capacity,
            int requiredWorkshopLevel,
            int roubles,
            List<Requirement> items) {
        public StorageRecipe {
            items = items == null ? List.of() : List.copyOf(items);
        }
    }

    /** Medicine crafting recipe available at the hideout medbay (level II+). */
    public record MedicalRecipe(
            String id,
            String outputItemId,
            int outputCount,
            int requiredMedbayLevel,
            int roubles,
            List<Requirement> items) {
        public MedicalRecipe {
            if (outputItemId == null || outputItemId.isBlank()) throw new IllegalArgumentException("Blank medical output");
            if (outputCount <= 0) throw new IllegalArgumentException("Medical output count must be positive");
            items = items == null ? List.of() : List.copyOf(items);
        }
    }

    /** Client-facing summary of why a loot item is currently needed in the shelter. */
    public record NeededEntry(String itemId, String station, int targetLevel, int contributed, int required) { }

    public static final List<Stage> WORKSHOP_STAGES = List.of(
            new Stage("workshop", 1, HideoutRules.WORKSHOP_PRICE, List.of()),
            new Stage("workshop", 2, 65_000, List.of(
                    new Requirement("raidpack:precision_screwdriver_set", 2),
                    new Requirement("raidpack:electrical_tape", 3),
                    new Requirement("raidpack:copper_wire", 4),
                    new Requirement("raidpack:technical_blueprints", 2),
                    new Requirement("raidpack:armor_parts", 1))),
            new Stage("workshop", 3, 120_000, List.of(
                    new Requirement("raidpack:optical_lens_set", 2),
                    new Requirement("raidpack:hard_drive", 2),
                    new Requirement("raidpack:encrypted_flash_drive", 1),
                    new Requirement("raidpack:dead_laptop", 1),
                    new Requirement("raidpack:prototype_night_optics", 1))));

    public static final List<Stage> RADIO_STAGES = List.of(
            new Stage("radio", 1, HideoutRules.RADIO_PRICE, List.of()),
            new Stage("radio", 2, 35_000, List.of(
                    new Requirement("raidpack:army_radio_tube", 2),
                    new Requirement("raidpack:copper_wire", 3),
                    new Requirement("raidpack:battery_pack", 3),
                    new Requirement("raidpack:electrical_tape", 2))),
            new Stage("radio", 3, 75_000, List.of(
                    new Requirement("raidpack:field_radio", 2),
                    new Requirement("raidpack:flight_recorder_module", 1),
                    new Requirement("raidpack:encrypted_flash_drive", 1))));

    public static final List<Stage> LAPTOP_STAGES = List.of(
            new Stage("laptop", 1, HideoutRules.LAPTOP_PRICE, List.of()),
            new Stage("laptop", 2, 55_000, List.of(
                    new Requirement("raidpack:dead_laptop", 1),
                    new Requirement("raidpack:hard_drive", 2),
                    new Requirement("raidpack:encrypted_flash_drive", 1),
                    new Requirement("raidpack:army_radio_tube", 2))),
            new Stage("laptop", 3, 110_000, List.of(
                    new Requirement("raidpack:convoy_cipher", 1),
                    new Requirement("raidpack:substation_resonator", 1),
                    new Requirement("raidpack:flight_recorder_module", 1),
                    new Requirement("raidpack:secret_file", 1))));

    public static final List<Stage> MEDBAY_STAGES = List.of(
            new Stage("medbay", 1, HideoutRules.MEDBAY_PRICE, List.of()),
            new Stage("medbay", 2, 50_000, List.of(
                    new Requirement("raidpack:empty_syringe", 3),
                    new Requirement("raidpack:sewing_kit", 2),
                    new Requirement("raidpack:water_purification_tablets", 3),
                    new Requirement("raidpack:gas_mask_filter", 2))),
            new Stage("medbay", 3, 95_000, List.of(
                    new Requirement("raidpack:pocket_dosimeter", 2),
                    new Requirement("raidpack:sealed_research_container", 1),
                    new Requirement("raidpack:substation_resonator", 1),
                    new Requirement("raidpack:gas_mask_filter", 2))));

    /** Abroad barter orders available via the hideout laptop terminal (levels I..III). */
    public static final List<BarterRecipe> LAPTOP_BARTERS = List.of(
            // Level I — field gear & modification kit for rare finds
            new BarterRecipe("small_kit", "raidpack:small_modification_kit", 1, 1, 0, List.of(
                    new Requirement("raidpack:flight_recorder_module", 1),
                    new Requirement("raidpack:armor_parts", 2),
                    new Requirement("raidpack:encrypted_flash_drive", 1))),
            new BarterRecipe("makeshift_nvg", "raidpack:makeshift_nvg", 1, 1, 0, List.of(
                    new Requirement("raidpack:optical_lens_set", 2),
                    new Requirement("raidpack:field_binoculars", 1),
                    new Requirement("raidpack:army_radio_tube", 2))),
            // Level II — closed channel: high-end detector, North Trail Map (T2) & Granit dungeon pass
            new BarterRecipe("detector_radar", "raidpack:detector_radar", 1, 2, 0, List.of(
                    new Requirement("raidpack:sealed_research_container", 1),
                    new Requirement("raidpack:prototype_night_optics", 1),
                    new Requirement("raidpack:pocket_dosimeter", 1))),
            new BarterRecipe("tier2_pass", TIER2_PASS_ITEM_ID, 1, 2, 0, List.of(
                    new Requirement("raidpack:sealed_research_container", 1),
                    new Requirement("raidpack:flight_recorder_module", 1),
                    new Requirement("raidpack:encrypted_flash_drive", 2))),
            new BarterRecipe("granit_dungeon_pass", GRANIT_DUNGEON_PASS_ITEM_ID, 1, 2, 0, List.of(
                    new Requirement("raidpack:sealed_research_container", 2),
                    new Requirement("raidpack:flight_recorder_module", 2),
                    new Requirement("raidpack:object_y_folder", 1),
                    new Requirement("raidpack:secret_file", 1))),
            // Level III — special channel: sealed pack of 3 rare T2 artefacts (medium-high brightness)
            new BarterRecipe("rare_artefact_pack", RARE_ARTEFACT_PACK_ITEM_ID, 1, 3, 0, List.of(
                    new Requirement("raidpack:convoy_cipher", 3),
                    new Requirement("raidpack:substation_resonator", 2),
                    new Requirement("raidpack:sealed_research_container", 2))));

    public static final List<MedicalRecipe> MEDBAY_CRAFTS = List.of(
            new MedicalRecipe("adrenaline", "raidpack:adrenaline", 1, 2, 0, List.of(
                    new Requirement("raidpack:empty_syringe", 1),
                    new Requirement("raidpack:caffeine_tablets", 2),
                    new Requirement("raidpack:energy_drink", 1),
                    new Requirement("raidpack:water_purification_tablets", 1))),
            new MedicalRecipe("morphine", "raidpack:morphine", 1, 2, 0, List.of(
                    new Requirement("raidpack:empty_syringe", 1),
                    new Requirement("raidpack:med_cocktail", 1),
                    new Requirement("raidpack:psi_blocker_tablets", 1),
                    new Requirement("raidpack:water_purification_tablets", 1))));

    public static final List<StorageRecipe> STORAGES = List.of(
            new StorageRecipe("junk_box", "raidpack:hideout_junk_box", 132, 2, 15_000, List.of(
                    new Requirement("raidpack:copper_wire", 2),
                    new Requirement("raidpack:electrical_tape", 2),
                    new Requirement("raidpack:precision_screwdriver_set", 1))),
            new StorageRecipe("ammo_box", "raidpack:hideout_ammo_box", 120, 2, 15_000, List.of(
                    new Requirement("raidpack:empty_magazine_box", 2),
                    new Requirement("raidpack:brass_door_handle", 1),
                    new Requirement("raidpack:electrical_tape", 1))),
            new StorageRecipe("med_cabinet", "raidpack:hideout_med_cabinet", 108, 2, 15_000, List.of(
                    new Requirement("raidpack:empty_syringe", 2),
                    new Requirement("raidpack:water_purification_tablets", 2),
                    new Requirement("raidpack:sewing_kit", 1))),
            new StorageRecipe("vault_safe", "raidpack:hideout_vault_safe", 144, 3, 35_000, List.of(
                    new Requirement("raidpack:armor_parts", 2),
                    new Requirement("raidpack:tagged_keys", 1),
                    new Requirement("raidpack:technical_blueprints", 1),
                    new Requirement("raidpack:encrypted_flash_drive", 1))));

    /** Permanent hideout route-scouting stage unlocking Tier 2 (Middle Belt / Svalka). */
    public static final Stage TIER2_ROUTE_STAGE = new Stage(
            TIER2_ROUTE_STATION, 1, 35_000, List.of(
                    new Requirement("raidpack:secret_file", 1),
                    new Requirement("raidpack:object_y_folder", 1),
                    new Requirement("raidpack:facility_pass", 2),
                    new Requirement("raidpack:encrypted_flash_drive", 1)));

    /** Stable hideout barter routes converting rare Agroprom finds into a one-shot North Trail Map (T2). */
    public static final List<PassExchangeRecipe> PASS_EXCHANGES = List.of(
            new PassExchangeRecipe("research", 0, List.of(
                    new Requirement("raidpack:sealed_research_container", 1),
                    new Requirement("raidpack:flight_recorder_module", 1))),
            new PassExchangeRecipe("archive", 0, List.of(
                    new Requirement("raidpack:object_y_folder", 1),
                    new Requirement("raidpack:secret_file", 1),
                    new Requirement("raidpack:encrypted_flash_drive", 1))),
            new PassExchangeRecipe("tech", 0, List.of(
                    new Requirement("raidpack:prototype_night_optics", 1),
                    new Requirement("raidpack:dead_laptop", 1))));

    private HideoutProgression() { }

    public static Stage stage(String station, int level) {
        List<Stage> list = switch (station) {
            case "workshop" -> WORKSHOP_STAGES;
            case "radio" -> RADIO_STAGES;
            case "laptop" -> LAPTOP_STAGES;
            case "medbay" -> MEDBAY_STAGES;
            default -> List.of();
        };
        for (Stage stage : list) {
            if (stage.level() == level) return stage;
        }
        return null;
    }

    public static Stage nextStage(String station, int currentLevel) {
        if (currentLevel < 0 || currentLevel >= MAX_LEVEL) return null;
        return stage(station, currentLevel + 1);
    }

    public static MedicalRecipe medicalCraft(String id) {
        if (id == null) return null;
        for (MedicalRecipe recipe : MEDBAY_CRAFTS) {
            if (recipe.id().equals(id)) return recipe;
        }
        return null;
    }

    public static StorageRecipe storage(String id) {
        if (id == null) return null;
        for (StorageRecipe recipe : STORAGES) {
            if (recipe.id().equals(id)) return recipe;
        }
        return null;
    }

    public static PassExchangeRecipe passExchange(String id) {
        if (id == null) return null;
        for (PassExchangeRecipe recipe : PASS_EXCHANGES) {
            if (recipe.id().equals(id)) return recipe;
        }
        return null;
    }

    public static BarterRecipe barter(String id) {
        if (id == null) return null;
        for (BarterRecipe recipe : LAPTOP_BARTERS) {
            if (recipe.id().equals(id)) return recipe;
        }
        return null;
    }

    public static List<BarterRecipe> bartersForLevel(int laptopLevel) {
        return LAPTOP_BARTERS.stream()
                .filter(recipe -> recipe.requiredLaptopLevel() == laptopLevel)
                .toList();
    }

    public static boolean isBarterIngredient(String itemId) {
        if (itemId == null || itemId.isBlank()) return false;
        for (BarterRecipe recipe : LAPTOP_BARTERS) {
            for (Requirement req : recipe.items()) {
                if (req.itemId().equals(itemId)) return true;
            }
        }
        return false;
    }

    public static boolean isPassExchangeIngredient(String itemId) {
        if (itemId == null || itemId.isBlank()) return false;
        for (PassExchangeRecipe recipe : PASS_EXCHANGES) {
            for (Requirement req : recipe.items()) {
                if (req.itemId().equals(itemId)) return true;
            }
        }
        return false;
    }

    public static boolean isTier2Unlocked(CompoundTag state) {
        return state != null && state.getBoolean(TIER2_UNLOCKED_KEY);
    }

    public static void setTier2Unlocked(CompoundTag state, boolean unlocked) {
        if (state == null) return;
        state.putBoolean(TIER2_UNLOCKED_KEY, unlocked);
    }

    public static String levelKey(String station) {
        return switch (station) {
            case "workshop" -> "WorkshopLevel";
            case "radio" -> "RadioLevel";
            case "laptop" -> "LaptopLevel";
            case "medbay" -> "MedbayLevel";
            default -> station + "Level";
        };
    }

    /** Backwards-compatible level read: older boolean ownership maps cleanly to level 1. */
    public static int level(CompoundTag state, String station) {
        if (state == null) return 0;
        int stored = state.getInt(levelKey(station));
        if (stored > 0) return Math.min(MAX_LEVEL, stored);
        return state.getBoolean(station) ? 1 : 0;
    }

    public static void setLevel(CompoundTag state, String station, int level) {
        int clamped = Math.max(0, Math.min(MAX_LEVEL, level));
        state.putInt(levelKey(station), clamped);
        state.putBoolean(station, clamped > 0);
    }

    public static int contributed(CompoundTag state, String station, int targetLevel, String itemId) {
        if (state == null || !state.contains("UpgradeProgress")) return 0;
        CompoundTag progress = state.getCompound("UpgradeProgress");
        String stageKey = station + "_" + targetLevel;
        if (!progress.contains(stageKey)) return 0;
        return Math.max(0, progress.getCompound(stageKey).getInt(itemId));
    }

    public static void setContributed(CompoundTag state, String station, int targetLevel, String itemId, int amount) {
        CompoundTag progress = state.getCompound("UpgradeProgress");
        if (!state.contains("UpgradeProgress")) state.put("UpgradeProgress", progress);
        String stageKey = station + "_" + targetLevel;
        CompoundTag stageTag = progress.getCompound(stageKey);
        if (!progress.contains(stageKey)) progress.put(stageKey, stageTag);
        stageTag.putInt(itemId, Math.max(0, amount));
    }

    public static void clearStageProgress(CompoundTag state, String station, int targetLevel) {
        if (state == null || !state.contains("UpgradeProgress")) return;
        state.getCompound("UpgradeProgress").remove(station + "_" + targetLevel);
    }

    public static boolean itemsComplete(CompoundTag state, Stage stage) {
        if (stage == null) return false;
        for (Requirement req : stage.items()) {
            if (contributed(state, stage.station(), stage.level(), req.itemId()) < req.count()) {
                return false;
            }
        }
        return true;
    }

    /** Computes all still-missing resource requirements for next upgrade steps of installed stations. */
    public static List<NeededEntry> neededForNextUpgrades(CompoundTag state) {
        List<NeededEntry> result = new ArrayList<>();
        for (String station : HideoutRules.UPGRADES) {
            int current = level(state, station);
            if (current <= 0 || current >= MAX_LEVEL) continue;
            Stage next = nextStage(station, current);
            if (next == null) continue;
            for (Requirement req : next.items()) {
                int have = Math.min(req.count(), contributed(state, station, next.level(), req.itemId()));
                if (have < req.count()) {
                    result.add(new NeededEntry(req.itemId(), station, next.level(), have, req.count()));
                }
            }
        }
        if (level(state, "radio") >= 1 && !isTier2Unlocked(state)) {
            for (Requirement req : TIER2_ROUTE_STAGE.items()) {
                int have = Math.min(req.count(), contributed(state, TIER2_ROUTE_STATION, 1, req.itemId()));
                if (have < req.count()) {
                    result.add(new NeededEntry(req.itemId(), TIER2_ROUTE_STATION, 1, have, req.count()));
                }
            }
        }
        return List.copyOf(result);
    }

    /** Groups needed entries by item ID for fast O(1) hover-card lookups on the client. */
    public static Map<String, List<NeededEntry>> indexByItem(List<NeededEntry> entries) {
        Map<String, List<NeededEntry>> map = new LinkedHashMap<>();
        for (NeededEntry entry : entries) {
            map.computeIfAbsent(entry.itemId(), k -> new ArrayList<>()).add(entry);
        }
        Map<String, List<NeededEntry>> immutable = new LinkedHashMap<>();
        map.forEach((k, v) -> immutable.put(k, List.copyOf(v)));
        return Map.copyOf(immutable);
    }

    public static String roman(int level) {
        return switch (level) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            default -> Integer.toString(level);
        };
    }
}
