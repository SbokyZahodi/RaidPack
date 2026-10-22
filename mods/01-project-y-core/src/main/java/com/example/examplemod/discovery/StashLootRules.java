package com.example.examplemod.discovery;

import com.example.examplemod.pda.QuestLocation;
import com.example.examplemod.pda.RatingProgression.Rank;

/** Location-based stash balance, independent of registries and world access. */
public final class StashLootRules {
    public static final int MAX_STASHES = 4;
    public static final double GUN_CHANCE = 0.25D;
    public static final double ARMOR_CHANCE = 0.20D;

    private StashLootRules() { }

    public static Rank locationRank(QuestLocation location) {
        Rank result = Rank.NOVICE;
        for (Rank rank : Rank.values()) {
            if (location.allows(rank)) result = rank;
        }
        return result;
    }

    /** 80% local gear, 18% one rank above, 2% two ranks above. */
    public static Rank gearRank(Rank localRank, double roll) {
        if (!Double.isFinite(roll) || roll < 0 || roll >= 1) {
            throw new IllegalArgumentException("Loot roll must be in [0, 1)");
        }
        int bonus = roll < 0.02D ? 2 : roll < 0.20D ? 1 : 0;
        return Rank.values()[Math.min(Rank.LEGEND.ordinal(), localRank.ordinal() + bonus)];
    }
}
