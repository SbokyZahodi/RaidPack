package com.raidpack.infection;

/**
 * Hazard ladder of contamination sources. A source of tier N is fully
 * neutralized by a suit whose protection level in the matching channel is N
 * or higher; every 30% of channel protection equals one level (30% → 1,
 * 60% → 2, 90% → 3, 100% → 4).
 *
 * <p>Tier 4 is the blowout emission: no current suit reaches 100% protection
 * (the suit ceiling is 95%), so the storm's dose always lands and a sealed suit
 * only scales it down. Authored anomaly zones stay on tiers 1-3.</p>
 * <p>Below the neutralizing threshold for tiers 1-3, incoming pressure scales
 * by {@code sqrt((threshold - protection) / threshold)}: armor near the tier
 * boundary cuts buildup noticeably (e.g. 25% in T1 drops 100/s to ~41/s) while
 * keeping unsealed fields dangerous enough to require detox medicine. Tier 4
 * keeps linear {@code 1 - protection} scaling.</p>
 */
public enum InfectionTier {
    TIER_1(1, 0.30F),
    TIER_2(2, 0.60F),
    TIER_3(3, 0.90F),
    TIER_4(4, 1.00F);

    /** Tier assigned to every field that does not declare a stricter one. */
    public static final InfectionTier DEFAULT = TIER_1;

    private final int requiredLevel;
    private final float neutralizeThreshold;

    InfectionTier(int requiredLevel, float neutralizeThreshold) {
        this.requiredLevel = requiredLevel;
        this.neutralizeThreshold = neutralizeThreshold;
    }

    /** Suit protection level that fully neutralizes this tier. */
    public int requiredLevel() {
        return requiredLevel;
    }

    /** Suit channel protection fraction that reaches {@link #requiredLevel()}. */
    public float neutralizeThreshold() {
        return neutralizeThreshold;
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
