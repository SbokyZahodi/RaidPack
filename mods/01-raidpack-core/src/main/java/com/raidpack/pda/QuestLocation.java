package com.raidpack.pda;

import com.raidpack.pda.RatingProgression.Rank;

/** Quest level and equipment rank band belong to the destination, not the player or a random roll. */
public enum QuestLocation {
    AGROPROM("agroprom", 1, Rank.NOVICE, Rank.EXPERIENCED),
    /** Second-level location: experienced crews, heavy mutants and veteran gear rewards. */
    SVALKA("svalka", 2, Rank.VETERAN, Rank.VETERAN),
    KISHKA("kishka", 2, Rank.VETERAN, Rank.VETERAN),
    CORDON("cordon", 1, Rank.NOVICE, Rank.EXPERIENCED),
    DARK_VALLEY("dark_valley", 2, Rank.VETERAN, Rank.VETERAN);

    private final String id;
    private final int level;
    private final Rank minGearRank;
    private final Rank maxGearRank;

    QuestLocation(String id, int level, Rank minGearRank, Rank maxGearRank) {
        this.id = id;
        this.level = level;
        this.minGearRank = minGearRank;
        this.maxGearRank = maxGearRank;
    }

    public String id() {
        return id;
    }

    public int level() {
        return level;
    }

    public Rank minGearRank() {
        return minGearRank;
    }

    public Rank maxGearRank() {
        return maxGearRank;
    }

    public boolean allows(Rank gearRank) {
        return gearRank != null
                && gearRank.ordinal() >= minGearRank.ordinal()
                && gearRank.ordinal() <= maxGearRank.ordinal();
    }

    /** Upper-bound check for non-gear rewards such as consumables, ammo and clothing. */
    public boolean allowsMax(Rank rank) {
        return rank != null && rank.ordinal() <= maxGearRank.ordinal();
    }

    /** Older quests have no location; all existing objectives are in Agroprom. */
    public static QuestLocation fromId(String id) {
        for (QuestLocation location : values()) {
            if (location.id.equals(id)) {
                return location;
            }
        }
        return AGROPROM;
    }
}
