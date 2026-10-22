package com.example.examplemod.infection;

/**
 * Contamination pressure of one source: units per tick plus the protection
 * tier a suit must reach to neutralize the dose entirely. Merging overlapping
 * contributions keeps the strongest pressure; on equal rates the stricter
 * tier wins.
 */
public record InfectionDose(int perTick, InfectionTier tier) {
    public InfectionDose {
        perTick = Math.max(0, perTick);
        tier = tier == null ? InfectionTier.DEFAULT : tier;
    }

    /** A default-tier dose. */
    public static InfectionDose of(int perTick) {
        return new InfectionDose(perTick, InfectionTier.DEFAULT);
    }

    /** Stronger pressure wins; equal rates take the stricter tier. */
    public InfectionDose merge(InfectionDose other) {
        if (other == null) {
            return this;
        }
        if (other.perTick != perTick) {
            return other.perTick > perTick ? other : this;
        }
        return other.tier.requiredLevel() > tier.requiredLevel() ? other : this;
    }
}
