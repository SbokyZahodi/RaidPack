package com.raidpack.ai.mutant;

import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Instinctive anomaly recoil: takes priority over pursuit and roaming whenever
 * a mutant ends up inside an anomaly hazard or was just struck by one, driving
 * it straight out to safe ground instead of letting it stand or charge deeper in.
 */
final class MutantAnomalyEscapeGoal extends Goal {
    private static final double ESCAPE_SPEED = 1.65;
    private static final int STUCK_RESET_TICKS = 16;

    private final MutantEntity mob;
    private final MutantPathDriver movement;
    private Vec3 safeTarget;
    private Vec3 progressPos;
    private int searchCooldown;
    private int stuckTicks;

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
        progressPos = mob.position();
        searchCooldown = 0;
        stuckTicks = 0;
        mob.finishAttack();
        mob.setRunning(true);
    }

    @Override public void stop() {
        mob.getNavigation().stop();
        mob.setRunning(false);
        movement.reset();
        safeTarget = null;
        progressPos = null;
        stuckTicks = 0;
    }

    @Override public void tick() {
        if (!mob.nearAnomalyZone(1)) {
            // Safely outside the anomaly perimeter: release control immediately instead of freezing.
            mob.clearAnomalyEscape();
            mob.getNavigation().stop();
            mob.setRunning(false);
            return;
        }
        if (safeTarget != null && mob.inAnomalyZone(safeTarget.x, safeTarget.y, safeTarget.z, 0)) {
            safeTarget = null;
            stuckTicks = 0;
        }
        if (progressPos == null || mob.position().distanceToSqr(progressPos) >= 0.35D * 0.35D) {
            progressPos = mob.position();
            stuckTicks = 0;
        } else {
            stuckTicks++;
        }
        boolean unreachable = safeTarget != null && stuckTicks >= STUCK_RESET_TICKS;
        if (safeTarget == null || mob.position().distanceToSqr(safeTarget) < 4 || unreachable) {
            if (unreachable) {
                safeTarget = null;
                stuckTicks = 0;
                movement.reset();
                // Try an alternate random safe direction before retrying the ring search.
                for (int attempt = 0; attempt < 6; attempt++) {
                    Vec3 alt = DefaultRandomPos.getPos(mob, 14, 5);
                    if (alt != null && !mob.inAnomalyZone(alt.x, alt.y, alt.z, 1)
                            && mob.withinTerritory(alt.x, alt.y, alt.z)) {
                        safeTarget = alt;
                        break;
                    }
                }
            }
            if (safeTarget == null) {
                if (searchCooldown-- > 0) return;
                searchCooldown = 8;
                safeTarget = mob.findSafeEscapePoint();
            }
        }
        if (safeTarget == null) {
            mob.getNavigation().stop();
            mob.setRunning(false);
            return;
        }
        mob.getLookControl().setLookAt(safeTarget.x, mob.getEyeY(), safeTarget.z, 30, 30);
        mob.setRunning(true);
        if (!movement.move(safeTarget, ESCAPE_SPEED, "anomaly_escape")) {
            stuckTicks += 4;
        }
    }
}
