package com.raidpack.anomalies.roaming;

/**
 * Shared behavioral lifecycle phases for all roaming predator anomalies.
 * Both client visuals and moving 3D audio read the active phase to produce
 * clear telegraphs, readable aggression, and unmistakable safe windows.
 */
public enum RoamingPhase {
    /** Cruising / patrolling territory with no locked target. */
    PATROL,
    /** Approach telegraph / lock-on / wind-up warning before active pursuit or dash. */
    TELEGRAPH,
    /** Active pursuit, lunge, roll, plow, or suction pull. */
    HUNT,
    /** Brief high-energy contact impact, eruption, discharge, or throw moment. */
    STRIKE,
    /** Target stopped moving or broke line-of-sight: searching, churning, decaying. */
    SEARCH,
    /** Safe recovery / recharge window where the player can safely pass or recover. */
    COOLDOWN;

    public static RoamingPhase fromOrdinal(int ordinal) {
        RoamingPhase[] values = values();
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : PATROL;
    }
}
