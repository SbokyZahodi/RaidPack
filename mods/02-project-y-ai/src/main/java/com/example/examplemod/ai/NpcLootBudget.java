package com.example.examplemod.ai;

import com.example.examplemod.simulation.api.Faction;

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

    /**
     * Faction-adjusted budget. Zombified raiders keep their rank's weapons and
     * armor but carry almost nothing worth selling: a quarter of the valuables
     * budget, no rare trophy and sparse supplies. Other factions use the rank table.
     */
    public static NpcLootBudget forFaction(SquadRank rank, Faction faction) {
        NpcLootBudget base = forRank(rank);
        if (faction != Faction.ZOMBIFIED) return base;
        return new NpcLootBudget(base.chanceScale() * 0.30D, base.countScale() * 0.50D,
                roundToStep(base.tradeMin() * 0.25D), roundToStep(base.tradeMax() * 0.25D), 0.0D);
    }

    /** Fence prices are multiples of 50 roubles, so a reduced budget must stay on that grid. */
    private static int roundToStep(double value) {
        return Math.max(50, (int) Math.round(value / 50.0D) * 50);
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
