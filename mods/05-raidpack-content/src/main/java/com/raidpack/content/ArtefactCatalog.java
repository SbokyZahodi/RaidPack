package com.raidpack.content;

import com.raidpack.content.artefact.ArtefactProperties.Profile;

import java.util.List;

import static com.raidpack.content.artefact.ArtefactProperties.Stat.*;
import static com.raidpack.content.artefact.ArtefactProperties.UniqueEffect.*;

/** Shared prices, loot rarity and gameplay stat profiles, without Minecraft or Forge initialization. */
public final class ArtefactCatalog {
    public enum Tier { COMMON, UNCOMMON, RARE, EPIC }

    /** Physical nature of the artefact; drives the category row on the item card. */
    public enum Category { ELECTRO, THERMAL, GRAVITY, BIOCHEM }

    public record Entry(String id, String group, Tier tier, int price, Profile profile) {
        /** Inverse-square price weighting: 90,000 roubles has 100 tickets. */
        public int weight() {
            double relativePrice = 90_000.0D / price;
            return Math.max(1, (int) Math.round(100.0D * relativePrice * relativePrice));
        }
    }

    // Profiles read as whole percentages at brightness 2, except INFECTION_CLEARANCE
    // which is in contamination units per second at brightness 2. Every stat is positive-good.
    // Positive COMBAT_STABILITY is reserved exclusively for artefacts with positive BULLET_PROTECTION.
    private static final List<Entry> ENTRIES = List.of(
            // Electra group (Electrophysical: sprint, mobility, healing speed, anomaly protection)
            new Entry("batareyka", "electra", Tier.UNCOMMON, 15_000,
                    Profile.of(1, SPRINT, 12, MOVE_SPEED, 4, METABOLISM, -8)),
            new Entry("bengal", "electra", Tier.COMMON, 6_000,
                    Profile.of(1, ANOMALY_PROTECTION, 10, MOVE_SPEED, 5, METABOLISM, -6)),
            new Entry("moonlight", "electra", Tier.RARE, 39_000,
                    Profile.of(2, MOVE_SPEED, 10, SPRINT, 8, HEALING_SPEED, 12)),
            new Entry("snejinka", "electra", Tier.UNCOMMON, 15_000,
                    Profile.of(1, HEALING_SPEED, 18, ANOMALY_PROTECTION, 10, SPRINT, -6)),
            new Entry("vspyshka_electra", "electra", Tier.COMMON, 9_600,
                    Profile.of(1, SPRINT, 10, HEALING_SPEED, 10, INFECTION_CLEARANCE, -3)),
            new Entry("sc2019_11000", "electra", Tier.COMMON, 9_600,
                    Profile.of(1, ANOMALY_PROTECTION, 12, BULLET_PROTECTION, 5, COMBAT_STABILITY, 10, METABOLISM, -8)), // Frequency Crystal
            new Entry("sc2019_11005", "electra", Tier.RARE, 42_000,
                    Profile.of(2, ANOMALY_PROTECTION, 20, DETOXIFICATION, 16, HEALING_SPEED, -10)), // Dummy
            new Entry("sc2019_11006", "electra", Tier.RARE, 60_000,
                    Profile.of(3, MOVE_SPEED, 14, SPRINT, 14, HEALING_SPEED, 15, METABOLISM, -18)), // Disintegrator
            new Entry("sc2019_11008", "electra", Tier.EPIC, 90_000,
                    Profile.of(3, GELIY_LIGHTNESS, SPRINT, 18, MOVE_SPEED, 12, METABOLISM, -16)), // Helium
            // Jarka group (Thermal: max health, metabolism, anomaly protection, regeneration)
            new Entry("kaplya", "jarka", Tier.COMMON, 6_600,
                    Profile.of(1, METABOLISM, 15, ANOMALY_PROTECTION, 8, REGEN, 4)),
            new Entry("mamybusi", "jarka", Tier.RARE, 39_000,
                    Profile.of(2, MAX_HEALTH, 18, REGEN, 10, METABOLISM, -14)),
            new Entry("ogneny_shar", "jarka", Tier.COMMON, 9_000,
                    Profile.of(1, MAX_HEALTH, 10, ANOMALY_PROTECTION, 12, SPRINT, -6)),
            new Entry("plamya", "jarka", Tier.UNCOMMON, 15_000,
                    Profile.of(2, ANOMALY_PROTECTION, 16, MAX_HEALTH, 12, METABOLISM, -12)),
            new Entry("solnce", "jarka", Tier.EPIC, 90_000,
                    Profile.of(3, SOLNCE_SURGE, REGEN, 20, MAX_HEALTH, 16, METABOLISM, -20)),
            new Entry("vslezy", "jarka", Tier.COMMON, 7_200,
                    Profile.of(1, METABOLISM, 20, HEALING_SPEED, 12, ANOMALY_PROTECTION, -8)),
            new Entry("sc2019_11055", "jarka", Tier.RARE, 39_000,
                    Profile.of(2, ANOMALY_PROTECTION, 22, METABOLISM, 18, BULLET_PROTECTION, -8)), // Eye
            // Carousel group (Gravity: vitality, protection, mobility)
            new Entry("dusha", "carousel", Tier.RARE, 39_000,
                    Profile.of(2, REGEN, 18, MAX_HEALTH, 14, RUPTURE_PROTECTION, -8, METABOLISM, -12)),
            new Entry("gnilec", "carousel", Tier.COMMON, 9_600,
                    Profile.of(1, MOVE_SPEED, 7, INFECTION_CLEARANCE, 4, BULLET_PROTECTION, -5)),
            new Entry("jelch_kamnya", "carousel", Tier.COMMON, 9_600,
                    Profile.of(1, DETOXIFICATION, 14, RUPTURE_PROTECTION, 8, HEALING_SPEED, -8)),
            new Entry("krov_kamnya", "carousel", Tier.COMMON, 9_600,
                    Profile.of(1, MAX_HEALTH, 10, REGEN, 8, METABOLISM, -10)),
            new Entry("lomot_masa", "carousel", Tier.UNCOMMON, 15_600,
                    Profile.of(2, HEALING_SPEED, 26, REGEN, 8, METABOLISM, -14)),
            new Entry("prujina", "carousel", Tier.RARE, 39_000,
                    Profile.of(3, RUPTURE_PROTECTION, 22, MOVE_SPEED, 10, SPRINT, 10, METABOLISM, -14)),
            // Kissel group (Biochem: regeneration, healing speed, rupture, infection clearance, detoxification)
            new Entry("plenka", "kissel", Tier.RARE, 39_000,
                    Profile.of(2, INFECTION_CLEARANCE, 10, DETOXIFICATION, 18, ANOMALY_PROTECTION, -8)),
            new Entry("puzir", "kissel", Tier.RARE, 39_000,
                    Profile.of(3, INFECTION_CLEARANCE, 12, DETOXIFICATION, 25, REGEN, 10, SPRINT, -8)),
            new Entry("sliz", "kissel", Tier.UNCOMMON, 16_200,
                    Profile.of(2, DETOXIFICATION, 20, HEALING_SPEED, 14, RUPTURE_PROTECTION, -8)),
            new Entry("sliznyak", "kissel", Tier.UNCOMMON, 18_600,
                    Profile.of(2, HEALING_SPEED, 22, DETOXIFICATION, 14, SPRINT, -6)),
            new Entry("slyda", "kissel", Tier.UNCOMMON, 16_800,
                    Profile.of(2, DETOXIFICATION, 24, INFECTION_CLEARANCE, 6, METABOLISM, 10)),
            new Entry("studen", "kissel", Tier.UNCOMMON, 20_400,
                    Profile.of(2, RUPTURE_PROTECTION, 16, HEALING_SPEED, 16, ANOMALY_PROTECTION, -8)),
            new Entry("svetlyak", "kissel", Tier.RARE, 39_000,
                    Profile.of(3, HEALING_SPEED, 36, REGEN, 12, DETOXIFICATION, 16, BULLET_PROTECTION, -8)),
            new Entry("ulitka", "kissel", Tier.RARE, 39_000,
                    Profile.of(2, INFECTION_CLEARANCE, 9, METABOLISM, 22, MOVE_SPEED, -6)),
            new Entry("sc2019_11150", "kissel", Tier.RARE, 45_000,
                    Profile.of(2, ANOMALY_PROTECTION, 20, INFECTION_CLEARANCE, 7, HEALING_SPEED, -12)), // Acid Crystal
            new Entry("sc2019_11151", "kissel", Tier.COMMON, 10_500,
                    Profile.of(2, DETOXIFICATION, 16, HEALING_SPEED, 12)), // Jelly
            // Puh group (Biochem: rupture protection, regeneration, vitality)
            new Entry("koluchka", "puh", Tier.COMMON, 5_400,
                    Profile.of(1, REGEN, 10, DETOXIFICATION, 12, RUPTURE_PROTECTION, -5)),
            new Entry("sc2019_11201", "puh", Tier.UNCOMMON, 15_000,
                    Profile.of(2, BULLET_PROTECTION, 10, COMBAT_STABILITY, 18, RUPTURE_PROTECTION, -6, SPRINT, -6)), // Crystal Thorn
            new Entry("sc2019_11202", "puh", Tier.RARE, 39_000,
                    Profile.of(2, RUPTURE_PROTECTION, 20, INFECTION_CLEARANCE, 6, METABOLISM, -10)), // Sea Urchin
            new Entry("sc2019_11203", "puh", Tier.RARE, 45_000,
                    Profile.of(2, RUPTURE_PROTECTION, 22, MAX_HEALTH, 16, REGEN, 10, MOVE_SPEED, -8)), // Kolobok
            // Trampoline group (Gravity: bullet protection, combat stability, vitality)
            new Entry("kametsvet", "trampoline", Tier.UNCOMMON, 16_500,
                    Profile.of(1, BULLET_PROTECTION, 10, COMBAT_STABILITY, 16, RUPTURE_PROTECTION, 8, METABOLISM, -8)),
            new Entry("meduza", "trampoline", Tier.COMMON, 10_500,
                    Profile.of(2, BULLET_PROTECTION, 8, COMBAT_STABILITY, 14, METABOLISM, 10)),
            new Entry("night_star", "trampoline", Tier.RARE, 60_000,
                    Profile.of(3, MAX_HEALTH, 22, SPRINT, 14, RUPTURE_PROTECTION, 12, METABOLISM, -16)),
            new Entry("sc2019_11252", "trampoline", Tier.RARE, 54_000,
                    Profile.of(2, BULLET_PROTECTION, 14, COMBAT_STABILITY, 22, RUPTURE_PROTECTION, 10, HEALING_SPEED, -14)), // Dark Jellyfish
            new Entry("sc2019_11253", "trampoline", Tier.RARE, 48_000,
                    Profile.of(2, MAX_HEALTH, 20, HEALING_SPEED, 22, ANOMALY_PROTECTION, -10)), // Vein
            new Entry("sc2019_11255", "trampoline", Tier.EPIC, 90_000,
                    Profile.of(3, PROTOMEDUZA_SYMBIOSIS, HEALING_SPEED, 40, REGEN, 14, DETOXIFICATION, 20, BULLET_PROTECTION, -10)), // Proto Jellyfish
            // Voronka group (Gravity: heavy ballistics, stability, signature epics)
            new Entry("goldfish", "voronka", Tier.RARE, 54_000,
                    Profile.of(3, MAX_HEALTH, 24, BULLET_PROTECTION, 14, COMBAT_STABILITY, 24, METABOLISM, -14)),
            new Entry("gravi", "voronka", Tier.COMMON, 10_500,
                    Profile.of(2, BULLET_PROTECTION, 9, RUPTURE_PROTECTION, 14, COMBAT_STABILITY, 12, SPRINT, -6)),
            new Entry("vivert", "voronka", Tier.COMMON, 10_500,
                    Profile.of(2, MOVE_SPEED, 9, ANOMALY_PROTECTION, 10, RUPTURE_PROTECTION, -6)),
            new Entry("yantar", "voronka", Tier.EPIC, 90_000,
                    Profile.of(2, YANTAR_CAPSULE, INFECTION_CLEARANCE, 10, DETOXIFICATION, 22, REGEN, 8, SPRINT, -10)),
            new Entry("kristal", "voronka", Tier.EPIC, 90_000,
                    Profile.of(3, KRISTAL_SHELL, BULLET_PROTECTION, 22, COMBAT_STABILITY, 32, SPRINT, -12)),
            new Entry("sc2019_11303", "voronka", Tier.RARE, 60_000,
                    Profile.of(3, BULLET_PROTECTION, 16, COMBAT_STABILITY, 26, RUPTURE_PROTECTION, 12, MOVE_SPEED, -8)), // Golden Gravi
            new Entry("sc2019_11305", "voronka", Tier.EPIC, 90_000,
                    Profile.of(3, KRIOGEN_THERMOSTASIS, ANOMALY_PROTECTION, 28, DETOXIFICATION, 24, METABOLISM, 15, SPRINT, -8)), // Cryogen
            // Puzir / bubble group (5 signature build-defining epics)
            new Entry("sc2019_11350", "puzir", Tier.EPIC, 90_000,
                    Profile.of(3, SPIRAL_MOMENTUM, SPRINT, 16, MOVE_SPEED, 10, METABOLISM, -14)), // Spiral
            new Entry("sc2019_11351", "puzir", Tier.EPIC, 90_000,
                    Profile.of(3, ZERKALO_DISCHARGE, RUPTURE_PROTECTION, 24, ANOMALY_PROTECTION, 18, METABOLISM, -12)), // Mirror
            new Entry("sc2019_11352", "puzir", Tier.EPIC, 90_000,
                    Profile.of(3, OSKOLOK_ADRENALINE, MAX_HEALTH, 18, MOVE_SPEED, 10, HEALING_SPEED, 18, METABOLISM, -14)), // Shard
            new Entry("sc2019_11353", "puzir", Tier.EPIC, 90_000,
                    Profile.of(3, PRIZMA_REFRACTION, BULLET_PROTECTION, 18, COMBAT_STABILITY, 28, ANOMALY_PROTECTION, 14, SPRINT, -10)), // Prism
            new Entry("sc2019_11354", "puzir", Tier.EPIC, 90_000,
                    Profile.of(3, ATOM_STABILIZER, ANOMALY_PROTECTION, 22, INFECTION_CLEARANCE, 8, METABOLISM, 18)), // Atom
            // Legacy event artefacts. Keep retired Christmas ornaments registered for saved inventories.
            new Entry("sc2019_11400", "event", Tier.RARE, 45_000,
                    Profile.of(2, INFECTION_CLEARANCE, 7, METABOLISM, 14, RUPTURE_PROTECTION, -8)),
            new Entry("sc2019_11401", "event", Tier.RARE, 45_000,
                    Profile.of(2, HEALING_SPEED, 20, REGEN, 8, METABOLISM, -10)));

    private static final List<Entry> LOOT_ENTRIES = ENTRIES.stream()
            .filter(entry -> availableAsLoot(entry.id()))
            .toList();

    private ArtefactCatalog() {
    }

    public static List<Entry> entries() {
        return ENTRIES;
    }

    public static boolean availableAsLoot(String id) {
        return !id.equals("sc2019_11400") && !id.equals("sc2019_11401");
    }

    public static List<Entry> lootEntries() {
        return LOOT_ENTRIES;
    }

    /** Physical category of a family; retired event ornaments have none. */
    public static Category categoryOf(String group) {
        return switch (group) {
            case "electra", "puzir" -> Category.ELECTRO;
            case "jarka" -> Category.THERMAL;
            case "carousel", "trampoline", "voronka" -> Category.GRAVITY;
            case "kissel", "puh" -> Category.BIOCHEM;
            default -> null;
        };
    }

    public static Entry entry(String id) {
        return ENTRIES.stream().filter(entry -> entry.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown artefact: " + id));
    }

    /** Loot entries of the group that drop at tier 1, in catalog order. */
    public static List<Entry> tierOneEntriesInGroup(String group) {
        return ENTRIES.stream()
                .filter(entry -> entry.group().equals(group))
                .filter(entry -> availableAsLoot(entry.id()))
                .filter(entry -> entry.profile().tier() == 1)
                .toList();
    }

    /** Groups that have at least one tier-one loot entry, in catalog order. */
    public static List<String> tierOneGroups() {
        return ENTRIES.stream()
                .filter(entry -> availableAsLoot(entry.id()))
                .filter(entry -> entry.profile().tier() == 1)
                .map(Entry::group)
                .distinct()
                .toList();
    }
}
