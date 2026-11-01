package com.example.examplemod.ai.corpse;

/**
 * How a humanoid NPC died, as far as the body can show it.
 *
 * <p>The kind only selects the collapse choreography in {@link NpcCollapseDrive};
 * damage, loot and aggro are decided elsewhere. {@code limpTicks} is the nominal
 * number of ticks from the killing hit until the body is completely slack, which
 * is the number a death feels like on screen: a shot through the head drops the
 * body almost at once, a wound to the torso is followed by an attempt to stay
 * upright. These are presentation values, not a balance resource.</p>
 */
public enum NpcDeathKind {
    /** Instant loss of consciousness: no bracing, the body drops as dead weight. */
    HEADSHOT("headshot", 4),
    /** Hit in the torso: the most common case, a stagger before the knees give. */
    TORSO("torso", 12),
    /** Legs stop holding: the body folds downwards and the hands reach the ground. */
    LIMB("limb", 9),
    /** Explosion or a strong launch: the body is thrown and never regains itself. */
    BLAST("blast", 1),
    /** Fall damage or a body already collapsed: almost no tone left. */
    FALL("fall", 2),
    /** Environment, anomaly, script or no attacker at all: a slow sideways fold. */
    GENERIC("generic", 8);

    private final String id;
    private final int limpTicks;

    NpcDeathKind(String id, int limpTicks) {
        this.id = id;
        this.limpTicks = limpTicks;
    }

    /** Stable network id; never localise it and never rename an existing value. */
    public String id() {
        return id;
    }

    /** Nominal ticks from the killing hit to a fully limp body. */
    public int limpTicks() {
        return limpTicks;
    }

    /** Unknown ids fall back to {@link #GENERIC}; a bad packet must not kill the body. */
    public static NpcDeathKind byId(String id) {
        if (id != null) {
            for (NpcDeathKind kind : values()) {
                if (kind.id.equals(id)) {
                    return kind;
                }
            }
        }
        return GENERIC;
    }
}
