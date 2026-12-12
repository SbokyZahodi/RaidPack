package com.raidpack.ai.mutant;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Prey flight: the movement owner while a herd runs from a threat.
 *
 * <p>Prey species never start a fight, so without this goal a herd stood still
 * while the stalker walked right up to it: perception gave them no target and
 * {@link MutantCombatGoal} only exists for a target. The two goals share a
 * priority and are mutually exclusive — a target means combat already decided.</p>
 */
final class MutantFleeGoal extends Goal {
    /** Flight length of one leg; a new leg is planned once the herd arrives. */
    private static final double ESCAPE_DISTANCE = 16;
    private static final double SPEED = 1.65;

    private final MutantEntity mob;
    private final MutantPathDriver movement;
    private Vec3 escape;
    private int escapeCooldown;

    MutantFleeGoal(MutantEntity mob) {
        this.mob = mob;
        this.movement = new MutantPathDriver(mob);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override public boolean canUse() { return mob.getTarget() == null && mob.isFleeing(); }
    @Override public boolean canContinueToUse() { return canUse(); }
    @Override public boolean requiresUpdateEveryTick() { return true; }

    @Override public void start() {
        movement.reset();
        escape = null;
        escapeCooldown = 0;
        mob.setRunning(true);
    }

    @Override public void stop() {
        mob.getNavigation().stop();
        mob.setRunning(false);
        movement.reset();
        escape = null;
    }

    @Override public void tick() {
        LivingEntity danger = mob.fleeThreat();
        if (danger == null) return;
        if (escape == null || mob.position().distanceToSqr(escape) < 9
                || mob.inAnomalyZone(escape.x, escape.z, 0)) {
            // A failed search is expensive; a cornered herd retries on a short timer.
            if (escape == null && escapeCooldown-- > 0) return;
            escapeCooldown = 6;
            Vec3 next = pickSafeEscape(danger.position());
            if (next != null) escape = next;
            else if (escape != null && mob.inAnomalyZone(escape.x, escape.z, 0)) escape = null;
        }
        if (escape == null) {
            // Cornered: hold position rather than push into the wall.
            mob.getNavigation().stop();
            mob.setRunning(false);
            return;
        }
        // Look along the escape vector so head/body yaw aligns smoothly with running direction.
        mob.getLookControl().setLookAt(escape.x, mob.getEyeY(), escape.z, 30, 30);
        mob.setRunning(true);
        movement.move(escape, SPEED, "flee");
    }

    private Vec3 pickSafeEscape(Vec3 danger) {
        for (int attempt = 0; attempt < 6; attempt++) {
            Vec3 candidate = DefaultRandomPos.getPosAway(mob, (int) ESCAPE_DISTANCE, 6, danger);
            if (candidate != null && !mob.inAnomalyZone(candidate.x, candidate.z, 1)) {
                return candidate;
            }
        }
        return mob.nearAnomalyZone(1) ? mob.findSafeEscapePoint() : null;
    }
}
