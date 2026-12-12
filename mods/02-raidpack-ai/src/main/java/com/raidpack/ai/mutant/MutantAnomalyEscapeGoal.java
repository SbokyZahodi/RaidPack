package com.raidpack.ai.mutant;

import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Instinctive anomaly recoil: takes priority over pursuit and roaming whenever
 * a mutant ends up inside an anomaly hazard or was just struck by one, driving
 * it straight out to safe ground instead of letting it stand or charge deeper in.
 */
final class MutantAnomalyEscapeGoal extends Goal {
    private static final double ESCAPE_SPEED = 1.65;

    private final MutantEntity mob;
    private final MutantPathDriver movement;
    private Vec3 safeTarget;
    private int searchCooldown;

    MutantAnomalyEscapeGoal(MutantEntity mob) {
        this.mob = mob;
        this.movement = new MutantPathDriver(mob);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override public boolean canUse() { return mob.isEscapingAnomaly(); }
    @Override public boolean canContinueToUse() { return mob.isEscapingAnomaly(); }
    @Override public boolean requiresUpdateEveryTick() { return true; }

    @Override public void start() {
        movement.reset();
        safeTarget = null;
        searchCooldown = 0;
        mob.finishAttack();
        mob.setRunning(true);
    }

    @Override public void stop() {
        mob.getNavigation().stop();
        mob.setRunning(false);
        movement.reset();
        safeTarget = null;
    }

    @Override public void tick() {
        if (safeTarget != null && mob.inAnomalyZone(safeTarget.x, safeTarget.z, 0)) {
            safeTarget = null;
        }
        if (safeTarget == null || mob.position().distanceToSqr(safeTarget) < 4) {
            if (!mob.nearAnomalyZone(1)) {
                mob.getNavigation().stop();
                mob.setRunning(false);
                return;
            }
            if (searchCooldown-- > 0) return;
            searchCooldown = 8;
            safeTarget = mob.findSafeEscapePoint();
        }
        if (safeTarget == null) {
            mob.getNavigation().stop();
            mob.setRunning(false);
            return;
        }
        mob.getLookControl().setLookAt(safeTarget.x, mob.getEyeY(), safeTarget.z, 30, 30);
        mob.setRunning(true);
        movement.move(safeTarget, ESCAPE_SPEED, "anomaly_escape");
    }
}
