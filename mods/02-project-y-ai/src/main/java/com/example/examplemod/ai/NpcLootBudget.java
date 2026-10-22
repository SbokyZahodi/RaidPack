package com.example.examplemod.ai;

/**
 * Rank-scaled loot budget of a squad NPC. Kept free of Minecraft types so the
 * balance table can be checked without starting the game.
 *
 * <p>How much an NPC carries grows with its rank: {@code chanceScale}
 * multiplies every independent loot chance, {@code countScale} widens ammo
 * stacks and {@code extraRolls} adds whole guaranteed entries on top of the
 * base roll. {@link SquadRank#SKILLED} is the historical baseline, so a Novice
 * carries less and Veteran/Master carry noticeably more.</p>
 */
public record NpcLootBudget(double chanceScale, int extraRolls, double countScale) {

    /** Novice carries least, Master most; unknown ranks fall back to the baseline. */
    public static NpcLootBudget forRank(SquadRank rank) {
        return switch (rank == null ? SquadRank.SKILLED : rank) {
            case NOVICE -> new NpcLootBudget(0.60D, 0, 0.75D);
            case SKILLED -> new NpcLootBudget(1.00D, 0, 1.00D);
            case VETERAN -> new NpcLootBudget(1.35D, 1, 1.25D);
            case MASTER -> new NpcLootBudget(1.70D, 2, 1.50D);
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
