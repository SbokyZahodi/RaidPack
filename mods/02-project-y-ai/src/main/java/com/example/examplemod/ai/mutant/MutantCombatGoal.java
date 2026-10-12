package com.example.examplemod.ai.mutant;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;
import java.util.List;

/** Owns combat navigation, so roaming and vanilla melee cannot overwrite tactical paths. */
final class MutantCombatGoal extends Goal {
    private final MutantEntity mob;
    private int attackCooldown, pathCooldown, chargeCooldown, windup, chargeTicks, recovery;
    private int retreatTicks, biteRecovery;
    private Vec3 chargeDestination;
    private boolean chargingHit;
    private List<MutantEntity> pack = List.of();
    private int packRefresh;

    MutantCombatGoal(MutantEntity mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override public boolean canUse() { return validTarget(); }
    @Override public boolean canContinueToUse() { return validTarget(); }
    private boolean validTarget() {
        LivingEntity target = mob.getTarget();
        return target != null && target.isAlive() && mob.canAttack(target)
                && !mob.isAlliedTo(target) && mob.distanceToSqr(target) <= 96 * 96;
    }
    @Override public boolean requiresUpdateEveryTick() { return true; }
    @Override public void start() { pathCooldown = 0; packRefresh = 0; }
    @Override public void stop() {
        mob.getNavigation().stop();
        mob.setRunning(false);
        windup = chargeTicks = recovery = retreatTicks = biteRecovery = 0;
        chargeDestination = null;
        pack = List.of();
    }

    @Override public void tick() {
        LivingEntity target = mob.getTarget();
        if (target == null) return;
        if (attackCooldown > 0) attackCooldown--;
        if (pathCooldown > 0) pathCooldown--;
        if (chargeCooldown > 0) chargeCooldown--;
        if (biteRecovery > 0) biteRecovery--;
        mob.getLookControl().setLookAt(target, 30, 30);
        String kind = MutantContent.kind(mob.getType()).id();
        if (--packRefresh <= 0) {
            pack = mob.combatPack(target, 24);
            packRefresh = 20;
        }
        if ("flesh".equals(kind) && retreat(target)) return;
        if ("boar".equals(kind) && charge(target)) return;
        if (MutantCombatRules.canine(kind) && flank(target)) return;
        pursue(target, "pseudogigant".equals(kind) ? 1.25 : 1.5);
        strike(target);
    }

    private boolean retreat(LivingEntity target) {
        int support = (int) pack.stream().filter(kin -> kin.getHealth() / kin.getMaxHealth() >= .35F).count();
        if (MutantCombatRules.fleshFlees(mob.getHealth() / mob.getMaxHealth(), support, mob.underPressure())) {
            if (retreatTicks == 0) {
                mob.getNavigation().stop();
                pathCooldown = 0;
            }
            retreatTicks = 100;
        } else if (retreatTicks > 0 && --retreatTicks == 0) pathCooldown = 0;
        if (retreatTicks == 0) return false;
        mob.setRunning(true);
        if (pathCooldown == 0) {
            // Sample supported escape positions and let navigation find a path.
            Vec3 escape = DefaultRandomPos.getPosAway(mob, 14, 5, target.position());
            if (escape != null) mob.getNavigation().moveTo(escape.x, escape.y, escape.z, 1.7);
            pathCooldown = 10;
        }
        // A cornered flesh may defend itself, but never follows its prey while fleeing.
        if (mob.getNavigation().isDone() && mob.distanceToSqr(target) <= reachSqr(target)) strike(target);
        return true;
    }

    private boolean flank(LivingEntity target) {
        int slot = pack.indexOf(mob), count = pack.size();
        if (count < 2 || mob.distanceToSqr(target) > 18 * 18) return false;
        if (biteRecovery == 0 && MutantCombatRules.canineStrikes((int) (mob.level().getGameTime() % 80), slot, count)) {
            pursue(target, 1.7);
            if (strike(target)) { biteRecovery = 24; pathCooldown = 0; }
            return true;
        }
        double angle = MutantCombatRules.flankAngle(slot, count);
        double radius = 3.5 + (slot % 2) * .8;
        mob.setRunning(true);
        if (pathCooldown == 0) {
            boolean found = mob.getNavigation().moveTo(target.getX() + Math.cos(angle) * radius,
                    target.getY(), target.getZ() + Math.sin(angle) * radius, 1.55);
            if (!found) mob.getNavigation().moveTo(target, 1.5);
            pathCooldown = 8;
        }
        return true;
    }

    private boolean charge(LivingEntity target) {
        if (recovery > 0) {
            recovery--;
            pursue(target, .75);
            return true;
        }
        if (windup > 0) {
            mob.getNavigation().stop();
            mob.setRunning(false);
            if (--windup == 0) {
                Vec3 direction = target.position().subtract(mob.position()).multiply(1, 0, 1).normalize();
                // Commit to a lane. A player can dodge instead of being tracked through the turn.
                chargeDestination = target.position().add(direction.scale(4));
                chargeTicks = 28;
                chargingHit = false;
                pathCooldown = 0;
                mob.playSound(MutantContent.sound(mob.getType(), "attack"), 1.4F, .8F);
            }
            return true;
        }
        if (chargeTicks > 0) {
            mob.setRunning(true);
            if (pathCooldown == 0) {
                if (!mob.getNavigation().moveTo(chargeDestination.x, chargeDestination.y, chargeDestination.z, 2.15)) {
                    finishCharge();
                    return true;
                }
                pathCooldown = 6;
            }
            if (!chargingHit && strike(target)) {
                chargingHit = true;
                target.knockback(1.1, mob.getX() - target.getX(), mob.getZ() - target.getZ());
                finishCharge();
            } else if (--chargeTicks == 0 || mob.horizontalCollision || mob.getNavigation().isDone()) finishCharge();
            return true;
        }
        if (chargeCooldown == 0 && mob.onGround() && MutantCombatRules.canCharge(mob.distanceTo(target),
                target.getY() - mob.getY(), mob.getSensing().hasLineOfSight(target))) {
            windup = 10;
            mob.getNavigation().stop();
            mob.setRunning(false);
            return true;
        }
        return false;
    }

    private void finishCharge() {
        chargeTicks = 0;
        chargeCooldown = 70;
        recovery = 12;
        pathCooldown = 0;
        mob.getNavigation().stop();
        mob.setRunning(false);
    }

    private void pursue(LivingEntity target, double speed) {
        mob.setRunning(speed >= 1.25);
        mob.getNavigation().setSpeedModifier(speed);
        if (pathCooldown == 0) {
            mob.getNavigation().moveTo(target, speed);
            pathCooldown = 6 + mob.getRandom().nextInt(5);
        }
    }

    private double reachSqr(LivingEntity target) {
        double reach = (mob.getBbWidth() + target.getBbWidth()) * .5 + .6;
        return reach * reach;
    }
    private boolean strike(LivingEntity target) {
        if (attackCooldown > 0 || mob.distanceToSqr(target) > reachSqr(target)
                || !mob.getSensing().hasLineOfSight(target)) return false;
        attackCooldown = 20;
        return mob.doHurtTarget(target);
    }
}
