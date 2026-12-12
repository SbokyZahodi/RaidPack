package com.raidpack.ai.mutant;

import com.raidpack.ai.awareness.CombatPerception;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;
import java.util.List;

/** One movement owner throughout pursuit, attacks, pack approaches and escape. */
final class MutantCombatGoal extends Goal {
    private final MutantEntity mob;
    private final MutantPathDriver movement;
    private long attackReadyAt, slamReadyAt;
    private int chargeCooldown, windup, chargeTicks, recovery;
    private int retreatTicks, biteRecovery, packRefresh, hazardStandoffTicks;
    private Vec3 chargeDestination, escape;
    private List<MutantEntity> pack = List.of();
    private LivingEntity attackTarget;
    private Vec3 strikeOrigin, strikeDirection;
    private float strikeYaw;
    private boolean chargeImpact;

    MutantCombatGoal(MutantEntity mob) {
        this.mob = mob;
        movement = new MutantPathDriver(mob);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override public boolean canUse() { return mob.getTarget() != null; }
    @Override public boolean canContinueToUse() { return canUse() || mob.isAttacking(); }
    @Override public boolean requiresUpdateEveryTick() { return true; }
    @Override public void start() {
        mob.clearRestriction(); // The quest home bounds roaming, never a response to an attack.
        movement.reset();
        packRefresh = 0;
        hazardStandoffTicks = 0;
    }
    @Override public void stop() {
        mob.getNavigation().stop();
        mob.setRunning(false);
        mob.finishAttack();
        attackTarget = null;
        chargeImpact = false;
        movement.reset();
        windup = chargeTicks = recovery = retreatTicks = biteRecovery = hazardStandoffTicks = 0;
        chargeDestination = escape = null;
        pack = List.of();
    }

    @Override public void tick() {
        String kind = MutantContent.kind(mob.getType()).id();
        if (chargeCooldown > 0) chargeCooldown--;
        if (tickAttack(kind)) return;
        LivingEntity target = mob.getTarget();
        if (target == null) return;
        if (biteRecovery > 0) biteRecovery--;
        Vec3 destination = mob.pursuitPosition();
        mob.getLookControl().setLookAt(destination.x, destination.y + target.getBbHeight() * .6, destination.z, 30, 30);
        if (--packRefresh <= 0) {
            pack = mob.combatPack(target, 24);
            packRefresh = 20;
        }
        boolean targetInZone = mob.inAnomalyZone(target);
        if (targetInZone) {
            hazardStandoffTicks++;
            if (MutantCombatRules.shouldBreakHazardPursuit(hazardStandoffTicks, true, mob.underPressure())) {
                mob.disengageHazardTarget();
                if (mob.nearAnomalyZone(3)) {
                    mob.triggerAnomalyEscape(35);
                }
                return;
            }
        } else {
            hazardStandoffTicks = 0;
        }
        if ("flesh".equals(kind) && retreat(target)) return;
        if (!targetInZone && "boar".equals(kind) && charge(target)) return;
        if ("pseudogigant".equals(kind) && trySlam(target)) return;
        if (tryStrike(target, false)) return;
        if (targetInZone && mob.nearAnomalyZone(1)) {
            mob.getNavigation().stop();
            mob.setRunning(false);
            movement.reset();
            return;
        }
        if (!targetInZone && MutantCombatRules.canine(kind) && flank(target, destination)) return;
        pursue(target, pursueSpeed(kind));
    }

    private static double pursueSpeed(String kind) {
        return switch (kind) {
            case "cat" -> 1.75;
            case "dog", "krovosos" -> 1.70;
            case "pseudodog", "chimera" -> 1.68;
            case "flesh", "tushkan" -> 1.65;
            case "snork", "pseudogigant" -> 1.60;
            case "boar" -> 1.55;
            default -> 1.65;
        };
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
        if (escape == null || mob.position().distanceToSqr(escape) < 4 || mob.getNavigation().isDone()
                || mob.inAnomalyZone(escape.x, escape.z, 0)) {
            escape = pickSafeEscape(mob.pursuitPosition());
        }
        mob.setRunning(true);
        if (escape != null) movement.move(escape, 1.70, "escape");
        if (mob.getNavigation().isDone()) tryStrike(target, false);
        return true;
    }

    private Vec3 pickSafeEscape(Vec3 danger) {
        for (int attempt = 0; attempt < 6; attempt++) {
            Vec3 candidate = DefaultRandomPos.getPosAway(mob, 14, 5, danger);
            if (candidate != null && !mob.inAnomalyZone(candidate.x, candidate.z, 1)) {
                return candidate;
            }
        }
        return mob.nearAnomalyZone(1) ? mob.findSafeEscapePoint() : null;
    }

    private boolean flank(LivingEntity target, Vec3 destination) {
        if (pack.size() < 2 || mob.distanceToSqr(target) > 16 * 16
                || (biteRecovery == 0 && mob.distanceToSqr(target) <= 3.5 * 3.5)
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
            if (mob.inAnomalyZone(flank.x, flank.z, 0)) {
                double alt = Math.atan2(delta.z, delta.x) - side * .8;
                flank = destination.add(Math.cos(alt) * 4, 0, Math.sin(alt) * 4);
            }
        } else {
            // A curved approach converges onto bite range; every dog can attack.
            double offset = MutantCombatRules.approachOffset(distance);
            Vec3 tangent = new Vec3(-delta.z, 0, delta.x).normalize().scale(side * offset);
            flank = destination.add(tangent);
            if (mob.inAnomalyZone(flank.x, flank.z, 0)) {
                flank = destination.subtract(tangent);
            }
        }
        if (mob.inAnomalyZone(flank.x, flank.z, 0)) return false;
        mob.setRunning(true);
        double flankSpeed = biteRecovery > 0 ? 1.45
                : "pseudodog".equals(MutantContent.kind(mob.getType()).id()) ? 1.78 : 1.80;
        if (!movement.move(flank, flankSpeed, "pack")) pursue(target, pursueSpeed(MutantContent.kind(mob.getType()).id()));
        return true;
    }

    private boolean charge(LivingEntity target) {
        if (recovery > 0) {
            recovery--;
            pursue(target, .9);
            return true;
        }
        if (windup > 0) {
            pursue(target, .85);
            if (--windup == 0) {
                Vec3 raw = target.position().subtract(mob.position()).multiply(1, 0, 1);
                if (raw.lengthSqr() < 1.0E-6) { finishCharge(); return true; }
                Vec3 direction = raw.normalize();
                Vec3 dest = target.position().add(direction.scale(4));
                if (!MutantCombatRules.allowSpecialAdvance(mob.inAnomalyZone(target),
                        mob.laneCrossesAnomalyZone(mob.getX(), mob.getZ(), dest.x, dest.z, 0))) {
                    finishCharge();
                    return true;
                }
                chargeDestination = dest;
                chargeTicks = 28;
                mob.playSound(MutantContent.sound(mob.getType(), "attack"), 1.4F, .8F);
            }
            return true;
        }
        if (chargeTicks > 0) {
            if (tryStrike(target, true)) {
                finishCharge();
                return true;
            }
            Vec3 forward = chargeDestination.subtract(mob.position()).multiply(1, 0, 1);
            if (forward.lengthSqr() > 1.0E-4) {
                Vec3 ahead = mob.position().add(forward.normalize().scale(2.0));
                if (mob.inAnomalyZone(ahead.x, ahead.z, 0)) {
                    finishCharge();
                    return true;
                }
            }
            mob.setRunning(true);
            boolean moving = movement.move(chargeDestination, 2.20, "charge");
            if (--chargeTicks == 0 || mob.horizontalCollision || !moving
                    || mob.position().distanceToSqr(chargeDestination) < 2) finishCharge();
            return true;
        }
        if (chargeCooldown == 0 && mob.onGround() && MutantCombatRules.canCharge(mob.distanceTo(target),
                target.getY() - mob.getY(), CombatPerception.visible(mob, target))) {
            Vec3 raw = target.position().subtract(mob.position()).multiply(1, 0, 1);
            if (raw.lengthSqr() < 1.0E-6) return false;
            Vec3 dest = target.position().add(raw.normalize().scale(4));
            if (!MutantCombatRules.allowSpecialAdvance(mob.inAnomalyZone(target),
                    mob.laneCrossesAnomalyZone(mob.getX(), mob.getZ(), dest.x, dest.z, 0))) {
                return false;
            }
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
        double distSqr = mob.distanceToSqr(target);
        boolean visible = CombatPerception.visible(mob, target);
        double stopDist = reach(target) * .85;
        if (distSqr <= stopDist * stopDist && visible) {
            mob.getNavigation().stop();
            mob.setRunning(false);
            movement.reset();
            return;
        }
        mob.setRunning(speed >= 1.15);
        // Close visible pursuit steers directly every tick instead of trailing a 6-tick grid path.
        if (visible && distSqr <= 3.5 * 3.5 && Math.abs(target.getY() - mob.getY()) <= 1.0
                && !mob.horizontalCollision
                && !mob.laneCrossesAnomalyZone(mob.getX(), mob.getZ(), target.getX(), target.getZ(), 0)) {
            Vec3 toTarget = target.position().subtract(mob.position()).multiply(1, 0, 1);
            Vec3 aim = toTarget.lengthSqr() > 1.0E-4
                    ? target.position().add(toTarget.normalize().scale(.5))
                    : target.position();
            if (!mob.inAnomalyZone(aim.x, aim.z, 0)) {
                mob.getNavigation().stop();
                mob.getMoveControl().setWantedPosition(aim.x, target.getY(), aim.z, speed);
                return;
            }
        }
        movement.move(mob.pursuitPosition(), speed, "pursue");
    }

    private double reach(LivingEntity target) {
        return (mob.getBbWidth() + target.getBbWidth()) * .5 + .6;
    }

    private double reachSqr(LivingEntity target) {
        double reach = reach(target);
        return reach * reach;
    }
    private boolean tryStrike(LivingEntity target, boolean charging) {
        if (mob.level().getGameTime() < attackReadyAt
                || !mob.onGround() && !mob.isInWater() || !canReach(target)) return false;
        beginAttack(MutantAttack.MELEE, target, charging);
        return true;
    }

    private boolean trySlam(LivingEntity target) {
        long now = mob.level().getGameTime();
        if (now < slamReadyAt || now < attackReadyAt || !mob.onGround() || !target.isAlive()
                || mob.distanceToSqr(target) > 7 * 7 || !CombatPerception.visible(mob, target)) return false;
        slamReadyAt = now + 160;
        beginAttack(MutantAttack.SLAM, target, false);
        return true;
    }

    private void beginAttack(MutantAttack attack, LivingEntity target, boolean charging) {
        long now = mob.level().getGameTime();
        attackReadyAt = attack.timing(MutantContent.kind(mob.getType()).id()).readyAt(now);
        attackTarget = target;
        chargeImpact = charging;
        mob.getNavigation().stop();
        movement.reset();
        mob.setRunning(false);
        mob.startAttack(attack, now);
        if (attack == MutantAttack.MELEE) {
            strikeOrigin = mob.position();
            Vec3 heading = target.position().subtract(strikeOrigin).multiply(1, 0, 1);
            strikeYaw = heading.lengthSqr() > 1.0E-6 ? yawTo(target) : mob.getYRot();
            strikeDirection = Vec3.directionFromRotation(0, strikeYaw);
            prepareStrike(target);
        } else {
            face(target);
        }
    }

    private boolean tickAttack(String kind) {
        MutantAttack attack = mob.activeAttack();
        if (attack == null) return false;
        var timing = attack.timing(kind);
        long elapsed = mob.attackAge();
        if (elapsed >= timing.durationTicks()) {
            attackTarget = null;
            mob.finishAttack();
            return false;
        }
        LivingEntity target = attackTarget;
        if (target != null) {
            if (elapsed >= timing.impactTick()) {
                attackTarget = null; // Swings connect at most once, including misses and blocked hits.
                mob.setAttackAdvance(Vec3.ZERO);
                if (attack == MutantAttack.SLAM) mob.performSlam();
                else impact(target, kind);
            } else if (attack == MutantAttack.MELEE) {
                prepareStrike(target);
            } else if (target.isAlive() && target.level() == mob.level()) {
                face(target);
            }
        }
        return true;
    }

    private void impact(LivingEntity target, String kind) {
        mob.playSound(MutantContent.sound(mob.getType(), "attack"), 1, 1);
        if (!canReach(target) || !inStrikeArc(target.position().subtract(mob.position()))
                || !mob.doHurtTarget(target)) return;
        if (chargeImpact) target.knockback(1.1, mob.getX() - target.getX(), mob.getZ() - target.getZ());
        if (MutantCombatRules.canine(kind)) biteRecovery = MutantAttack.RECOVERY_TICKS;
    }

    private void prepareStrike(LivingEntity target) {
        mob.setYRot(Mth.approachDegrees(mob.getYRot(), strikeYaw, 30F));
        Vec3 gap = target.position().subtract(mob.position());
        double advance = 0;
        if (mob.onGround() && target.isAlive() && target.level() == mob.level()
                && Math.abs(gap.y) <= 1 && inStrikeArc(gap)) {
            double travelled = mob.position().subtract(strikeOrigin).dot(strikeDirection);
            advance = MutantCombatRules.meleeAdvance(gap.dot(strikeDirection), travelled, reach(target),
                    mob.getAttributeValue(Attributes.MOVEMENT_SPEED));
            if (advance > 0 && !CombatPerception.visible(mob, target)) advance = 0;
            if (advance > 0 && !MutantCombatRules.allowMeleeStep(mob.inAnomalyZone(
                    mob.getX() + strikeDirection.x * (advance + 0.5),
                    mob.getZ() + strikeDirection.z * (advance + 0.5), 0))) {
                advance = 0;
            }
        }
        mob.setAttackAdvance(strikeDirection.scale(advance));
    }

    private boolean inStrikeArc(Vec3 gap) {
        return MutantCombatRules.inMeleeArc(gap.dot(strikeDirection), gap.horizontalDistanceSqr());
    }

    private boolean canReach(LivingEntity target) {
        return target.isAlive() && mob.canAttack(target) && mob.distanceToSqr(target) <= reachSqr(target)
                && CombatPerception.visible(mob, target);
    }

    private void face(LivingEntity target) {
        if (mob.getX() != target.getX() || mob.getZ() != target.getZ()) {
            mob.setYRot(Mth.approachDegrees(mob.getYRot(), yawTo(target), 30F));
        }
    }

    private float yawTo(LivingEntity target) {
        return (float) Math.toDegrees(Math.atan2(target.getZ() - mob.getZ(), target.getX() - mob.getX())) - 90F;
    }
}
