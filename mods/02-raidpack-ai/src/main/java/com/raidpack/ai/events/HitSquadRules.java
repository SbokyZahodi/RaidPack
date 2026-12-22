package com.raidpack.ai.events;

import com.raidpack.ai.SquadRank;

import java.util.Collections;
import java.util.List;

/** Location-agnostic tier-2 event tuning: a full veteran hit squad hunts the player. */
public final class HitSquadRules {
    /** Chance per eligible minute on tier-2 locations (8% / min). */
    public static final int SPAWN_CHANCE_BPS = 800;
    public static final int MIN_LOCATION_TIER = 2;
    public static final int SQUAD_SIZE = 4;
    public static final SquadRank SQUAD_RANK = SquadRank.VETERAN;

    public static final double MIN_SPAWN_DISTANCE = 72.0D;
    public static final double MAX_SPAWN_DISTANCE = 104.0D;
    public static final double FALLBACK_MIN_DISTANCE = 64.0D;
    public static final double FALLBACK_MAX_DISTANCE = MIN_SPAWN_DISTANCE;
    public static final double HOLD_RADIUS_MIN = 3.0D;
    public static final double HOLD_RADIUS_MAX = 5.0D;
    public static final double MIN_POST_SEPARATION = 2.0D;
    public static final int MAX_SPAWN_ATTEMPTS = 48;
    public static final int MAX_POST_ATTEMPTS = 24;

    private HitSquadRules() {}

    public static boolean eligible(int locationTier) {
        return locationTier >= MIN_LOCATION_TIER;
    }

    public static boolean roll(int roll) {
        if (roll < 0 || roll >= 10_000) throw new IllegalArgumentException("Roll outside range");
        return roll < SPAWN_CHANCE_BPS;
    }

    public static List<SquadRank> squadRanks() {
        return Collections.nCopies(SQUAD_SIZE, SQUAD_RANK);
    }
}
