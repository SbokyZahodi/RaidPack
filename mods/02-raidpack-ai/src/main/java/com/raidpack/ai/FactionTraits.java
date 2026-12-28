package com.raidpack.ai;

import com.raidpack.simulation.api.Faction;

/**
 * Faction-specific behaviour that is decided without a world, so the differences
 * can be checked offline. Zombified raiders are the deliberately degraded case:
 * they shuffle instead of jogging, shoot badly, notice threats late and never
 * take cover, investigate noise or search bodies.
 */
public final class FactionTraits {
    /** Horizontal one-sigma aim error of an infected shooter, relative to its rank. */
    public static final double ZOMBIFIED_AIM_MULTIPLIER = 6.0D;
    /** Movement speed of an infected raider, relative to its rolled rank. */
    public static final double ZOMBIFIED_SPEED_MULTIPLIER = 0.55D;
    /** Virtual-fight damage, lowered for the same poor marksmanship as the physical shot spread. */
    public static final double ZOMBIFIED_DAMAGE_MULTIPLIER = 0.55D;
    /** Infected raiders only notice what walks into their short field of view. */
    public static final double ZOMBIFIED_FOLLOW_RANGE = 24.0D;
    /** Their threat scan runs once per 0.8 s instead of every 0.2 s. */
    public static final int ZOMBIFIED_SCAN_INTERVAL = 16;
    /** Close-quarters gunshot / buddy-death awareness radius for zombified NPCs (same room / wing). */
    public static final double ZOMBIFIED_CLOSE_HEAR_RADIUS = 22.0D;
    /** Vertical slab limit for zombified close hearing so gunfights never bleed across bunker floors. */
    public static final double ZOMBIFIED_CLOSE_HEAR_VERTICAL = 4.5D;

    private FactionTraits() { }

    /** True for the shambling infected, who use their own gait and posture. */
    public static boolean shambles(Faction faction) {
        return faction == Faction.ZOMBIFIED;
    }

    public static double aimDeviationDegrees(Faction faction, double base) {
        return shambles(faction) ? base * ZOMBIFIED_AIM_MULTIPLIER : base;
    }

    public static double movementSpeedMultiplier(Faction faction) {
        return shambles(faction) ? ZOMBIFIED_SPEED_MULTIPLIER : 1.0D;
    }

    public static double damageMultiplier(Faction faction) {
        return shambles(faction) ? ZOMBIFIED_DAMAGE_MULTIPLIER : 1.0D;
    }

    public static double walkingPace(Faction faction, double base) {
        return base * movementSpeedMultiplier(faction);
    }

    public static double followRange(Faction faction, double base) {
        return shambles(faction) ? Math.min(base, ZOMBIFIED_FOLLOW_RANGE) : base;
    }

    public static int threatScanInterval(Faction faction) {
        return shambles(faction) ? ZOMBIFIED_SCAN_INTERVAL : 4;
    }

    /** Distant gunfire, impacts and screams: the infected ignore long-range reports across the map. */
    public static boolean hearsDistantNoise(Faction faction) {
        return !shambles(faction);
    }

    /**
     * Close-quarters awareness: zombified NPCs still react to nearby gunfire and dying comrades
     * in the same room/corridor (strictly on their own floor), instead of standing oblivious.
     */
    public static boolean hearsCloseNoise(Faction faction, double distanceSqr, double verticalDistance) {
        if (hearsDistantNoise(faction)) {
            return true;
        }
        return Math.abs(verticalDistance) <= ZOMBIFIED_CLOSE_HEAR_VERTICAL
                && distanceSqr <= ZOMBIFIED_CLOSE_HEAR_RADIUS * ZOMBIFIED_CLOSE_HEAR_RADIUS;
    }

    /** Infected raiders walk into the open instead of using cover or flanking. */
    public static boolean takesCover(Faction faction) {
        return !shambles(faction);
    }

    /** Infected raiders never pick up loot from bodies. */
    public static boolean scavenges(Faction faction) {
        return !shambles(faction);
    }
}
