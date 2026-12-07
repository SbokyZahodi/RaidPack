package com.example.examplemod.content;

import com.example.examplemod.content.artefact.ArtefactProperties.Profile;

import java.util.List;

import static com.example.examplemod.content.artefact.ArtefactProperties.Stat.*;

/** Shared prices and loot rarity, without Minecraft or Forge initialization. */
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

    // Profiles read as percentages at brightness 2. Signs follow the stat's own
    // direction: ANOMALY -12 is less anomaly damage, SPRINT -8 is slower running.
    private static final List<Entry> ENTRIES = List.of(
            // Electra group
            new Entry("batareyka", "electra", Tier.UNCOMMON, 15_000, Profile.of(1, SPRINT, 12)),
            new Entry("bengal", "electra", Tier.COMMON, 6_000, Profile.of(1, ANOMALY_DAMAGE, -8, MUTANT_DAMAGE, 6)),
            new Entry("moonlight", "electra", Tier.RARE, 39_000, Profile.of(2, MOVEMENT_HUNGER, -15, SPRINT, 6)),
            new Entry("snejinka", "electra", Tier.UNCOMMON, 15_000, Profile.of(1, ANOMALY_DAMAGE, -12, SPRINT, -8)),
            new Entry("vspyshka_electra", "electra", Tier.COMMON, 9_600, Profile.of(1, SPRINT, 8, MOVEMENT_HUNGER, 10)),
            new Entry("sc2019_11000", "electra", Tier.COMMON, 9_600, Profile.of(1, SPRINT, 8)), // Frequency Crystal
            new Entry("sc2019_11005", "electra", Tier.RARE, 42_000, Profile.of(2, MOVEMENT_HUNGER, -18)), // Dummy
            new Entry("sc2019_11006", "electra", Tier.RARE, 60_000, Profile.of(3, SPRINT, 16, BULLET_DAMAGE, 8)), // Disintegrator
            new Entry("sc2019_11008", "electra", Tier.EPIC, 90_000,
                    Profile.of(3, SPRINT, 20, FALL_DAMAGE, -25, MOVEMENT_HUNGER, 22)), // Helium
            // Jarka group
            new Entry("kaplya", "jarka", Tier.COMMON, 6_600, Profile.of(1, ANOMALY_DAMAGE, -10)),
            new Entry("mamybusi", "jarka", Tier.RARE, 39_000,
                    Profile.of(2, HEALING, 25, REGEN, 10, ANOMALY_DAMAGE, 10)),
            new Entry("ogneny_shar", "jarka", Tier.COMMON, 9_000, Profile.of(1, ANOMALY_DAMAGE, -12, SPRINT, -6)),
            new Entry("plamya", "jarka", Tier.UNCOMMON, 15_000, Profile.of(2, ANOMALY_DAMAGE, -12, MOVEMENT_HUNGER, 10)),
            new Entry("solnce", "jarka", Tier.EPIC, 90_000,
                    Profile.of(3, REGEN, 20, MAX_HEALTH, 10, INFECTION, 15)),
            new Entry("vslezy", "jarka", Tier.COMMON, 7_200, Profile.of(1, HEALING, 15, ANOMALY_DAMAGE, 8)),
            new Entry("sc2019_11055", "jarka", Tier.RARE, 39_000, Profile.of(2, ANOMALY_DAMAGE, -18, BULLET_DAMAGE, 8)), // Eye
            // Carousel group
            new Entry("dusha", "carousel", Tier.RARE, 39_000, Profile.of(2, REGEN, 20, MUTANT_DAMAGE, 8)),
            new Entry("gnilec", "carousel", Tier.COMMON, 9_600, Profile.of(1, MOVEMENT_HUNGER, -12, BULLET_DAMAGE, 5)),
            new Entry("jelch_kamnya", "carousel", Tier.COMMON, 9_600, Profile.of(1, MOVEMENT_HUNGER, -15, HEALING, -12)),
            new Entry("krov_kamnya", "carousel", Tier.COMMON, 9_600,
                    Profile.of(1, MAX_HEALTH, 10, REGEN, 8, MOVEMENT_HUNGER, 12)),
            new Entry("lomot_masa", "carousel", Tier.UNCOMMON, 15_600, Profile.of(2, FOOD, 25, INFECTION, 10)),
            new Entry("prujina", "carousel", Tier.RARE, 39_000, Profile.of(3, FALL_DAMAGE, -30, SPRINT, -10)),
            // Kissel group
            new Entry("plenka", "kissel", Tier.RARE, 39_000, Profile.of(2, INFECTION, -25, ANOMALY_DAMAGE, 10)),
            new Entry("puzir", "kissel", Tier.RARE, 39_000, Profile.of(3, INFECTION, -20, REGEN, 8, SPRINT, -8)),
            new Entry("sliz", "kissel", Tier.UNCOMMON, 16_200, Profile.of(2, ANOMALY_DAMAGE, -10, MUTANT_DAMAGE, 8)),
            new Entry("sliznyak", "kissel", Tier.UNCOMMON, 18_600, Profile.of(2, HEALING, 20, SPRINT, -8)),
            new Entry("slyda", "kissel", Tier.UNCOMMON, 16_800, Profile.of(2, BULLET_DAMAGE, -10, MOVEMENT_HUNGER, 10)),
            new Entry("studen", "kissel", Tier.UNCOMMON, 20_400, Profile.of(2, MUTANT_DAMAGE, -12, ANOMALY_DAMAGE, 10)),
            new Entry("svetlyak", "kissel", Tier.RARE, 39_000, Profile.of(3, HEALING, 25, BULLET_DAMAGE, 8)),
            new Entry("ulitka", "kissel", Tier.RARE, 39_000, Profile.of(2, MOVEMENT_HUNGER, -20, SPRINT, -12)),
            new Entry("sc2019_11150", "kissel", Tier.RARE, 45_000, Profile.of(2, ANOMALY_DAMAGE, -18, HEALING, -15)), // Acid Crystal
            new Entry("sc2019_11151", "kissel", Tier.COMMON, 10_500, Profile.of(2, ANOMALY_DAMAGE, -8)), // Jelly
            // Puh group
            new Entry("koluchka", "puh", Tier.COMMON, 5_400, Profile.of(1, REGEN, 10, MUTANT_DAMAGE, 5)),
            new Entry("sc2019_11201", "puh", Tier.UNCOMMON, 15_000, Profile.of(2, BULLET_DAMAGE, -10, MUTANT_DAMAGE, 6)), // Crystal Thorn
            new Entry("sc2019_11202", "puh", Tier.RARE, 39_000, Profile.of(2, MUTANT_DAMAGE, -18, MOVEMENT_HUNGER, 10)), // Sea Urchin
            new Entry("sc2019_11203", "puh", Tier.RARE, 45_000,
                    Profile.of(2, MUTANT_DAMAGE, -20, REGEN, 10, BULLET_DAMAGE, 8)), // Kolobok
            // Trampoline group
            new Entry("kametsvet", "trampoline", Tier.UNCOMMON, 16_500, Profile.of(1, BULLET_DAMAGE, -10, MOVEMENT_HUNGER, 10)),
            new Entry("meduza", "trampoline", Tier.COMMON, 10_500, Profile.of(2, HEALING, 12, ANOMALY_DAMAGE, 8)),
            new Entry("night_star", "trampoline", Tier.RARE, 60_000, Profile.of(3, SPRINT, 18, ANOMALY_DAMAGE, 12)),
            new Entry("sc2019_11252", "trampoline", Tier.RARE, 54_000, Profile.of(2, MUTANT_DAMAGE, -15, HEALING, -15)), // Dark Jellyfish
            new Entry("sc2019_11253", "trampoline", Tier.RARE, 48_000, Profile.of(2, HEALING, 25, ANOMALY_DAMAGE, 10)), // Vein
            new Entry("sc2019_11255", "trampoline", Tier.EPIC, 90_000,
                    Profile.of(3, HEALING, 50, REGEN, 15, BULLET_DAMAGE, 12)), // Proto Jellyfish
            // Voronka group + crystal
            new Entry("goldfish", "voronka", Tier.RARE, 54_000,
                    Profile.of(3, MAX_HEALTH, 20, FOOD, 15, MOVEMENT_HUNGER, 15)),
            new Entry("gravi", "voronka", Tier.COMMON, 10_500, Profile.of(2, FALL_DAMAGE, -15, SPRINT, -6)),
            new Entry("vivert", "voronka", Tier.COMMON, 10_500, Profile.of(2, SPRINT, 10, MUTANT_DAMAGE, 8)),
            new Entry("yantar", "voronka", Tier.EPIC, 90_000, Profile.of(2, INFECTION, -30, SPRINT, -12)),
            new Entry("kristal", "voronka", Tier.EPIC, 90_000, Profile.of(3, BULLET_DAMAGE, -25, SPRINT, -12)),
            new Entry("sc2019_11303", "voronka", Tier.RARE, 60_000, Profile.of(3, BULLET_DAMAGE, -15, MOVEMENT_HUNGER, 12)), // Golden Gravi
            new Entry("sc2019_11305", "voronka", Tier.EPIC, 90_000, Profile.of(3, ANOMALY_DAMAGE, -25, HEALING, -20)), // Cryogen
            // Puzir / bubble group
            new Entry("sc2019_11350", "puzir", Tier.EPIC, 90_000, Profile.of(3, MOVEMENT_HUNGER, -20, ANOMALY_DAMAGE, 12)),
            new Entry("sc2019_11351", "puzir", Tier.EPIC, 90_000, Profile.of(3, BULLET_DAMAGE, -20, ANOMALY_DAMAGE, 10)),
            new Entry("sc2019_11352", "puzir", Tier.EPIC, 90_000, Profile.of(3, MUTANT_DAMAGE, -20, BULLET_DAMAGE, 8)),
            new Entry("sc2019_11353", "puzir", Tier.EPIC, 90_000, Profile.of(3, HEALING, 30, REGEN, 10, SPRINT, -10)),
            new Entry("sc2019_11354", "puzir", Tier.EPIC, 90_000, Profile.of(3, ANOMALY_DAMAGE, -25, HEALING, -20)),
            // Legacy event artefacts.
            // Keep the retired Christmas ornaments registered for saved inventories.
            new Entry("sc2019_11400", "event", Tier.RARE, 45_000, Profile.of(2, MOVEMENT_HUNGER, -15, MUTANT_DAMAGE, 8)),
            new Entry("sc2019_11401", "event", Tier.RARE, 45_000, Profile.of(2, HEALING, 20, MOVEMENT_HUNGER, 10)));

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
