package com.example.examplemod.armor;

import com.example.examplemod.pda.RatingProgression.Rank;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Shared suit roles, breathing equipment and economy; independent of item registration. */
public record ArmorProfile(String suitId, SuitClass suitClass, Breathing breathing,
                           Rank rank, int price, boolean soldByTrader) {
    public enum SuitClass {
        COMBAT, COMBINED, SCIENTIFIC, CLOTHING;

        public String titleKey() {
            return "armor.examplemod.class." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** Equipment represented by the model; its protection is included in ArmorStats. */
    public enum Breathing {
        NONE, FILTER, CLOSED_CIRCUIT;

        public String titleKey() {
            return "armor.examplemod.breathing." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    // Single source for class, breathing, rank and price; the trader derives its armor offers from here.
    private static final List<ArmorProfile> PROFILES = List.of(
            new ArmorProfile("kyrtka", SuitClass.CLOTHING, Breathing.NONE, Rank.NOVICE, 12_000),
            new ArmorProfile("gorka", SuitClass.CLOTHING, Breathing.NONE, Rank.NOVICE, 16_000),
            new ArmorProfile("zarya", SuitClass.COMBINED, Breathing.NONE, Rank.EXPERIENCED, 55_000),
            new ArmorProfile("bronj", SuitClass.COMBAT, Breathing.NONE, Rank.EXPERIENCED, 50_000),
            new ArmorProfile("alba_l", SuitClass.COMBINED, Breathing.NONE, Rank.VETERAN, 85_000),
            new ArmorProfile("berill", SuitClass.COMBAT, Breathing.NONE, Rank.EXPERIENCED, 120_000),
            new ArmorProfile("alba_m", SuitClass.COMBINED, Breathing.FILTER, Rank.MASTER, 140_000),
            new ArmorProfile("alba_h", SuitClass.COMBAT, Breathing.FILTER, Rank.MASTER, 225_000),
            new ArmorProfile("altyn", SuitClass.COMBAT, Breathing.NONE, Rank.VETERAN, 235_000),
            new ArmorProfile("bulat", SuitClass.COMBAT, Breathing.FILTER, Rank.VETERAN, 320_000),
            new ArmorProfile("legion", SuitClass.COMBAT, Breathing.FILTER, Rank.MASTER, 360_000),
            new ArmorProfile("ao1", SuitClass.COMBINED, Breathing.NONE, Rank.EXPERIENCED, 60_000),
            new ArmorProfile("ao2", SuitClass.COMBINED, Breathing.FILTER, Rank.EXPERIENCED, 80_000),
            new ArmorProfile("ao3", SuitClass.COMBINED, Breathing.FILTER, Rank.VETERAN, 125_000),
            new ArmorProfile("ao4", SuitClass.COMBINED, Breathing.FILTER, Rank.VETERAN, 190_000),
            new ArmorProfile("ao5", SuitClass.COMBINED, Breathing.FILTER, Rank.MASTER, 245_000),
            new ArmorProfile("atlas", SuitClass.SCIENTIFIC, Breathing.FILTER, Rank.VETERAN, 100_000),
            new ArmorProfile("albatros_scout", SuitClass.COMBINED, Breathing.CLOSED_CIRCUIT, Rank.VETERAN, 215_000),
            new ArmorProfile("rigel", SuitClass.COMBINED, Breathing.FILTER, Rank.MASTER, 275_000),
            new ArmorProfile("zivcas", SuitClass.COMBINED, Breathing.CLOSED_CIRCUIT, Rank.MASTER, 340_000),
            new ArmorProfile("bover", SuitClass.COMBINED, Breathing.NONE, Rank.EXPERIENCED, 50_000),
            new ArmorProfile("ozk", SuitClass.SCIENTIFIC, Breathing.FILTER, Rank.EXPERIENCED, 80_000),
            new ArmorProfile("bover_balon", SuitClass.SCIENTIFIC, Breathing.CLOSED_CIRCUIT, Rank.VETERAN, 130_000),
            new ArmorProfile("tonga", SuitClass.SCIENTIFIC, Breathing.CLOSED_CIRCUIT, Rank.VETERAN, 200_000),
            new ArmorProfile("seva", SuitClass.SCIENTIFIC, Breathing.CLOSED_CIRCUIT, Rank.EXPERIENCED, 220_000)
    );
    private static final Map<String, ArmorProfile> BY_SUIT;

    static {
        Map<String, ArmorProfile> profiles = new LinkedHashMap<>();
        for (ArmorProfile profile : PROFILES) {
            if (profiles.put(profile.suitId(), profile) != null) {
                throw new IllegalStateException("Duplicate armor profile: " + profile.suitId());
            }
        }
        BY_SUIT = Map.copyOf(profiles);
    }

    public ArmorProfile {
        if (suitId == null || suitId.isBlank() || price <= 0) {
            throw new IllegalArgumentException("Armor profile needs an id and a positive price");
        }
        Objects.requireNonNull(suitClass, "suitClass");
        Objects.requireNonNull(breathing, "breathing");
        Objects.requireNonNull(rank, "rank");
    }

    public ArmorProfile(String suitId, SuitClass suitClass, Breathing breathing, Rank rank, int price) {
        this(suitId, suitClass, breathing, rank, price, true);
    }

    public static ArmorProfile get(String suitId) {
        return suitId == null ? null : BY_SUIT.get(suitId);
    }

    public static List<ArmorProfile> all() {
        return PROFILES;
    }
}
