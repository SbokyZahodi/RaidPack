package com.raidpack.armor;

import com.raidpack.pda.RatingProgression.Rank;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Single source of final stock stats, availability and stat-derived prices for all suits. */
public record ArmorProfile(String suitId, SuitClass suitClass, Breathing breathing,
                           Rank rank, ArmorStats stats, boolean soldByTrader,
                           WeightClass weightClass, HeadProtection headProtection) {
    public enum SuitClass {
        COMBAT, COMBINED, SCIENTIFIC, CLOTHING;

        public String titleKey() {
            return "armor.raidpack.class." + name().toLowerCase(java.util.Locale.ROOT);
        }

        public float physicalCap() {
            return ArmorBalanceRules.physicalProtectionCap(this);
        }
    }

    /** Equipment represented by the model; its protection is included in ArmorStats. */
    public enum Breathing {
        NONE, FILTER, CLOSED_CIRCUIT;

        public String titleKey() {
            return "armor.raidpack.breathing." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** Carry feel of a suit: light gear aids mobility, heavy assault gear slows movement. */
    public enum WeightClass {
        LIGHT(0.04F),
        MEDIUM(0.00F),
        HEAVY(-0.05F),
        SUPER_HEAVY(-0.09F);

        private final float speedDelta;

        WeightClass(float speedDelta) {
            this.speedDelta = speedDelta;
        }

        public float speedDelta() {
            return speedDelta;
        }

        public String titleKey() {
            return "armor.raidpack.weight." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** Fraction of suit bullet protection applied to direct headshots. */
    public enum HeadProtection {
        OPEN(0.00F),
        LIGHT(0.65F),
        ARMORED(1.00F);

        private final float bulletFactor;

        HeadProtection(float bulletFactor) {
            this.bulletFactor = bulletFactor;
        }

        public float bulletFactor() {
            return bulletFactor;
        }

        public String titleKey() {
            return "armor.raidpack.head." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    private static final List<ArmorProfile> BASE_PROFILES = List.of(
            base("kyrtka", SuitClass.CLOTHING, Breathing.NONE, Rank.NOVICE, WeightClass.LIGHT, HeadProtection.OPEN),
            base("gorka", SuitClass.CLOTHING, Breathing.NONE, Rank.NOVICE, WeightClass.LIGHT, HeadProtection.OPEN),
            base("zarya", SuitClass.COMBINED, Breathing.NONE, Rank.EXPERIENCED, WeightClass.MEDIUM, HeadProtection.OPEN),
            base("bronj", SuitClass.COMBAT, Breathing.NONE, Rank.EXPERIENCED, WeightClass.MEDIUM, HeadProtection.OPEN),
            base("alba_l", SuitClass.COMBINED, Breathing.CLOSED_CIRCUIT, Rank.VETERAN, WeightClass.LIGHT, HeadProtection.LIGHT),
            base("berill", SuitClass.COMBAT, Breathing.NONE, Rank.EXPERIENCED, WeightClass.MEDIUM, HeadProtection.ARMORED),
            base("alba_m", SuitClass.COMBINED, Breathing.FILTER, Rank.MASTER, WeightClass.MEDIUM, HeadProtection.ARMORED),
            base("alba_h", SuitClass.COMBAT, Breathing.FILTER, Rank.MASTER, WeightClass.HEAVY, HeadProtection.ARMORED),
            base("altyn", SuitClass.COMBAT, Breathing.NONE, Rank.VETERAN, WeightClass.HEAVY, HeadProtection.ARMORED),
            base("bulat", SuitClass.COMBAT, Breathing.FILTER, Rank.VETERAN, WeightClass.HEAVY, HeadProtection.ARMORED),
            base("legion", SuitClass.COMBAT, Breathing.FILTER, Rank.MASTER, WeightClass.HEAVY, HeadProtection.ARMORED),
            base("ao1", SuitClass.COMBINED, Breathing.NONE, Rank.EXPERIENCED, WeightClass.LIGHT, HeadProtection.OPEN),
            base("ao2", SuitClass.COMBINED, Breathing.FILTER, Rank.EXPERIENCED, WeightClass.MEDIUM, HeadProtection.LIGHT),
            base("ao3", SuitClass.COMBINED, Breathing.FILTER, Rank.VETERAN, WeightClass.MEDIUM, HeadProtection.ARMORED),
            base("ao4", SuitClass.COMBINED, Breathing.FILTER, Rank.VETERAN, WeightClass.MEDIUM, HeadProtection.ARMORED),
            base("ao5", SuitClass.COMBINED, Breathing.FILTER, Rank.MASTER, WeightClass.MEDIUM, HeadProtection.ARMORED),
            base("atlas", SuitClass.SCIENTIFIC, Breathing.CLOSED_CIRCUIT, Rank.VETERAN, WeightClass.MEDIUM, HeadProtection.LIGHT),
            base("albatros_scout", SuitClass.COMBINED, Breathing.FILTER, Rank.VETERAN, WeightClass.LIGHT, HeadProtection.ARMORED),
            base("rigel", SuitClass.COMBINED, Breathing.CLOSED_CIRCUIT, Rank.MASTER, WeightClass.MEDIUM, HeadProtection.ARMORED),
            base("zivcas", SuitClass.COMBINED, Breathing.CLOSED_CIRCUIT, Rank.MASTER, WeightClass.MEDIUM, HeadProtection.ARMORED),
            base("bover", SuitClass.COMBINED, Breathing.NONE, Rank.EXPERIENCED, WeightClass.LIGHT, HeadProtection.OPEN),
            base("ozk", SuitClass.SCIENTIFIC, Breathing.FILTER, Rank.EXPERIENCED, WeightClass.LIGHT, HeadProtection.LIGHT),
            base("bover_balon", SuitClass.SCIENTIFIC, Breathing.CLOSED_CIRCUIT, Rank.VETERAN, WeightClass.MEDIUM, HeadProtection.LIGHT),
            base("tonga", SuitClass.SCIENTIFIC, Breathing.CLOSED_CIRCUIT, Rank.VETERAN, WeightClass.MEDIUM, HeadProtection.LIGHT),
            base("seva", SuitClass.SCIENTIFIC, Breathing.CLOSED_CIRCUIT, Rank.EXPERIENCED, WeightClass.MEDIUM, HeadProtection.LIGHT)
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
            Breathing breathing = spec.breathing() != null ? spec.breathing()
                    : addition.breathing() == null ? base.breathing() : addition.breathing();
            Rank rank = spec.rank() != null ? spec.rank() : addition.rank();
            ArmorStats stats = Stalcraft2019ArmorSpecs.deriveStats(base.stats(),
                    spec, breathing);
            WeightClass weight = spec.weight() != null ? spec.weight()
                    : defaultWeight(suitClass, spec.spec(), rank);
            HeadProtection head = spec.head() != null ? spec.head()
                    : defaultHead(suitClass, spec.spec(), breathing, base.headProtection());
            ArmorProfile profile = new ArmorProfile(addition.id(), suitClass, breathing,
                    rank, stats, addition.sold(), weight, head);
            if (profiles.put(profile.suitId(), profile) != null) {
                throw new IllegalStateException("Duplicate armor profile: " + profile.suitId());
            }
        }
        PROFILES = List.copyOf(profiles.values());
        BY_SUIT = Map.copyOf(profiles);
    }

    public ArmorProfile(String suitId, SuitClass suitClass, Breathing breathing,
                        Rank rank, ArmorStats stats, boolean soldByTrader) {
        this(suitId, suitClass, breathing, rank, stats, soldByTrader,
                suitClass == SuitClass.CLOTHING ? WeightClass.LIGHT : WeightClass.MEDIUM,
                suitClass == SuitClass.CLOTHING ? HeadProtection.OPEN
                        : suitClass == SuitClass.SCIENTIFIC ? HeadProtection.LIGHT : HeadProtection.ARMORED);
    }

    public ArmorProfile {
        if (suitId == null || suitId.isBlank()) {
            throw new IllegalArgumentException("Armor profile needs a nonblank id");
        }
        Objects.requireNonNull(suitClass, "suitClass");
        Objects.requireNonNull(breathing, "breathing");
        Objects.requireNonNull(rank, "rank");
        Objects.requireNonNull(weightClass, "weightClass");
        Objects.requireNonNull(headProtection, "headProtection");
        stats = ArmorBalanceRules.constrain(stats, rank, suitClass, breathing);
    }

    private static ArmorProfile base(String id, SuitClass role, Breathing breathing, Rank rank,
                                     WeightClass weight, HeadProtection head) {
        return new ArmorProfile(id, role, breathing, rank,
                Objects.requireNonNull(ArmorBalanceData.stats(id), "Unknown reference: " + id),
                true, weight, head);
    }

    private static WeightClass defaultWeight(SuitClass suitClass, Stalcraft2019ArmorSpecs.Spec spec, Rank rank) {
        if (suitClass == SuitClass.CLOTHING || spec == Stalcraft2019ArmorSpecs.Spec.CIVIL
                || spec == Stalcraft2019ArmorSpecs.Spec.SCOUT || spec == Stalcraft2019ArmorSpecs.Spec.LIGHT) {
            return WeightClass.LIGHT;
        }
        if (spec == Stalcraft2019ArmorSpecs.Spec.EXO) {
            return WeightClass.SUPER_HEAVY;
        }
        if (spec == Stalcraft2019ArmorSpecs.Spec.SIEGE) {
            return rank == Rank.MASTER && suitClass == SuitClass.COMBAT
                    ? WeightClass.SUPER_HEAVY : WeightClass.HEAVY;
        }
        if (suitClass == SuitClass.COMBAT && (rank == Rank.VETERAN || rank == Rank.MASTER)) {
            return WeightClass.HEAVY;
        }
        return WeightClass.MEDIUM;
    }

    private static HeadProtection defaultHead(SuitClass suitClass, Stalcraft2019ArmorSpecs.Spec spec,
                                              Breathing breathing, HeadProtection baseHead) {
        if (suitClass == SuitClass.CLOTHING || spec == Stalcraft2019ArmorSpecs.Spec.CIVIL) {
            return HeadProtection.OPEN;
        }
        if (suitClass == SuitClass.SCIENTIFIC) {
            return HeadProtection.LIGHT;
        }
        if (spec == Stalcraft2019ArmorSpecs.Spec.EXO || spec == Stalcraft2019ArmorSpecs.Spec.SIEGE) {
            return HeadProtection.ARMORED;
        }
        if (spec == Stalcraft2019ArmorSpecs.Spec.SCOUT || spec == Stalcraft2019ArmorSpecs.Spec.HAZMAT) {
            return breathing == Breathing.NONE ? HeadProtection.OPEN : HeadProtection.LIGHT;
        }
        return baseHead;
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
