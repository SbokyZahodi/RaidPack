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
            // Electra group (icons 11000-11004)
            new Entry("batareyka", Tier.COMMON, 7_500),
            new Entry("bengal", Tier.COMMON, 6_000),
            new Entry("moonlight", Tier.COMMON, 9_000),
            new Entry("snejinka", Tier.COMMON, 8_400),
            new Entry("vspyshka_electra", Tier.COMMON, 9_600),
            // Jarka group (icons 11050-11055)
            new Entry("kaplya", Tier.COMMON, 6_600),
            new Entry("mamybusi", Tier.COMMON, 10_500),
            new Entry("ogneny_shar", Tier.COMMON, 9_000),
            new Entry("plamya", Tier.COMMON, 7_800),
            new Entry("solnce", Tier.COMMON, 10_200),
            new Entry("vslezy", Tier.COMMON, 7_200),
            // Carousel group (icons 11100-11105)
            new Entry("dusha", Tier.UNCOMMON, 19_500),
            new Entry("gnilec", Tier.UNCOMMON, 16_500),
            new Entry("jelch_kamnya", Tier.UNCOMMON, 18_000),
            new Entry("krov_kamnya", Tier.UNCOMMON, 21_000),
            new Entry("lomot_masa", Tier.UNCOMMON, 15_600),
            new Entry("prujina", Tier.UNCOMMON, 22_500),
            // Kissel group (icons 11150-11157)
            new Entry("plenka", Tier.UNCOMMON, 15_000),
            new Entry("puzir", Tier.UNCOMMON, 17_400),
            new Entry("sliz", Tier.UNCOMMON, 16_200),
            new Entry("sliznyak", Tier.UNCOMMON, 18_600),
            new Entry("slyda", Tier.UNCOMMON, 16_800),
            new Entry("studen", Tier.UNCOMMON, 20_400),
            new Entry("svetlyak", Tier.UNCOMMON, 21_600),
            new Entry("ulitka", Tier.UNCOMMON, 18_000),
            // Puh group (icon 11200)
            new Entry("koluchka", Tier.COMMON, 5_400),
            // Trump group (icons 11250-11252)
            new Entry("kametsvet", Tier.RARE, 45_000),
            new Entry("meduza", Tier.RARE, 42_000),
            new Entry("night_star", Tier.RARE, 60_000),
            // Voronka group (icons 11300-11303) + crystal (11304)
            new Entry("goldfish", Tier.RARE, 54_000),
            new Entry("gravi", Tier.RARE, 48_000),
            new Entry("vivert", Tier.RARE, 39_000),
            new Entry("yantar", Tier.RARE, 51_000),
            new Entry("kristal", Tier.EPIC, 90_000));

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
