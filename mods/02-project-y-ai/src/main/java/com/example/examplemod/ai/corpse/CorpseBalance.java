package com.example.examplemod.ai.corpse;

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
    /** Hard cap for the inherited knockback so heavy hits do not launch corpses. */
    public static final double IMPULSE_MAX = 0.45;

    private CorpseBalance() {
    }
}
