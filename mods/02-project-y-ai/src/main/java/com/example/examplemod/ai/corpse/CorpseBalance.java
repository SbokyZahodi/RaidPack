package com.example.examplemod.ai.corpse;

/**
 * Presentation-only tuning of ragdoll corpses. Corpses are cosmetic: loot is
 * handled by {@code SimulationLoot} / {@code MutantParts}, so every constant
 * here only shapes how long and how dramatically a body lies on the ground.
 */
public final class CorpseBalance {
    /** How long a corpse stays before it is silently discarded. */
    public static final int LIFETIME_TICKS = 40 * 20;
    /** Hard cap of simultaneous corpses in one level; the oldest vanish first. */
    public static final int MAX_CORPSES = 48;
    /** Base sideways fling on death, in blocks per tick. */
    public static final double IMPULSE_BASE = 0.22;
    /** Extra upward component of the death fling, in blocks per tick. */
    public static final double IMPULSE_UP = 0.14;
    /** Hard cap for the inherited knockback so heavy hits do not launch corpses. */
    public static final double IMPULSE_MAX = 0.45;

    private CorpseBalance() {
    }
}
