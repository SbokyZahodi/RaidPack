package com.raidpack.ai.mutant;

import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Lightweight gunshot/scream investigation for wild mutants when the source is unseen.
 * Moves toward a per-entity spread point around the noise, pauses briefly to scan,
 * and yields immediately if a real target enters sight or an anomaly recoil triggers.
 */
final class MutantInvestigateGoal extends Goal {
    private static final double APPROACH_SPEED = 1.25D;
    private static final double ARRIVED_DIST_SQR = 4.0D * 4.0D;
    private static final int SCAN_TICKS = 30;
    private static final int STALL_ABANDON_TICKS = 35;

    private final MutantEntity mob;
    private final MutantPathDriver movement;
    private Vec3 lastTarget;
    private int scanTicks;
    private int stallTicks;

    MutantInvestigateGoal(MutantEntity mob) {
        this.mob = mob;
        this.movement = new MutantPathDriver(mob);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        return mob.getTarget() == null && !mob.isFleeing() && !mob.isEscapingAnomaly()
                && mob.isInvestigatingNoise();
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void start() {
        movement.reset();
        lastTarget = null;
        scanTicks = 0;
        stallTicks = 0;
    }

    @Override
    public void stop() {
        mob.getNavigation().stop();
        mob.setRunning(false);
        movement.reset();
        lastTarget = null;
        scanTicks = 0;
        stallTicks = 0;
    }

    @Override
    public void tick() {
        Vec3 target = mob.investigatePosition();
        if (target == null || mob.inAnomalyZone(target.x, target.y, target.z, 0)
                || !mob.withinTerritory(target.x, target.y, target.z)) {
            mob.clearInvestigation();
            return;
        }
        if (lastTarget == null || lastTarget.distanceToSqr(target) > 4.0D) {
            lastTarget = target;
            scanTicks = 0;
            stallTicks = 0;
            movement.reset();
        }
        mob.getLookControl().setLookAt(target.x, target.y + 1.0D, target.z, 25.0F, 25.0F);
        double distSqr = mob.position().distanceToSqr(target);
        if (distSqr <= ARRIVED_DIST_SQR) {
            mob.getNavigation().stop();
            mob.setRunning(false);
            if (++scanTicks >= SCAN_TICKS) {
                mob.clearInvestigation();
            }
            return;
        }
        mob.setRunning(distSqr > 10.0D * 10.0D);
        boolean moving = movement.move(target, APPROACH_SPEED, "investigate");
        if (moving) {
            stallTicks = 0;
        } else if (++stallTicks >= STALL_ABANDON_TICKS) {
            mob.clearInvestigation();
        }
    }
}
