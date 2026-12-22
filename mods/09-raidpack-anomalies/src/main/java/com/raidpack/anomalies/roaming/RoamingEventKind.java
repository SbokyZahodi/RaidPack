package com.raidpack.anomalies.roaming;

/**
 * Instantaneous events emitted by roaming predators for immediate client VFX,
 * camera feedback, and synchronized impact cues without waiting for periodic snapshots.
 */
public enum RoamingEventKind {
    /** Approach telegraph / lock-on warning pulse. */
    TELEGRAPH_PULSE,
    /** High-energy ricochet off a wall, tree, or solid obstacle (Katun). */
    BOUNCE,
    /** Direct contact hit / impact shockwave. */
    STRIKE,
    /** Earth wave eruption knocking the target down (Mole). */
    ERUPT,
    /** Peak spin-and-fling launch release (Vortex). */
    THROW,
    /** Electrical snap / crackle discharge burst (Ball Lightning). */
    DISCHARGE,
    /** Earth mound churning/subsiding when target freezes (Mole). */
    SUBSIDE,
    /** Notable phase shift (e.g. Katun entering safe cooldown or reawakening). */
    PHASE_SHIFT;

    public static RoamingEventKind fromOrdinal(int ordinal) {
        RoamingEventKind[] values = values();
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : STRIKE;
    }
}
