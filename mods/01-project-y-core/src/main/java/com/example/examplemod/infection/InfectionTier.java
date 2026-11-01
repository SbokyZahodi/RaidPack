package com.example.examplemod.infection;

/**
 * Hazard ladder of contamination sources. A source of tier N is fully
 * neutralized by a suit whose protection level in the matching channel is N
 * or higher; every 30% of channel protection equals one level (30% → 1,
 * 60% → 2, 90% → 3, 100% → 4).
 *
 * <p>Tier 4 is the blowout emission: no current suit reaches 100% protection
 * (the suit ceiling is 95%), so the storm's dose always lands and a sealed suit
 * only scales it down. Authored anomaly zones stay on tiers 1-3.</p>
 */
public enum InfectionTier {
    TIER_1(1),
    TIER_2(2),
    TIER_3(3),
    TIER_4(4);

    /** Tier assigned to every field that does not declare a stricter one. */
    public static final InfectionTier DEFAULT = TIER_1;

    private final int requiredLevel;

    InfectionTier(int requiredLevel) {
        this.requiredLevel = requiredLevel;
    }

    /** Suit protection level that fully neutralizes this tier. */
    public int requiredLevel() {
        return requiredLevel;
    }

    /** The stricter of two tiers, used when merging overlapping sources. */
    public static InfectionTier max(InfectionTier a, InfectionTier b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return a.requiredLevel >= b.requiredLevel ? a : b;
    }
}
