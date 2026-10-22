package com.example.examplemod.ai.mutant;

import com.example.examplemod.ai.awareness.CombatPerception;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;
import java.util.List;

/** One movement owner throughout pursuit, attacks, pack approaches and escape. */
final class MutantCombatGoal extends Goal {
    private final MutantEntity mob;
    private final MutantPathDriver movement;
    private int attackCooldown, chargeCooldown, windup, chargeTicks, recovery;
    private int retreatTicks, biteRecovery, packRefresh;
    private Vec3 chargeDestination, escape;
    private List<MutantEntity> pack = List.of();

    MutantCombatGoal(MutantEntity mob) {
        this.mob = mob;
        movement = new MutantPathDriver(mob);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override public boolean canUse() { return mob.getTarget() != null; }
    @Override public boolean canContinueToUse() { return canUse(); }
    @Override public boolean requiresUpdateEveryTick() { return true; }
    @Override public void start() {
        mob.clearRestriction(); // The quest home bounds roaming, never a response to an attack.
        movement.reset();
        packRefresh = 0;
    }
    @Override public void stop() {
        mob.getNavigation().stop();
        mob.setRunning(false);
        movement.reset();
        windup = chargeTicks = recovery = retreatTicks = biteRecovery = 0;
        chargeDestination = escape = null;
        pack = List.of();
    }

    @Override public void tick() {
        LivingEntity target = mob.getTarget();
        if (target == null) return;
        if (attackCooldown > 0) attackCooldown--;
        if (chargeCooldown > 0) chargeCooldown--;
        if (biteRecovery > 0) biteRecovery--;
        Vec3 destination = mob.pursuitPosition();
        mob.getLookControl().setLookAt(destination.x, destination.y + target.getBbHeight() * .6, destination.z, 30, 30);
        String kind = MutantContent.kind(mob.getType()).id();
        if (--packRefresh <= 0) {
            pack = mob.combatPack(target, 24);
            packRefresh = 20;
        }
        if ("flesh".equals(kind) && retreat(target)) return;
        if ("boar".equals(kind) && charge(target)) return;
        boolean hit = strike(target);
        if (hit && MutantCombatRules.canine(kind)) biteRecovery = 16;
        if (MutantCombatRules.canine(kind) && flank(target, destination)) return;
        pursue(target, "pseudogigant".equals(kind) ? 1.25 : 1.5);
    }

    private boolean retreat(LivingEntity target) {
        int support = (int) pack.stream().filter(kin -> kin.getHealth() / kin.getMaxHealth() >= .35F).count();
        if (MutantCombatRules.fleshFlees(mob.getHealth() / mob.getMaxHealth(), support, mob.underPressure())) {
            if (retreatTicks == 0) {
                mob.getNavigation().stop();
                movement.reset();
            }
            retreatTicks = 100;
        } else if (retreatTicks > 0) retreatTicks--;
        if (retreatTicks == 0) { escape = null; return false; }
        if (escape == null || mob.position().distanceToSqr(escape) < 4 || mob.getNavigation().isDone())
            escape = DefaultRandomPos.getPosAway(mob, 14, 5, mob.pursuitPosition());
        mob.setRunning(true);
        if (escape != null) movement.move(escape, 1.7, "escape");
        if (mob.getNavigation().isDone()) strike(target);
        return true;
    }

    private boolean flank(LivingEntity target, Vec3 destination) {
        if (pack.size() < 2 || mob.distanceToSqr(target) > 16 * 16
                || Math.abs(target.getY() - mob.getY()) > 1 || !CombatPerception.visible(mob, target)) return false;
        int slot = Math.max(0, pack.indexOf(mob));
        Vec3 delta = mob.position().subtract(destination).multiply(1, 0, 1);
        double distance = delta.length();
        double side = slot % 2 == 0 ? 1 : -1;
        Vec3 flank;
        if (biteRecovery > 0) {
            // Recover on the move, leading the orbit instead of standing on a slot.
            double angle = Math.atan2(delta.z, delta.x) + side * .8;
            flank = destination.add(Math.cos(angle) * 4, 0, Math.sin(angle) * 4);
        } else {
            // A curved approach converges onto bite range; every dog can attack.
            double offset = MutantCombatRules.approachOffset(distance);
            Vec3 tangent = new Vec3(-delta.z, 0, delta.x).normalize().scale(side * offset);
            flank = destination.add(tangent);
        }
        mob.setRunning(true);
        if (!movement.move(flank, biteRecovery > 0 ? 1.4 : 1.7, "pack")) pursue(target, 1.5);
        return true;
    }

    private boolean charge(LivingEntity target) {
        if (recovery > 0) {
            recovery--;
            pursue(target, .9);
            strike(target);
            return true;
        }
        if (windup > 0) {
            pursue(target, .85);
            if (--windup == 0) {
                Vec3 direction = target.position().subtract(mob.position()).multiply(1, 0, 1).normalize();
                chargeDestination = target.position().add(direction.scale(4));
                chargeTicks = 28;
                mob.playSound(MutantContent.sound(mob.getType(), "attack"), 1.4F, .8F);
            }
            return true;
        }
        if (chargeTicks > 0) {
            mob.setRunning(true);
            boolean moving = movement.move(chargeDestination, 2.15, "charge");
            if (strike(target)) {
                target.knockback(1.1, mob.getX() - target.getX(), mob.getZ() - target.getZ());
                finishCharge();
            } else if (--chargeTicks == 0 || mob.horizontalCollision || !moving
                    || mob.position().distanceToSqr(chargeDestination) < 2) finishCharge();
            return true;
        }
        if (chargeCooldown == 0 && mob.onGround() && MutantCombatRules.canCharge(mob.distanceTo(target),
                target.getY() - mob.getY(), CombatPerception.visible(mob, target))) {
            windup = 8;
            pursue(target, .85);
            return true;
        }
        return false;
    }

    private void finishCharge() {
        chargeTicks = 0;
        chargeCooldown = 70;
        recovery = 12;
        movement.reset();
    }

    private void pursue(LivingEntity target, double speed) {
        if (mob.distanceToSqr(target) < reachSqr(target) * .65 && CombatPerception.visible(mob, target)) {
            mob.getNavigation().stop();
            mob.setRunning(false);
            movement.reset();
            return;
        }
        mob.setRunning(speed >= 1.25);
        movement.move(mob.pursuitPosition(), speed, "pursue");
    }

    private double reachSqr(LivingEntity target) {
        double reach = (mob.getBbWidth() + target.getBbWidth()) * .5 + .6;
        return reach * reach;
    }
    private boolean strike(LivingEntity target) {
        if (attackCooldown > 0 || mob.distanceToSqr(target) > reachSqr(target)
                || !CombatPerception.visible(mob, target)) return false;
        attackCooldown = 20;
        return mob.doHurtTarget(target);
    }
}
