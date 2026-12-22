package com.raidpack.ai.behavior;

/**
 * Authoritative high-level behavior mode for human raid NPCs ({@code AutoGunOperator}).
 *
 * <p>Every managed NPC owns exactly one active mode on any server tick, resolved by
 * {@link NpcBehaviorRules} in strict priority order. Subsystems (patrol, investigation,
 * corpse scavenging, rest, posture rendering and virtualization) consult this single
 * source of truth instead of racing through scattered timers and {@code busy} flags.</p>
 */
public enum NpcBehaviorMode {
    /** Active firefight against a live target. */
    COMBAT,
    /** Emission / blowout hold: non-combat routines paused while staying alert. */
    BLOWOUT_HOLD,
    /** Waiting to talk or trade with a nearby player (field contacts/traders). */
    CONTACT_WAIT,
    /** Investigating gunfire, impacts, or nearby loud events. */
    INVESTIGATE,
    /**
     * Post-combat settle: holds position briefly after a fight ends (finishing reload,
     * scanning the last contact and flanks) before transitioning directly to SCAVENGE
     * or PATROL without leaking into patrol mid-transition.
     */
    POST_COMBAT,
    /** Continuous multi-body corpse scavenging sweep with squadmate reservation. */
    SCAVENGE,
    /** Calm rest at a patrol stop or campfire. */
    REST,
    /** Default simulation patrol march or event guard route. */
    PATROL;

    /** Only PATROL lets the simulation route driver issue movement and patrol gaze. */
    public boolean allowsPatrol() {
        return this == PATROL;
    }

    /** Corpse scavenging may start or continue only when higher-priority states are inactive. */
    public boolean allowsScavenge() {
        return this == SCAVENGE || this == PATROL || this == REST;
    }

    /** Calm rest is only allowed while patrolling or already resting. */
    public boolean allowsRest() {
        return this == REST || this == PATROL;
    }

    /** Modes that hold the weapon ready in hands (not slung on the back). */
    public boolean keepsWeaponReady() {
        return this == COMBAT || this == BLOWOUT_HOLD || this == INVESTIGATE || this == POST_COMBAT;
    }

    /** Any non-patrol activity must finish in the physical world before virtualization. */
    public boolean blocksVirtualization() {
        return this != PATROL;
    }
}
