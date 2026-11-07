package com.example.examplemod.discovery;

import com.example.examplemod.pda.QuestLocation;
import com.example.examplemod.pda.RatingProgression.Rank;

/** Location-based stash balance, independent of registries and world access. */
public final class StashLootRules {
    public static final int MAX_STASHES = 4;
    public static final double GUN_CHANCE = 0.25D;
    public static final double ARMOR_CHANCE = 0.20D;
    /** One can, independent of ordinary food rolls, in quest/discovery caches. */
    public static final double SYNTHETIC_CHANCE = 0.02D;
    /** Replaces an already successful gun reward, never adds an extra weapon roll. */
    public static final double UNIQUE_GUN_CHANCE = 0.10D;
    /** Independent roll for every attachment slot a stash or jackpot weapon supports. */
    public static final double ATTACHMENT_SLOT_CHANCE = 0.10D;

    private StashLootRules() { }

    public static Rank locationRank(QuestLocation location) {
        Rank result = Rank.NOVICE;
        for (Rank rank : Rank.values()) {
            if (location.allows(rank)) result = rank;
        }
        return result;
    }

    /** Level-one caches have a hard location ceiling; higher levels retain bonus ranks. */
    public static Rank gearRank(QuestLocation location, double roll) {
        Rank local = locationRank(location);
        Rank rolled = gearRank(local, roll);
        return location.level() == 1 ? local : rolled;
    }

    /** 80% local gear, 18% one rank above, 2% two ranks above, before location limits. */
    public static Rank gearRank(Rank localRank, double roll) {
        if (!Double.isFinite(roll) || roll < 0 || roll >= 1) {
            throw new IllegalArgumentException("Loot roll must be in [0, 1)");
        }
        int bonus = roll < 0.02D ? 2 : roll < 0.20D ? 1 : 0;
        return Rank.values()[Math.min(Rank.LEGEND.ordinal(), localRank.ordinal() + bonus)];
    }

    /**
     * @param roll uniformly distributed value from {@code [0, 1)}, normally
     *             {@code RandomSource.nextDouble()}
     * @return {@code true} for the 10% slot of the roll
     */
    public static boolean attachmentSlotHits(double roll) {
        return roll >= 0.0D && roll < ATTACHMENT_SLOT_CHANCE;
    }

    public static boolean uniqueGunHits(double roll) {
        return roll >= 0.0D && roll < UNIQUE_GUN_CHANCE;
    }
}
