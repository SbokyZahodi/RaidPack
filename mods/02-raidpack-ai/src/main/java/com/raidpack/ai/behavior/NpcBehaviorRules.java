package com.raidpack.ai.behavior;

/**
 * Pure, Minecraft-free state machine that arbitrates high-level NPC behavior transitions.
 *
 * <p>Priority order (highest first):
 * {@code COMBAT > BLOWOUT_HOLD > CONTACT_WAIT > INVESTIGATE > POST_COMBAT > SCAVENGE > REST > PATROL}.</p>
 *
 * <p>Key guarantees:</p>
 * <ul>
 *   <li>Leaving {@code COMBAT} always enters {@code POST_COMBAT} for non-shambling humans,
 *       holding them on site to finish reloading and scan flanks instead of immediately bolting
 *       back to a patrol waypoint.</li>
 *   <li>When {@code POST_COMBAT} or {@code INVESTIGATE} ends with lootable corpses nearby,
 *       the state machine hands off directly to {@code SCAVENGE} with a short startup grace
 *       window covering vanilla {@code GoalSelector}'s 2-tick {@code canUse} cadence, so
 *       {@code PATROL} never slips into the gap.</li>
 * </ul>
 */
public final class NpcBehaviorRules {
    /** Baseline settle/scan hold after leaving combat (2.5 s). */
    public static final long POST_COMBAT_TICKS = 50L;
    /** Hard cap for extending post-combat settle while finishing a gun reload (5.5 s). */
    public static final long POST_COMBAT_MAX_RELOAD_TICKS = 110L;
    /** Brief caution hold if hit by a still-living unseen attacker without a live target (3 s). */
    public static final long HURT_CAUTION_TICKS = 60L;
    /** Elevated alertness duration applied when entering post-combat settle (15 s). */
    public static final long POST_COMBAT_ALERT_TICKS = 300L;
    /** Grace ticks holding SCAVENGE while GoalSelector schedules NpcScavengeGoal.start(). */
    public static final int SCAVENGE_HANDOFF_GRACE_TICKS = 4;

    /** Scavenging session limits shared by NpcScavengeGoal and offline tests. */
    public static final int SCAVENGE_APPROACH_TIMEOUT = 240;
    public static final int SCAVENGE_SEARCH_TICKS = 70;
    public static final int SCAVENGE_STALL_TICKS = 40;
    public static final long SCAVENGE_UNREACHABLE_COOLDOWN = 600L;
    public static final int SCAVENGE_MAX_BODIES_PER_SESSION = 6;
    public static final long SCAVENGE_IDLE_SCAN_TICKS = 30L;
    public static final long SCAVENGE_NO_CORPSE_COOLDOWN = 40L;

    private NpcBehaviorRules() {}

    public record Inputs(
            boolean hasTarget,
            boolean blowoutHold,
            boolean contactWaiting,
            boolean investigating,
            boolean hurtByLivingAttacker,
            int ticksSinceHurt,
            boolean reloading,
            boolean shambles,
            boolean scavenging,
            boolean resting,
            boolean scavengeAvailableNow
    ) {}

    public static final class State {
        private NpcBehaviorMode mode = NpcBehaviorMode.PATROL;
        private boolean wasInCombat;
        private long postCombatStarted;
        private long postCombatUntil;
        private int scavengeHandoffTicks;

        public NpcBehaviorMode mode() {
            return mode;
        }

        public long postCombatStarted() {
            return postCombatStarted;
        }

        /**
         * True when the next {@link #step} is about to leave POST_COMBAT or INVESTIGATE
         * (or is completing a SCAVENGE handoff) and therefore needs an immediate corpse check
         * to prevent a 1-tick leak into PATROL.
         */
        public boolean wantsImmediateScavengeProbe(long now, boolean hasTarget, boolean blowoutHold,
                                                   boolean contactWaiting, boolean investigating,
                                                   boolean reloading, boolean scavenging) {
            if (hasTarget || blowoutHold || contactWaiting || investigating || scavenging) {
                return false;
            }
            if (scavengeHandoffTicks > 0) {
                return true;
            }
            if (mode == NpcBehaviorMode.INVESTIGATE) {
                return true;
            }
            if (postCombatUntil > 0L) {
                boolean reloadingWithinCap = reloading && (now - postCombatStarted) < POST_COMBAT_MAX_RELOAD_TICKS;
                return now >= postCombatUntil && !reloadingWithinCap;
            }
            return false;
        }

        public NpcBehaviorMode step(long now, Inputs in) {
            // 1. Active combat always preempts everything.
            if (in.hasTarget()) {
                wasInCombat = true;
                postCombatStarted = 0L;
                postCombatUntil = 0L;
                scavengeHandoffTicks = 0;
                mode = NpcBehaviorMode.COMBAT;
                return mode;
            }

            // 2. Just exited combat: enter POST_COMBAT settle for non-shambling humans.
            if (wasInCombat) {
                wasInCombat = false;
                if (!in.shambles() && !in.blowoutHold()) {
                    postCombatStarted = now;
                    postCombatUntil = now + POST_COMBAT_TICKS;
                }
            }

            // 3. Emission / blowout hold pauses non-combat routines.
            if (in.blowoutHold()) {
                postCombatStarted = 0L;
                postCombatUntil = 0L;
                scavengeHandoffTicks = 0;
                mode = NpcBehaviorMode.BLOWOUT_HOLD;
                return mode;
            }

            // 4. Nearby player engaging a field contact / trader.
            if (in.contactWaiting()) {
                postCombatStarted = 0L;
                postCombatUntil = 0L;
                scavengeHandoffTicks = 0;
                mode = NpcBehaviorMode.CONTACT_WAIT;
                return mode;
            }

            // 5. Active gunfire or loud-event investigation.
            if (in.investigating()) {
                postCombatStarted = 0L;
                postCombatUntil = 0L;
                scavengeHandoffTicks = 0;
                mode = NpcBehaviorMode.INVESTIGATE;
                return mode;
            }

            // 6. Struck by a still-living unseen attacker -> brief caution hold.
            if (!in.shambles() && in.hurtByLivingAttacker() && in.ticksSinceHurt() >= 0
                    && in.ticksSinceHurt() < HURT_CAUTION_TICKS) {
                long cautionUntil = now + (HURT_CAUTION_TICKS - in.ticksSinceHurt());
                if (postCombatUntil == 0L) {
                    postCombatStarted = now;
                }
                postCombatUntil = Math.max(postCombatUntil, cautionUntil);
            }

            boolean justFinishedPriorityTask = (mode == NpcBehaviorMode.INVESTIGATE);

            // 7. POST_COMBAT settle (extends while finishing a reload up to hard cap).
            if (postCombatUntil > 0L) {
                boolean reloadingWithinCap = in.reloading()
                        && (now - postCombatStarted) < POST_COMBAT_MAX_RELOAD_TICKS;
                if (now < postCombatUntil || reloadingWithinCap) {
                    scavengeHandoffTicks = 0;
                    mode = NpcBehaviorMode.POST_COMBAT;
                    return mode;
                }
                postCombatStarted = 0L;
                postCombatUntil = 0L;
                justFinishedPriorityTask = true;
            }

            // 8. Continuous corpse scavenging (or zero-gap handoff straight from POST_COMBAT / INVESTIGATE).
            if (in.scavenging()) {
                scavengeHandoffTicks = 0;
                mode = NpcBehaviorMode.SCAVENGE;
                return mode;
            }
            if (justFinishedPriorityTask && !in.shambles() && in.scavengeAvailableNow()) {
                scavengeHandoffTicks = SCAVENGE_HANDOFF_GRACE_TICKS;
                mode = NpcBehaviorMode.SCAVENGE;
                return mode;
            }
            if (scavengeHandoffTicks > 0) {
                if (!in.shambles() && in.scavengeAvailableNow()) {
                    scavengeHandoffTicks--;
                    mode = NpcBehaviorMode.SCAVENGE;
                    return mode;
                }
                scavengeHandoffTicks = 0;
            }

            // 9. Calm rest at a patrol stop / campfire.
            if (in.resting()) {
                mode = NpcBehaviorMode.REST;
                return mode;
            }

            // 10. Default simulation patrol / guard route.
            mode = NpcBehaviorMode.PATROL;
            return mode;
        }
    }
}
