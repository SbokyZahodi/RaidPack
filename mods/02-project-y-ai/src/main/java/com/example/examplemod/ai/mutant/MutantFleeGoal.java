package com.example.examplemod.ai.mutant;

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
    private static final double ESCAPE_DISTANCE = 14;
    private static final double SPEED = 1.45;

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
        // The danger stays in view: a blind escape would run straight past it.
        mob.getLookControl().setLookAt(danger, 30, 30);
        if (escape == null || mob.position().distanceToSqr(escape) < 9) {
            // A failed search is expensive; a cornered herd retries on a timer.
            if (escape == null && escapeCooldown-- > 0) return;
            escapeCooldown = 20;
            escape = DefaultRandomPos.getPosAway(mob, (int) ESCAPE_DISTANCE, 6, danger.position());
        }
        if (escape == null) {
            // Cornered: hold position rather than push into the wall.
            mob.getNavigation().stop();
            mob.setRunning(false);
            return;
        }
        mob.setRunning(true);
        movement.move(escape, SPEED, "flee");
    }
}
