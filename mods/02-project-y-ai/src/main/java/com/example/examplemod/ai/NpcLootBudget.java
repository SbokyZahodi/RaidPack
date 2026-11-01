package com.example.examplemod.ai;

/**
 * Rank-scaled loot budget of a squad NPC. Kept free of Minecraft types so the
 * balance table can be checked without starting the game.
 *
 * <p>Supply chances and ammo stacks retain their historical rank scaling.
 * Trade loot has a separate total fence-value budget and a rare-item bonus
 * chance; it no longer scales by adding independent junk rolls.</p>
 */
public record NpcLootBudget(double chanceScale, double countScale,
                            int tradeMin, int tradeMax, double rareBonusChance) {

    /** Novice carries least, Master most; unknown ranks fall back to the baseline. */
    public static NpcLootBudget forRank(SquadRank rank) {
        return switch (rank == null ? SquadRank.SKILLED : rank) {
            case NOVICE -> new NpcLootBudget(0.60D, 0.75D, 2_000, 5_000, 0.005D);
            case SKILLED -> new NpcLootBudget(1.00D, 1.00D, 4_000, 8_000, 0.010D);
            case VETERAN -> new NpcLootBudget(1.35D, 1.25D, 6_000, 11_000, 0.020D);
            case MASTER -> new NpcLootBudget(1.70D, 1.50D, 8_000, 14_000, 0.030D);
        };
    }

    /** Independent-roll chance scaled by rank, clamped to a real probability. */
    public double chance(double base) {
        return Math.min(1.0D, base * chanceScale);
    }

    /** Stack size scaled by rank, never below a single item. */
    public int count(double base) {
        return Math.max(1, (int) Math.round(base * countScale));
    }
}
