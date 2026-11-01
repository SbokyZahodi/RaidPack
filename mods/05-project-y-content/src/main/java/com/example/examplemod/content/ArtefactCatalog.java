package com.example.examplemod.content;

import java.util.List;

/** Shared prices and loot rarity, without Minecraft or Forge initialization. */
public final class ArtefactCatalog {
    public enum Tier { COMMON, UNCOMMON, RARE, EPIC }

    public record Entry(String id, Tier tier, int price) {
        /** Inverse-square price weighting: 90,000 roubles has 100 tickets. */
        public int weight() {
            double relativePrice = 90_000.0D / price;
            return Math.max(1, (int) Math.round(100.0D * relativePrice * relativePrice));
        }
    }

    private static final List<Entry> ENTRIES = List.of(
            // Electra group
            new Entry("batareyka", Tier.COMMON, 7_500),
            new Entry("bengal", Tier.COMMON, 6_000),
            new Entry("moonlight", Tier.COMMON, 9_000),
            new Entry("snejinka", Tier.COMMON, 8_400),
            new Entry("vspyshka_electra", Tier.COMMON, 9_600),
            new Entry("sc2019_11000", Tier.RARE, 48_000), // Frequency Crystal
            new Entry("sc2019_11005", Tier.RARE, 42_000), // Dummy
            new Entry("sc2019_11006", Tier.RARE, 60_000), // Disintegrator
            new Entry("sc2019_11008", Tier.EPIC, 90_000), // Helium
            // Jarka group
            new Entry("kaplya", Tier.COMMON, 6_600),
            new Entry("mamybusi", Tier.COMMON, 10_500),
            new Entry("ogneny_shar", Tier.COMMON, 9_000),
            new Entry("plamya", Tier.COMMON, 7_800),
            new Entry("solnce", Tier.COMMON, 10_200),
            new Entry("vslezy", Tier.COMMON, 7_200),
            new Entry("sc2019_11055", Tier.RARE, 39_000), // Eye
            // Carousel group
            new Entry("dusha", Tier.UNCOMMON, 19_500),
            new Entry("gnilec", Tier.UNCOMMON, 16_500),
            new Entry("jelch_kamnya", Tier.UNCOMMON, 18_000),
            new Entry("krov_kamnya", Tier.UNCOMMON, 21_000),
            new Entry("lomot_masa", Tier.UNCOMMON, 15_600),
            new Entry("prujina", Tier.UNCOMMON, 22_500),
            new Entry("sc2019_25160", Tier.UNCOMMON, 18_000), // Dad's Soup
            // Kissel group
            new Entry("plenka", Tier.UNCOMMON, 15_000),
            new Entry("puzir", Tier.UNCOMMON, 17_400),
            new Entry("sliz", Tier.UNCOMMON, 16_200),
            new Entry("sliznyak", Tier.UNCOMMON, 18_600),
            new Entry("slyda", Tier.UNCOMMON, 16_800),
            new Entry("studen", Tier.UNCOMMON, 20_400),
            new Entry("svetlyak", Tier.UNCOMMON, 21_600),
            new Entry("ulitka", Tier.UNCOMMON, 18_000),
            new Entry("sc2019_11150", Tier.RARE, 45_000), // Acid Crystal
            new Entry("sc2019_11151", Tier.UNCOMMON, 18_000), // Jelly
            // Puh group
            new Entry("koluchka", Tier.COMMON, 5_400),
            new Entry("sc2019_11201", Tier.UNCOMMON, 15_000), // Crystal Thorn
            new Entry("sc2019_11202", Tier.UNCOMMON, 19_500), // Sea Urchin
            new Entry("sc2019_11203", Tier.RARE, 45_000), // Kolobok
            // Trump group
            new Entry("kametsvet", Tier.RARE, 45_000),
            new Entry("meduza", Tier.RARE, 42_000),
            new Entry("night_star", Tier.RARE, 60_000),
            new Entry("sc2019_11252", Tier.RARE, 54_000), // Dark Jellyfish
            new Entry("sc2019_11253", Tier.RARE, 48_000), // Vein
            new Entry("sc2019_11255", Tier.RARE, 60_000), // Proto Jellyfish
            // Voronka group + crystal
            new Entry("goldfish", Tier.RARE, 54_000),
            new Entry("gravi", Tier.RARE, 48_000),
            new Entry("vivert", Tier.RARE, 39_000),
            new Entry("yantar", Tier.RARE, 51_000),
            new Entry("kristal", Tier.EPIC, 90_000),
            new Entry("sc2019_11303", Tier.EPIC, 90_000), // Golden Gravi
            new Entry("sc2019_11305", Tier.RARE, 60_000), // Cryogen
            // Bubble / mirror group; no matching field type exists yet.
            new Entry("sc2019_11350", Tier.UNCOMMON, 22_500),
            new Entry("sc2019_11351", Tier.RARE, 39_000),
            new Entry("sc2019_11352", Tier.UNCOMMON, 21_000),
            new Entry("sc2019_11353", Tier.RARE, 51_000),
            new Entry("sc2019_11354", Tier.EPIC, 90_000),
            // Legacy event artefacts: rare curiosities in gravity fields.
            new Entry("sc2019_11400", Tier.RARE, 45_000),
            new Entry("sc2019_11401", Tier.RARE, 45_000),
            new Entry("sc2019_11402", Tier.RARE, 54_000),
            new Entry("sc2019_11403", Tier.RARE, 60_000));

    private ArtefactCatalog() {
    }

    public static List<Entry> entries() {
        return ENTRIES;
    }

    public static Entry entry(String id) {
        return ENTRIES.stream().filter(entry -> entry.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown artefact: " + id));
    }
}
