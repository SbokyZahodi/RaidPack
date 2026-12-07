package com.example.examplemod.pda;

import com.example.examplemod.pda.RatingProgression.Rank;

/** Quest level and equipment ceiling belong to the destination, not the player or a random roll. */
public enum QuestLocation {
    AGROPROM("agroprom", 1, Rank.EXPERIENCED),
    /** Second-level location: experienced crews, heavy mutants and better reward ceilings. */
    SVALKA("svalka", 2, Rank.VETERAN),
    KISHKA("kishka", 2, Rank.VETERAN),
    CORDON("cordon", 1, Rank.EXPERIENCED),
    DARK_VALLEY("dark_valley", 2, Rank.VETERAN);

    private final String id;
    private final int level;
    private final Rank maxGearRank;

    QuestLocation(String id, int level, Rank maxGearRank) {
        this.id = id;
        this.level = level;
        this.maxGearRank = maxGearRank;
    }

    public String id() {
        return id;
    }

    public int level() {
        return level;
    }

    public boolean allows(Rank gearRank) {
        return gearRank != null && gearRank.ordinal() <= maxGearRank.ordinal();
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
