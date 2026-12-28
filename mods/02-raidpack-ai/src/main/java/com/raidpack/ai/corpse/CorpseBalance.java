package com.raidpack.ai.corpse;

import org.joml.Vector3f;

/**
 * Tuning of physical lootable corpses. Corpses now own the death loot, so
 * they persist for the whole raid instead of vanishing after seconds.
 */
public final class CorpseBalance {
    /** Corpses live until the raid ends: 30 minutes cover the 15-minute raid + buffer. */
    public static final int LIFETIME_TICKS = 30 * 60 * 20;
    /** Hard cap of simultaneous corpses in one level; the oldest vanish first. */
    public static final int MAX_CORPSES = 64;
    /** Base sideways fling on death, in blocks per tick. */
    public static final double IMPULSE_BASE = 0.08;
    /** Extra upward component of the death fling, in blocks per tick. */
    public static final double IMPULSE_UP = 0.02;
    /** Hard cap for the inherited horizontal speed (blocks/tick) so lunges do not launch corpses. */
    public static final double IMPULSE_MAX = 0.20;
    /** Hard cap for inherited upward speed (blocks/tick) under CorpseRig's 9.81 m/s^2 gravity. */
    public static final double UPWARD_IMPULSE_MAX = 0.075;

    private CorpseBalance() {
    }

    /**
     * Converts a living mutant's Minecraft tick velocity (32 m/s^2 gravity, 0.98 drag)
     * into bounded CorpseRig tick velocity (9.81 m/s^2 gravity) so a mutant killed mid-lunge
     * keeps grounded forward momentum instead of launching into the ceiling.
     */
    public static Vector3f scaleMutantVelocity(double vx, double vy, double vz) {
        double sx = vx * 0.50D;
        double sz = vz * 0.50D;
        double horiz = Math.hypot(sx, sz);
        if (horiz > IMPULSE_MAX && horiz > 1e-6D) {
            double s = IMPULSE_MAX / horiz;
            sx *= s;
            sz *= s;
        }
        double sy = vy > 0.0D
                ? Math.min(UPWARD_IMPULSE_MAX, vy * 0.25D)
                : Math.max(-0.65D, vy);
        return new Vector3f((float) sx, (float) sy, (float) sz);
    }
}
