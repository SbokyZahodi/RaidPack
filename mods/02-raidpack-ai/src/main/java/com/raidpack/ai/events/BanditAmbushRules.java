package com.raidpack.ai.events;

import com.raidpack.ai.SquadRank;

import java.util.List;

/**
 * Pure rules for the fake-stash bandit ambush event, independent of Minecraft
 * registries and world access so offline tests can verify every boundary.
 */
public final class BanditAmbushRules {
    /** Chance (25%) for a newly bound raid PDA to turn out to be a bandit bait, max once per raid. */
    public static final int TRAP_PDA_CHANCE_BPS = 2500;
    /** Target and minimum number of bandits forming the ambush group. */
    public static final int SQUAD_SIZE = 4;
    public static final int MIN_SQUAD_SIZE = 3;
    /** Preferred horizontal distance band (blocks) from the player to the ambush center. */
    public static final int MIN_SPAWN_DISTANCE = 96;
    public static final int MAX_SPAWN_DISTANCE = 160;
    /** Closer fallback band when short render distance leaves the preferred band unloaded. */
    public static final int FALLBACK_MIN_DISTANCE = 64;
    /** Horizontal distance at which the ambush squad materializes once the player approaches. */
    public static final double MATERIALIZE_DISTANCE = 88.0D;
    /** Horizontal distance at which the bandits spring the trap and taunt the player on radio. */
    public static final double TRIGGER_DISTANCE = 28.0D;
    /** Maximum distance for early combat engagement (player shoots first / spotted early) to spring the ambush. */
    public static final double AGGRO_TRIGGER_DISTANCE = 48.0D;
    /** Perimeter ring around the ambush center where bandits wait for the victim. */
    public static final double HOLD_RADIUS_MIN = 5.0D;
    public static final double HOLD_RADIUS_MAX = 12.0D;
    /** Minimum separation between individual bandit posts. */
    public static final double MIN_POST_SEPARATION = 3.0D;

    private BanditAmbushRules() {
    }

    /** Evaluates the 25% bait roll against a uniform [0, 10000) ticket. */
    public static boolean rollTrap(int roll) {
        if (roll < 0 || roll >= 10_000) {
            throw new IllegalArgumentException("Roll outside range: " + roll);
        }
        return roll < TRAP_PDA_CHANCE_BPS;
    }

    /** Four-bandit ambush composition scaled to the raid location level. */
    public static List<SquadRank> squadRanks(int locationLevel) {
        return locationLevel >= 2
                ? List.of(SquadRank.VETERAN, SquadRank.SKILLED, SquadRank.SKILLED, SquadRank.SKILLED)
                : List.of(SquadRank.SKILLED, SquadRank.NOVICE, SquadRank.NOVICE, SquadRank.NOVICE);
    }

    /** True once the player comes close enough for the ambush group to materialize in loaded terrain. */
    public static boolean shouldMaterialize(double horizontalDistSqr) {
        return Double.isFinite(horizontalDistSqr)
                && horizontalDistSqr >= 0.0D
                && horizontalDistSqr <= MATERIALIZE_DISTANCE * MATERIALIZE_DISTANCE;
    }

    /**
     * True when the bandits reveal the ambush: either the player walked close
     * enough to the fake stash / a waiting bandit, or combat already broke out
     * within engagement range.
     */
    public static boolean shouldTrigger(double distToAnchorSqr, double minDistToBanditSqr, boolean engagedByCombat) {
        double triggerSqr = TRIGGER_DISTANCE * TRIGGER_DISTANCE;
        if (Double.isFinite(distToAnchorSqr) && distToAnchorSqr >= 0.0D && distToAnchorSqr <= triggerSqr) {
            return true;
        }
        if (Double.isFinite(minDistToBanditSqr) && minDistToBanditSqr >= 0.0D && minDistToBanditSqr <= triggerSqr) {
            return true;
        }
        double aggroSqr = AGGRO_TRIGGER_DISTANCE * AGGRO_TRIGGER_DISTANCE;
        return engagedByCombat
                && Double.isFinite(minDistToBanditSqr)
                && minDistToBanditSqr >= 0.0D
                && minDistToBanditSqr <= aggroSqr;
    }
}
