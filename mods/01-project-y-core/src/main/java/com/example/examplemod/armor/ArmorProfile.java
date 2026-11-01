package com.example.examplemod.armor;

import com.example.examplemod.pda.RatingProgression.Rank;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Single source of final stock stats, availability and stat-derived prices for all suits. */
public record ArmorProfile(String suitId, SuitClass suitClass, Breathing breathing,
                           Rank rank, ArmorStats stats, boolean soldByTrader) {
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

    private static final List<ArmorProfile> BASE_PROFILES = List.of(
            base("kyrtka", SuitClass.CLOTHING, Breathing.NONE, Rank.NOVICE),
            base("gorka", SuitClass.CLOTHING, Breathing.NONE, Rank.NOVICE),
            base("zarya", SuitClass.COMBINED, Breathing.NONE, Rank.EXPERIENCED),
            base("bronj", SuitClass.COMBAT, Breathing.NONE, Rank.EXPERIENCED),
            base("alba_l", SuitClass.COMBINED, Breathing.NONE, Rank.VETERAN),
            base("berill", SuitClass.COMBAT, Breathing.NONE, Rank.EXPERIENCED),
            base("alba_m", SuitClass.COMBINED, Breathing.FILTER, Rank.MASTER),
            base("alba_h", SuitClass.COMBAT, Breathing.FILTER, Rank.MASTER),
            base("altyn", SuitClass.COMBAT, Breathing.NONE, Rank.VETERAN),
            base("bulat", SuitClass.COMBAT, Breathing.FILTER, Rank.VETERAN),
            base("legion", SuitClass.COMBAT, Breathing.FILTER, Rank.MASTER),
            base("ao1", SuitClass.COMBINED, Breathing.NONE, Rank.EXPERIENCED),
            base("ao2", SuitClass.COMBINED, Breathing.FILTER, Rank.EXPERIENCED),
            base("ao3", SuitClass.COMBINED, Breathing.FILTER, Rank.VETERAN),
            base("ao4", SuitClass.COMBINED, Breathing.FILTER, Rank.VETERAN),
            base("ao5", SuitClass.COMBINED, Breathing.FILTER, Rank.MASTER),
            base("atlas", SuitClass.SCIENTIFIC, Breathing.FILTER, Rank.VETERAN),
            base("albatros_scout", SuitClass.COMBINED, Breathing.CLOSED_CIRCUIT, Rank.VETERAN),
            base("rigel", SuitClass.COMBINED, Breathing.FILTER, Rank.MASTER),
            base("zivcas", SuitClass.COMBINED, Breathing.CLOSED_CIRCUIT, Rank.MASTER),
            base("bover", SuitClass.COMBINED, Breathing.NONE, Rank.EXPERIENCED),
            base("ozk", SuitClass.SCIENTIFIC, Breathing.FILTER, Rank.EXPERIENCED),
            base("bover_balon", SuitClass.SCIENTIFIC, Breathing.CLOSED_CIRCUIT, Rank.VETERAN),
            base("tonga", SuitClass.SCIENTIFIC, Breathing.CLOSED_CIRCUIT, Rank.VETERAN),
            base("seva", SuitClass.SCIENTIFIC, Breathing.CLOSED_CIRCUIT, Rank.EXPERIENCED)
    );
    private static final List<ArmorProfile> PROFILES;
    private static final Map<String, ArmorProfile> BY_SUIT;

    static {
        Map<String, ArmorProfile> profiles = new LinkedHashMap<>();
        for (ArmorProfile profile : BASE_PROFILES) {
            if (profiles.put(profile.suitId(), profile) != null) {
                throw new IllegalStateException("Duplicate armor profile: " + profile.suitId());
            }
        }
        for (Stalcraft2019ArmorData.Addition addition : Stalcraft2019ArmorData.ADDITIONS) {
            ArmorProfile base = Objects.requireNonNull(profiles.get(addition.baseId()),
                    "Unknown balance reference: " + addition.baseId());
            Stalcraft2019ArmorSpecs.Row spec = Objects.requireNonNull(
                    Stalcraft2019ArmorSpecs.row(addition.sourceId()),
                    "Missing specialization: " + addition.sourceId());
            SuitClass suitClass = spec.suitClass() != null ? spec.suitClass()
                    : addition.suitClass() == null ? base.suitClass() : addition.suitClass();
            Breathing breathing = addition.breathing() == null ? base.breathing() : addition.breathing();
            Rank rank = spec.rank() != null ? spec.rank() : addition.rank();
            ArmorStats stats = Stalcraft2019ArmorSpecs.deriveStats(base.stats(),
                    spec.spec(), breathing, spec.tweak());
            ArmorProfile profile = new ArmorProfile(addition.id(), suitClass, breathing,
                    rank, stats, addition.sold());
            if (profiles.put(profile.suitId(), profile) != null) {
                throw new IllegalStateException("Duplicate armor profile: " + profile.suitId());
            }
        }
        PROFILES = List.copyOf(profiles.values());
        BY_SUIT = Map.copyOf(profiles);
    }

    public ArmorProfile {
        if (suitId == null || suitId.isBlank()) {
            throw new IllegalArgumentException("Armor profile needs a nonblank id");
        }
        Objects.requireNonNull(suitClass, "suitClass");
        Objects.requireNonNull(breathing, "breathing");
        Objects.requireNonNull(rank, "rank");
        stats = ArmorBalanceRules.constrain(stats, rank, suitClass, breathing);
    }

    private static ArmorProfile base(String id, SuitClass role, Breathing breathing, Rank rank) {
        return new ArmorProfile(id, role, breathing, rank,
                Objects.requireNonNull(ArmorBalanceData.stats(id), "Unknown reference: " + id), true);
    }

    /** The same price function applies to original, imported and unsold suits. */
    public int price() {
        return ArmorBalanceRules.price(stats);
    }

    public static ArmorProfile get(String suitId) {
        return suitId == null ? null : BY_SUIT.get(suitId);
    }

    public static List<ArmorProfile> all() {
        return PROFILES;
    }
}
