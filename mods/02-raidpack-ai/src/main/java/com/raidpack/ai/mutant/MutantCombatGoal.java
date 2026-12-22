package com.raidpack.ai.mutant;

import com.raidpack.ai.awareness.CombatPerception;
import com.raidpack.ai.compat.tacznpcs.TaczSimulationAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

/** One movement owner throughout pursuit, attacks, pack approaches and escape. */
final class MutantCombatGoal extends Goal {
    private final MutantEntity mob;
    private final MutantPathDriver movement;
    private long attackReadyAt, slamReadyAt;
    private int chargeCooldown, windup, chargeTicks, recovery;
    private int retreatTicks, biteRecovery, packRefresh, hazardStandoffTicks, lostSpotTicks;
    private Vec3 chargeDestination, escape;
    private List<MutantEntity> pack = List.of();
    private LivingEntity attackTarget;
    private Vec3 strikeOrigin, strikeDirection;
    private float strikeYaw;
    private boolean chargeImpact;
    private boolean attackSoundPlayed, attackConnected;
    private UUID trackedTargetId;
    private Vec3 trackedTargetPos;
    private double targetVx, targetVz;
    private BloodsuckerRules.Phase bsPhase = BloodsuckerRules.Phase.STALK;
    private int bsFlankSide = 1;
    private int bsPhaseTicks;
    private Vec3 bsDisengageTarget;
    private boolean bsPendingDisengage;
    private int bsConsecutiveMisses;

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
        lostSpotTicks = 0;
        bsPhase = BloodsuckerRules.Phase.STALK;
        bsFlankSide = (mob.getUUID().hashCode() & 1) == 0 ? 1 : -1;
        bsPhaseTicks = 0;
        bsDisengageTarget = null;
        bsPendingDisengage = false;
        bsConsecutiveMisses = 0;
        attackSoundPlayed = attackConnected = false;
        trackedTargetId = null;
        trackedTargetPos = null;
        targetVx = targetVz = 0.0D;
        mob.setTrackedTargetVelocity(0.0D, 0.0D);
    }
    @Override public void stop() {
        mob.getNavigation().stop();
        mob.setRunning(false);
        mob.finishAttack();
        if (mob.isBloodsucker() && mob.cloakState() != BloodsuckerRules.CLOAK_VISIBLE) {
            mob.revealBloodsucker(BloodsuckerRules.CLOAK_VISIBLE, 0);
        }
        attackTarget = null;
        chargeImpact = false;
        attackSoundPlayed = attackConnected = false;
        trackedTargetId = null;
        trackedTargetPos = null;
        targetVx = targetVz = 0.0D;
        mob.setTrackedTargetVelocity(0.0D, 0.0D);
        movement.reset();
        windup = chargeTicks = recovery = retreatTicks = biteRecovery = hazardStandoffTicks = lostSpotTicks = 0;
        chargeDestination = escape = null;
        bsPhase = BloodsuckerRules.Phase.STALK;
        bsPhaseTicks = 0;
        bsDisengageTarget = null;
        bsPendingDisengage = false;
        bsConsecutiveMisses = 0;
        pack = List.of();
    }

    @Override public void tick() {
        String kind = MutantContent.kind(mob.getType()).id();
        if (chargeCooldown > 0) chargeCooldown--;
        LivingEntity target = mob.getTarget();
        updateTargetVelocity(target);
        if (tickAttack(kind)) return;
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
            cancelCharge();
            if ("krovosos".equals(kind)) {
                bsDisengageTarget = null;
                bsPendingDisengage = false;
                if (mob.isCloaked() && mob.nearAnomalyZone(2)) {
                    mob.revealBloodsucker(BloodsuckerRules.CLOAK_VISIBLE, BloodsuckerRules.FATIGUE_COOLDOWN_TICKS);
                }
            }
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
        if (!targetInZone && tryLungeImpact(target, kind)) return;
        if (!targetInZone && "boar".equals(kind) && charge(target)) return;
        if ("pseudogigant".equals(kind) && trySlam(target)) return;
        if (!targetInZone && "krovosos".equals(kind) && bloodsucker(target, destination)) return;
        if (tryStrike(target, false)) return;
        if (targetInZone && mob.nearAnomalyZone(1)) {
            mob.getNavigation().stop();
            mob.setRunning(false);
            movement.reset();
            return;
        }
        if (!targetInZone && MutantCombatRules.canPackFlank(kind)
                && flank(target, destination, "tushkan".equals(kind))) return;
        pursue(target, pursueSpeed(kind));
    }

    /** Tracks actual server-side displacement of the visible target (ServerPlayer.deltaMovement is unreliable). */
    private void updateTargetVelocity(LivingEntity target) {
        if (target == null || !target.isAlive() || target.level() != mob.level()
                || !CombatPerception.visible(mob, target)) {
            targetVx *= 0.60D;
            targetVz *= 0.60D;
            if (targetVx * targetVx + targetVz * targetVz < 1.0E-5D) {
                targetVx = 0.0D;
                targetVz = 0.0D;
            }
            trackedTargetPos = null;
            mob.setTrackedTargetVelocity(targetVx, targetVz);
            return;
        }
        Vec3 pos = target.position();
        if (target.getUUID().equals(trackedTargetId) && trackedTargetPos != null) {
            double rawVx = pos.x - trackedTargetPos.x;
            double rawVz = pos.z - trackedTargetPos.z;
            if (rawVx * rawVx + rawVz * rawVz > 0.65D * 0.65D) {
                targetVx = 0.0D;
                targetVz = 0.0D;
            } else {
                targetVx = targetVx * 0.55D + rawVx * 0.45D;
                targetVz = targetVz * 0.55D + rawVz * 0.45D;
            }
        } else {
            trackedTargetId = target.getUUID();
            targetVx = 0.0D;
            targetVz = 0.0D;
        }
        trackedTargetPos = pos;
        mob.setTrackedTargetVelocity(targetVx, targetVz);
    }

    private static double pursueSpeed(String kind) {
        return switch (kind) {
            case "krovosos" -> 1.80;
            case "cat" -> 1.75;
            case "dog" -> 1.70;
            case "pseudodog", "chimera" -> 1.68;
            case "flesh", "tushkan" -> 1.65;
            case "snork" -> 1.60;
            case "boar" -> 1.55;
            case "pseudogigant" -> 1.30;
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

    /**
     * Bloodsucker predator loop: optical-camouflage flanking around the target's blind spot,
     * rapid materialization ambush lunge, hit-and-run diagonal breakaway with side-swap,
     * and evasive counterplay when gunfire shatters active camouflage.
     */
    private boolean bloodsucker(LivingEntity target, Vec3 destination) {
        boolean visible = CombatPerception.visible(mob, target);
        // Never leak the live distance of an occluded target behind walls.
        double dist = visible ? mob.distanceTo(target) : mob.position().distanceTo(destination);
        Vec3 look = target.getLookAngle();
        double frontDot = BloodsuckerRules.targetFrontDot(
                destination.x, destination.z, look.x, look.z, mob.getX(), mob.getZ());

        // Gunfire breaking the cloak immediately shifts out of stealth stalking.
        if (mob.cloakState() == BloodsuckerRules.CLOAK_DISRUPTED && mob.vanishCooldown() > 0
                && bsPhase == BloodsuckerRules.Phase.STALK) {
            bsPhase = BloodsuckerRules.Phase.EXPOSED;
            bsPhaseTicks = 0;
        }

        // After finishing a melee strike (or absorbing heavy burst fire while exposed), dart laterally away.
        boolean burstBreak = bsPhase != BloodsuckerRules.Phase.DISENGAGE && !mob.isCloaked()
                && mob.consumeBurstDamage(BloodsuckerRules.BURST_DISENGAGE_DAMAGE);
        if (bsPendingDisengage || burstBreak) {
            bsPendingDisengage = false;
            bsFlankSide = -bsFlankSide;
            Vec3 breakaway = pickBloodsuckerDisengage(destination, look);
            if (breakaway != null) {
                bsDisengageTarget = breakaway;
                bsPhase = BloodsuckerRules.Phase.DISENGAGE;
                bsPhaseTicks = 0;
                movement.reset();
            } else {
                // Cornered in a dead-end room: keep pressing instead of hugging a wall.
                bsPhase = BloodsuckerRules.Phase.EXPOSED;
                bsPhaseTicks = 0;
            }
        }

        if (bsPhase == BloodsuckerRules.Phase.DISENGAGE) {
            bsPhaseTicks++;
            if (bsPhaseTicks >= 5 && mob.canEnterBloodsuckerCloak(dist, visible, false)) {
                mob.enterBloodsuckerCloak();
            }
            boolean reached = bsDisengageTarget == null
                    || mob.position().distanceToSqr(bsDisengageTarget) < 3.0D;
            boolean blocked = bsPhaseTicks > 6 && mob.horizontalCollision;
            boolean done = bsPhaseTicks >= BloodsuckerRules.DISENGAGE_MAX_TICKS
                    || (bsPhaseTicks >= BloodsuckerRules.DISENGAGE_MIN_TICKS
                            && (mob.isCloaked() || dist >= 8.0D))
                    || reached || blocked;
            if (!done) {
                mob.setRunning(true);
                boolean moving = movement.move(bsDisengageTarget, BloodsuckerRules.DISENGAGE_SPEED, "bs_disengage");
                if (moving || bsPhaseTicks <= 6) {
                    return true;
                }
            }
            bsDisengageTarget = null;
            bsPhaseTicks = 0;
            if (blocked && dist <= 3.6D && visible && tryStrike(target, false)) {
                return true;
            }
            bsPhase = mob.isCloaked() || mob.vanishCooldown() == 0
                    ? BloodsuckerRules.Phase.STALK : BloodsuckerRules.Phase.EXPOSED;
        }

        if (bsPhase == BloodsuckerRules.Phase.AMBUSH) {
            bsPhaseTicks++;
            if (tryStrike(target, false)) return true;
            if (bsPhaseTicks > BloodsuckerRules.AMBUSH_TIMEOUT_TICKS
                    || (!visible && bsPhaseTicks > 24)
                    || dist > 8.5D) {
                bsPhase = mob.vanishCooldown() == 0 ? BloodsuckerRules.Phase.STALK : BloodsuckerRules.Phase.EXPOSED;
                bsPhaseTicks = 0;
            } else {
                pursue(target, BloodsuckerRules.AMBUSH_LUNGE_SPEED);
                return true;
            }
        }

        if (bsPhase == BloodsuckerRules.Phase.STALK) {
            if (!mob.isCloaked()) {
                if (mob.canEnterBloodsuckerCloak(dist, visible, false)) {
                    mob.enterBloodsuckerCloak();
                } else if (mob.vanishCooldown() > 0) {
                    bsPhase = BloodsuckerRules.Phase.EXPOSED;
                    bsPhaseTicks = 0;
                }
            }
            if (mob.isCloaked() && BloodsuckerRules.shouldAmbushReveal(dist, visible, frontDot)) {
                mob.revealBloodsucker(BloodsuckerRules.CLOAK_AMBUSH, BloodsuckerRules.AMBUSH_COOLDOWN_TICKS);
                bsPhase = BloodsuckerRules.Phase.AMBUSH;
                bsPhaseTicks = 0;
                if (tryStrike(target, false)) return true;
                pursue(target, BloodsuckerRules.AMBUSH_LUNGE_SPEED);
                return true;
            }
            if (!mob.isCloaked() && tryStrike(target, false)) return true;

            int side = bsFlankSide;
            boolean kinPressingClose = false;
            List<MutantEntity> alivePack = pack.stream().filter(kin -> kin.isAlive() && !kin.isRemoved()).toList();
            if (alivePack.size() >= 2) {
                int slot = Math.max(0, alivePack.indexOf(mob));
                int packParity = (alivePack.get(0).getUUID().hashCode() & 1) == 0 ? 1 : -1;
                side = BloodsuckerRules.packFlankSide(slot, alivePack.size(), bsFlankSide, packParity);
                for (MutantEntity kin : alivePack) {
                    if (kin != mob && !kin.isCloaked() && kin.distanceToSqr(target) <= 5.5D * 5.5D) {
                        kinPressingClose = true;
                        break;
                    }
                }
            }
            double speed = frontDot < -0.25D && !kinPressingClose
                    ? BloodsuckerRules.STALK_REAR_SPEED : BloodsuckerRules.STALK_FLANK_SPEED;
            if (visible && Math.abs(target.getY() - mob.getY()) <= 2.5D) {
                Vec3 flank = validBloodsuckerPoint(BloodsuckerRules.flankWaypoint(
                        mob.getX(), mob.getZ(), destination.x, destination.z,
                        look.x, look.z, side, kinPressingClose), destination.y);
                if (flank == null) {
                    flank = validBloodsuckerPoint(BloodsuckerRules.flankWaypoint(
                            mob.getX(), mob.getZ(), destination.x, destination.z,
                            look.x, look.z, -side, kinPressingClose), destination.y);
                }
                if (flank != null && flank.distanceToSqr(destination) > 1.25D) {
                    mob.setRunning(true);
                    if (movement.move(flank, speed, "bs_flank")) return true;
                }
            }
            pursue(target, speed);
            return true;
        }

        // Phase.EXPOSED: disrupted by gunfire or waiting on cloak cooldown.
        bsPhaseTicks++;
        if (mob.canEnterBloodsuckerCloak(dist, visible, false)) {
            mob.enterBloodsuckerCloak();
            bsPhase = BloodsuckerRules.Phase.STALK;
            bsPhaseTicks = 0;
            pursue(target, BloodsuckerRules.STALK_FLANK_SPEED);
            return true;
        }
        if (tryStrike(target, false)) return true;
        if (!BloodsuckerRules.shouldCounterRush(dist, mob.getHealth() / mob.getMaxHealth())
                && visible && Math.abs(target.getY() - mob.getY()) <= 2.0D) {
            Vec3 weave = validBloodsuckerPoint(BloodsuckerRules.evadeWeaveWaypoint(
                    mob.getX(), mob.getZ(), destination.x, destination.z,
                    mob.level().getGameTime(), mob.getId()), destination.y);
            if (weave != null) {
                mob.setRunning(true);
                if (movement.move(weave, BloodsuckerRules.EXPOSED_RUSH_SPEED, "bs_weave")) return true;
            }
        }
        pursue(target, BloodsuckerRules.EXPOSED_RUSH_SPEED);
        return true;
    }

    private Vec3 pickBloodsuckerDisengage(Vec3 destination, Vec3 targetLook) {
        for (int candidateSide : new int[]{bsFlankSide, -bsFlankSide}) {
            Vec3 candidate = validBloodsuckerPoint(BloodsuckerRules.disengageWaypoint(
                    mob.getX(), mob.getZ(), destination.x, destination.z,
                    targetLook.x, targetLook.z, candidateSide), mob.getY());
            if (candidate != null) return candidate;
        }
        Vec3 fallback = pickSafeEscape(destination);
        if (fallback != null && mob.withinTerritory(fallback.x, fallback.y, fallback.z)) {
            return fallback;
        }
        return null;
    }

    private Vec3 validBloodsuckerPoint(BloodsuckerRules.Point2D point, double refY) {
        if (point == null) return null;
        Vec3 resolved = snapWalkable(point.x(), refY, point.z());
        if (resolved == null) return null;
        if (Math.abs(resolved.y - refY) > 4.0D) return null;
        if (mob.inAnomalyZone(resolved.x, resolved.y, resolved.z, 0)) return null;
        if (!mob.withinTerritory(resolved.x, resolved.y, resolved.z)) return null;
        return resolved;
    }

    private Vec3 snapWalkable(double x, double refY, double z) {
        if (!(mob.level() instanceof ServerLevel server)) return new Vec3(x, refY, z);
        var ground = TaczSimulationAdapter.findWalkableGround(server, mob, x, refY, z);
        return ground != null ? new Vec3(ground.x(), ground.y(), ground.z()) : null;
    }

    private Vec3 pickSafeEscape(Vec3 danger) {
        for (int attempt = 0; attempt < 6; attempt++) {
            Vec3 candidate = DefaultRandomPos.getPosAway(mob, 14, 5, danger);
            if (candidate != null && !mob.inAnomalyZone(candidate.x, candidate.y, candidate.z, 1)) {
                return candidate;
            }
        }
        return mob.nearAnomalyZone(1) ? mob.findSafeEscapePoint() : null;
    }

    private boolean flank(LivingEntity target, Vec3 destination, boolean swarm) {
        List<MutantEntity> alivePack = pack.stream().filter(kin -> kin.isAlive() && !kin.isRemoved()).toList();
        double minClose = swarm ? 2.0D : 2.3D;
        if (alivePack.size() < 2 || mob.distanceToSqr(target) > 16 * 16
                || (biteRecovery == 0 && mob.distanceToSqr(target) <= minClose * minClose)
                || Math.abs(target.getY() - mob.getY()) > 2.5 || !CombatPerception.visible(mob, target)) return false;
        // Closest pack member intercepts directly while wingmen cut off the prey's strafe lane.
        MutantEntity lead = alivePack.get(0);
        double leadDistSqr = lead.distanceToSqr(target);
        for (int i = 1; i < alivePack.size(); i++) {
            MutantEntity candidate = alivePack.get(i);
            double d = candidate.distanceToSqr(target);
            if (d + 0.5D < leadDistSqr) {
                lead = candidate;
                leadDistSqr = d;
            }
        }
        int slot;
        if (lead == mob) {
            slot = 0;
        } else {
            int rawIndex = Math.max(0, alivePack.indexOf(mob));
            int leadIndex = Math.max(0, alivePack.indexOf(lead));
            slot = rawIndex < leadIndex ? rawIndex + 1 : rawIndex;
        }
        Vec3 delta = mob.position().subtract(destination).multiply(1, 0, 1);
        double side = (slot & 1) == 1 ? 1.0D : -1.0D;
        Vec3 flank;
        if (!swarm && biteRecovery > 0) {
            // Recover on the move, leading the orbit instead of standing on a slot.
            double angle = Math.atan2(delta.z, delta.x) + side * .8;
            flank = validFlankPoint(destination.x + Math.cos(angle) * 3.8, destination.y, destination.z + Math.sin(angle) * 3.8);
            if (flank == null) {
                double alt = Math.atan2(delta.z, delta.x) - side * .8;
                flank = validFlankPoint(destination.x + Math.cos(alt) * 3.8, destination.y, destination.z + Math.sin(alt) * 3.8);
            }
        } else {
            if (slot == 0) return false;
            MutantCombatRules.Point2D cutoff = MutantCombatRules.packCutoffPoint(
                    mob.getX(), mob.getZ(), destination.x, destination.z, targetVx, targetVz, slot, swarm);
            if (cutoff == null) return false;
            flank = validFlankPoint(cutoff.x(), destination.y, cutoff.z());
            if (flank == null) {
                MutantCombatRules.Point2D mirror = MutantCombatRules.packCutoffPoint(
                        mob.getX(), mob.getZ(), destination.x, destination.z, targetVx, targetVz, slot + 1, swarm);
                if (mirror != null) flank = validFlankPoint(mirror.x(), destination.y, mirror.z());
            }
        }
        if (flank == null) return false;
        mob.setRunning(true);
        String kind = MutantContent.kind(mob.getType()).id();
        double flankSpeed = (!swarm && biteRecovery > 0) ? 1.48
                : swarm ? 1.70
                : switch (kind) {
                    case "dog" -> 1.80;
                    case "pseudodog" -> 1.78;
                    case "cat" -> 1.82;
                    case "snork" -> 1.68;
                    default -> pursueSpeed(kind) + 0.08;
                };
        double flankDistSqr = mob.position().distanceToSqr(flank);
        if (flankDistSqr <= 7.5D * 7.5D && Math.abs(flank.y - mob.getY()) <= 1.25D
                && !mob.horizontalCollision && clearDirectLane(flank)) {
            mob.getNavigation().stop();
            mob.getMoveControl().setWantedPosition(flank.x, flank.y, flank.z, flankSpeed);
            return true;
        }
        if (!movement.move(flank, flankSpeed, "pack")) pursue(target, pursueSpeed(kind));
        return true;
    }

    private Vec3 validFlankPoint(double x, double refY, double z) {
        Vec3 snapped = snapWalkable(x, refY, z);
        if (snapped == null || Math.abs(snapped.y - refY) > 4.0D) return null;
        if (mob.inAnomalyZone(snapped.x, snapped.y, snapped.z, 0)) return null;
        if (!mob.withinTerritory(snapped.x, snapped.y, snapped.z)) return null;
        return snapped;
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
                if (!CombatPerception.visible(mob, target)) {
                    finishCharge();
                    return true;
                }
                double chargeSpeed = MutantCombatRules.expectedRunSpeedPerTick("boar", 2.20D);
                MutantCombatRules.Point2D lead = MutantCombatRules.interceptPoint(
                        mob.getX(), mob.getZ(), target.getX(), target.getZ(), targetVx, targetVz, chargeSpeed, 8.0D, 0.35D);
                Vec3 raw = new Vec3(lead.x() - mob.getX(), 0.0D, lead.z() - mob.getZ());
                if (raw.lengthSqr() < 1.0E-6) { finishCharge(); return true; }
                Vec3 direction = raw.normalize();
                Vec3 dest = resolveChargeDestination(target, direction);
                if (dest == null || !MutantCombatRules.allowSpecialAdvance(mob.inAnomalyZone(target),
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
        if (!mob.isAttacking() && chargeCooldown == 0 && mob.onGround()
                && MutantCombatRules.canCharge(mob.distanceTo(target),
                        target.getY() - mob.getY(), CombatPerception.visible(mob, target))) {
            Vec3 raw = target.position().subtract(mob.position()).multiply(1, 0, 1);
            if (raw.lengthSqr() < 1.0E-6) return false;
            Vec3 dest = resolveChargeDestination(target, raw.normalize());
            if (dest == null || !MutantCombatRules.allowSpecialAdvance(mob.inAnomalyZone(target),
                    mob.laneCrossesAnomalyZone(mob.getX(), mob.getZ(), dest.x, dest.z, 0))) {
                return false;
            }
            windup = 8;
            // Audible low grunt at windup start telegraphs the upcoming charge.
            mob.playSound(MutantContent.sound(mob.getType(), "idle"), 1.2F, 0.68F);
            pursue(target, .85);
            return true;
        }
        return false;
    }

    /** Snaps charge overshoot onto real ground so a tree/wall behind the prey does not abort the charge. */
    private Vec3 resolveChargeDestination(LivingEntity target, Vec3 direction) {
        for (double overshoot : new double[]{4.0D, 2.0D, 0.0D}) {
            Vec3 raw = target.position().add(direction.scale(overshoot));
            Vec3 snapped = snapWalkable(raw.x, target.getY(), raw.z);
            if (snapped == null || Math.abs(snapped.y - target.getY()) > 3.0D) continue;
            if (mob.inAnomalyZone(snapped.x, snapped.y, snapped.z, 0)) continue;
            if (!mob.withinTerritory(snapped.x, snapped.y, snapped.z)) continue;
            return snapped;
        }
        return null;
    }

    private void cancelCharge() {
        windup = 0;
        chargeTicks = 0;
        recovery = 0;
        chargeDestination = null;
    }

    private void finishCharge() {
        chargeTicks = 0;
        chargeCooldown = 70;
        recovery = 12;
        movement.reset();
    }

    private void pursue(LivingEntity target, double speed) {
        boolean visible = CombatPerception.visible(mob, target);
        if (visible) {
            lostSpotTicks = 0;
            String kind = MutantContent.kind(mob.getType()).id();
            double stopDist = MutantCombatRules.meleeTriggerReach(kind, mob.getBbWidth(), target.getBbWidth(), false) * 0.72D;
            double horizSqr = horizontalDistSqr(target);
            double targetSpeed = Math.hypot(targetVx, targetVz);
            if (MutantCombatRules.withinMeleeReach(horizSqr, stopDist,
                    mob.getBoundingBox().minY, mob.getBoundingBox().maxY,
                    target.getBoundingBox().minY, target.getBoundingBox().maxY)) {
                face(target);
                if (targetSpeed < 0.04D) {
                    mob.getNavigation().stop();
                    mob.setRunning(false);
                    movement.reset();
                    return;
                }
                // Prey is still strafing/moving while attack is on cooldown: shadow its motion instead of freezing.
                Vec3 shadow = new Vec3(target.getX() + targetVx * 3.0D, target.getY(), target.getZ() + targetVz * 3.0D);
                if (!mob.inAnomalyZone(shadow.x, shadow.y, shadow.z, 0)
                        && mob.withinTerritory(shadow.x, shadow.y, shadow.z)) {
                    mob.setRunning(speed >= 1.15);
                    mob.getNavigation().stop();
                    mob.getMoveControl().setWantedPosition(shadow.x, target.getY(), shadow.z, speed * 0.90D);
                    return;
                }
            }
            mob.setRunning(speed >= 1.15);
            double runSpeedPerTick = MutantCombatRules.expectedRunSpeedPerTick(kind, speed);
            MutantCombatRules.Point2D lead2d = MutantCombatRules.interceptPoint(
                    mob.getX(), mob.getZ(), target.getX(), target.getZ(), targetVx, targetVz,
                    runSpeedPerTick, 10.0D, 0.78D);
            Vec3 leadPoint = new Vec3(lead2d.x(), target.getY(), lead2d.z());
            // Unobstructed visible pursuit steers directly onto the predictive intercept every tick.
            double directRange = speed >= 1.85D ? 8.5D : 7.0D;
            if (horizSqr <= directRange * directRange && Math.abs(target.getY() - mob.getY()) <= 1.25D
                    && !mob.horizontalCollision) {
                Vec3 aim = pushPast(leadPoint, 0.45D);
                if (clearDirectLane(aim)) {
                    mob.getNavigation().stop();
                    mob.getMoveControl().setWantedPosition(aim.x, target.getY(), aim.z, speed);
                    return;
                }
                Vec3 directAim = pushPast(target.position(), 0.45D);
                if (clearDirectLane(directAim)) {
                    mob.getNavigation().stop();
                    mob.getMoveControl().setWantedPosition(directAim.x, target.getY(), directAim.z, speed);
                    return;
                }
            }
            Vec3 navGoal = mob.pursuitPosition();
            if (horizSqr <= 16.0D * 16.0D && targetSpeed >= 0.05D) {
                Vec3 snappedLead = snapWalkable(leadPoint.x, target.getY(), leadPoint.z);
                if (snappedLead != null && Math.abs(snappedLead.y - target.getY()) <= 2.5D
                        && !mob.inAnomalyZone(snappedLead.x, snappedLead.y, snappedLead.z, 0)
                        && mob.withinTerritory(snappedLead.x, snappedLead.y, snappedLead.z)) {
                    navGoal = snappedLead;
                }
            }
            movement.move(navGoal, speed, "pursue");
            return;
        }
        // Hidden target: approach last known position, scan briefly on arrival, then drop stale memory.
        Vec3 lastKnown = mob.pursuitPosition();
        if (mob.position().distanceToSqr(lastKnown) <= 2.5D * 2.5D) {
            mob.getNavigation().stop();
            mob.setRunning(false);
            if (++lostSpotTicks >= 50) {
                lostSpotTicks = 0;
                mob.expireLostThreat();
            }
            return;
        }
        lostSpotTicks = 0;
        mob.setRunning(speed >= 1.15);
        movement.move(lastKnown, speed, "pursue");
    }

    private Vec3 pushPast(Vec3 point, double extra) {
        Vec3 toPoint = point.subtract(mob.position()).multiply(1, 0, 1);
        return toPoint.lengthSqr() > 1.0E-4D ? point.add(toPoint.normalize().scale(extra)) : point;
    }

    /** Fast unobstructed-lane check for direct intercept steering (walls, pillars, pits, anomalies, territory). */
    private boolean clearDirectLane(Vec3 aim) {
        if (mob.inAnomalyZone(aim.x, aim.y, aim.z, 0) || !mob.withinTerritory(aim.x, aim.y, aim.z)) return false;
        if (mob.laneCrossesAnomalyZone(mob.getX(), mob.getZ(), aim.x, aim.z, 0)) return false;
        Vec3 from = new Vec3(mob.getX(), mob.getY() + 0.45D, mob.getZ());
        Vec3 to = new Vec3(aim.x, aim.y + 0.45D, aim.z);
        if (mob.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mob))
                .getType() != HitResult.Type.MISS) {
            return false;
        }
        double midX = (mob.getX() + aim.x) * 0.5D;
        double midY = (mob.getY() + aim.y) * 0.5D;
        double midZ = (mob.getZ() + aim.z) * 0.5D;
        return hasGroundNear(midX, midY, midZ) && hasGroundNear(aim.x, aim.y, aim.z);
    }

    private boolean hasGroundNear(double x, double y, double z) {
        int bx = Mth.floor(x);
        int bz = Mth.floor(z);
        int baseY = Mth.floor(y);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dy = 0; dy >= -2; dy--) {
            pos.set(bx, baseY + dy, bz);
            if (!mob.level().getBlockState(pos).getCollisionShape(mob.level(), pos).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private double horizontalDistSqr(LivingEntity target) {
        double dx = target.getX() - mob.getX();
        double dz = target.getZ() - mob.getZ();
        return dx * dx + dz * dz;
    }

    /** Mid-air / landing contact strike for snork, chimera and cat pounces. */
    private boolean tryLungeImpact(LivingEntity target, String kind) {
        long now = mob.level().getGameTime();
        if (mob.isAttacking() || !mob.isPouncing() || now < attackReadyAt) return false;
        if (!target.isAlive() || !mob.canAttack(target) || !CombatPerception.visible(mob, target)) return false;
        double reach = MutantCombatRules.pounceReach(mob.getBbWidth(), target.getBbWidth());
        if (!MutantCombatRules.withinMeleeReach(horizontalDistSqr(target), reach,
                mob.getBoundingBox().minY, mob.getBoundingBox().maxY,
                target.getBoundingBox().minY, target.getBoundingBox().maxY)) {
            return false;
        }
        mob.consumePounceHit();
        face(target);
        mob.playSound(MutantContent.sound(mob.getType(), "attack"), 1.0F, 1.0F);
        if (mob.doHurtTarget(target)) {
            target.knockback(0.45D, mob.getX() - target.getX(), mob.getZ() - target.getZ());
        }
        // Trigger visual follow-through without double-dealing damage or locking pursuit.
        attackReadyAt = Math.max(attackReadyAt, now + MutantAttack.MELEE_MOVE.timing(kind).durationTicks() + 4);
        attackTarget = null;
        chargeImpact = false;
        attackSoundPlayed = true;
        attackConnected = true;
        mob.startAttack(MutantAttack.MELEE_MOVE, now);
        mob.setAttackMovementLocked(false);
        return true;
    }

    private boolean tryStrike(LivingEntity target, boolean charging) {
        if (mob.isAttacking() || mob.level().getGameTime() < attackReadyAt
                || !mob.onGround() && !mob.isInWater()) return false;
        String kind = MutantContent.kind(mob.getType()).id();
        double targetSpeed = Math.hypot(targetVx, targetVz);
        boolean moving = charging || mob.isRunning() || mob.planarSpeed() >= 0.09D || targetSpeed >= 0.07D;
        double triggerReach = MutantCombatRules.meleeTriggerReach(
                kind, mob.getBbWidth(), target.getBbWidth(), moving);
        if (!canReach(target, triggerReach)) return false;
        beginAttack(moving ? MutantAttack.MELEE_MOVE : MutantAttack.MELEE, target, charging);
        return true;
    }

    private boolean trySlam(LivingEntity target) {
        long now = mob.level().getGameTime();
        if (mob.isAttacking() || now < slamReadyAt || now < attackReadyAt || !mob.onGround() || !target.isAlive()
                || mob.distanceToSqr(target) > 7 * 7 || !CombatPerception.visible(mob, target)) return false;
        slamReadyAt = now + 160;
        beginAttack(MutantAttack.SLAM, target, false);
        return true;
    }

    private void beginAttack(MutantAttack attack, LivingEntity target, boolean charging) {
        long now = mob.level().getGameTime();
        String kind = MutantContent.kind(mob.getType()).id();
        var timing = attack.timing(kind);
        attackReadyAt = timing.readyAt(now);
        attackTarget = target;
        chargeImpact = charging;
        attackSoundPlayed = false;
        attackConnected = false;
        mob.getNavigation().stop();
        movement.reset();
        mob.setRunning(attack.isRunningAttack());
        mob.startAttack(attack, now);
        if (attack.isMelee()) {
            strikeOrigin = mob.position();
            Vec3 heading = target.position().subtract(strikeOrigin).multiply(1, 0, 1);
            strikeYaw = heading.lengthSqr() > 1.0E-6 ? yawTo(target) : mob.getYRot();
            strikeDirection = Vec3.directionFromRotation(0, strikeYaw);
            prepareStrike(target, kind, attack, timing, 0L);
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
            boolean connected = attackConnected;
            attackTarget = null;
            attackSoundPlayed = false;
            attackConnected = false;
            mob.finishAttack();
            if ("krovosos".equals(kind)) {
                if (connected) {
                    bsConsecutiveMisses = 0;
                } else if (++bsConsecutiveMisses >= 2) {
                    bsPendingDisengage = true;
                    bsConsecutiveMisses = 0;
                }
            }
            return false;
        }
        LivingEntity target = attackTarget != null ? attackTarget : mob.getTarget();
        if (attack == MutantAttack.SLAM) {
            if (elapsed >= timing.impactTick()) {
                if (!attackSoundPlayed) {
                    attackSoundPlayed = true;
                    mob.setAttackAdvance(Vec3.ZERO);
                    mob.performSlam();
                }
            } else if (target != null && target.isAlive() && target.level() == mob.level()) {
                face(target);
            }
            return true;
        }
        // Already connected (including pounce visual follow-through): unlock running pursuit immediately.
        if (attackConnected && attack.isRunningAttack()) {
            mob.setAttackMovementLocked(false);
            return false;
        }
        int impactStart = timing.impactTick();
        int impactEnd = timing.impactEndTick();
        if (elapsed < impactStart) {
            if (target != null) {
                prepareStrike(target, kind, attack, timing, elapsed);
            }
            return true;
        }
        if (elapsed <= impactEnd) {
            if (!attackSoundPlayed) {
                attackSoundPlayed = true;
                mob.playSound(MutantContent.sound(mob.getType(), "attack"), 1, 1);
            }
            if (!attackConnected && target != null) {
                impact(target, kind);
            }
            if (attack.isRunningAttack()) {
                if (attackConnected) {
                    mob.setAttackMovementLocked(false);
                    return false;
                }
                if (target != null) {
                    prepareStrike(target, kind, attack, timing, elapsed);
                }
                return true;
            }
            mob.setAttackAdvance(Vec3.ZERO);
            if (target != null && target.isAlive() && target.level() == mob.level()) {
                face(target);
            }
            return true;
        }
        // Follow-through phase: running attacks unlock pursuit immediately; standing swings unlock after a brief beat.
        if (attack.isRunningAttack() || elapsed > impactEnd + 3) {
            mob.setAttackMovementLocked(false);
            return false;
        }
        mob.setAttackAdvance(Vec3.ZERO);
        if (target != null && target.isAlive() && target.level() == mob.level()) {
            face(target);
        }
        return true;
    }

    private void impact(LivingEntity target, String kind) {
        double impactReach = MutantCombatRules.meleeImpactReach(kind, mob.getBbWidth(), target.getBbWidth());
        double pointBlank = (mob.getBbWidth() + target.getBbWidth()) * 0.5D + 0.25D;
        if (!canReach(target, impactReach) || !inStrikeArc(kind, target.position().subtract(mob.position()), pointBlank)
                || !mob.doHurtTarget(target)) return;
        attackConnected = true;
        if ("krovosos".equals(kind)) {
            bsPendingDisengage = true;
            bsConsecutiveMisses = 0;
        }
        if (chargeImpact) target.knockback(1.1, mob.getX() - target.getX(), mob.getZ() - target.getZ());
        if (MutantCombatRules.canine(kind)) biteRecovery = 12;
    }

    private void prepareStrike(LivingEntity target, String kind, MutantAttack attack,
                               MutantAttack.Timing timing, long elapsed) {
        int commitTicks = MutantCombatRules.attackCommitTicks(kind, attack.isRunningAttack());
        boolean tracking = elapsed < Math.max(1, timing.impactTick() - commitTicks);
        float trackTurn = MutantCombatRules.attackTrackTurnDegrees(kind);
        boolean aliveAndVisible = target.isAlive() && target.level() == mob.level()
                && CombatPerception.visible(mob, target);
        if (tracking && aliveAndVisible) {
            int remaining = Math.max(1, timing.impactTick() - (int) elapsed);
            double leadScale = attack.isRunningAttack() ? 0.70D : 0.55D;
            double leadTicks = Math.min(remaining, 4) * leadScale;
            double aimX = target.getX() + targetVx * leadTicks;
            double aimZ = target.getZ() + targetVz * leadTicks;
            double dx = aimX - mob.getX();
            double dz = aimZ - mob.getZ();
            if (dx * dx + dz * dz > 1.0E-6D) {
                float desiredYaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0F;
                strikeYaw = Mth.approachDegrees(strikeYaw, desiredYaw, trackTurn);
                strikeDirection = Vec3.directionFromRotation(0, strikeYaw);
            }
        }
        mob.setYRot(Mth.approachDegrees(mob.getYRot(), strikeYaw, trackTurn));
        Vec3 gap = target.position().subtract(mob.position());
        double advance = 0.0D;
        double impactReach = MutantCombatRules.meleeImpactReach(kind, mob.getBbWidth(), target.getBbWidth());
        double pointBlank = (mob.getBbWidth() + target.getBbWidth()) * 0.5D + 0.25D;
        if (mob.onGround() && aliveAndVisible
                && target.getBoundingBox().minY <= mob.getBoundingBox().maxY + 0.55D
                && mob.getBoundingBox().minY <= target.getBoundingBox().maxY + 0.55D
                && (tracking || inStrikeArc(kind, gap, pointBlank))) {
            if (attack.isRunningAttack()) {
                mob.setRunning(true);
                double runSpeed = MutantCombatRules.expectedRunSpeedPerTick(kind, pursueSpeed(kind));
                if (chargeImpact) runSpeed *= 1.15D;
                double targetFwdVel = targetVx * strikeDirection.x + targetVz * strikeDirection.z;
                advance = MutantCombatRules.runningAttackAdvance(
                        gap.dot(strikeDirection), targetFwdVel, impactReach, runSpeed);
            } else {
                double travelled = mob.position().subtract(strikeOrigin).dot(strikeDirection);
                advance = MutantCombatRules.meleeAdvance(gap.dot(strikeDirection), travelled, impactReach,
                        mob.getAttributeValue(Attributes.MOVEMENT_SPEED));
            }
            if (advance > 0.0D) {
                double nextX = mob.getX() + strikeDirection.x * (advance + 0.5D);
                double nextZ = mob.getZ() + strikeDirection.z * (advance + 0.5D);
                if (!MutantCombatRules.allowMeleeStep(mob.inAnomalyZone(nextX, nextZ, 0))
                        || !mob.withinTerritory(nextX, mob.getY(), nextZ)) {
                    advance = 0.0D;
                }
            }
        }
        mob.setAttackAdvance(strikeDirection.scale(advance));
    }

    private boolean inStrikeArc(String kind, Vec3 gap, double pointBlank) {
        return MutantCombatRules.inMeleeArc(kind, gap.dot(strikeDirection), gap.horizontalDistanceSqr(), pointBlank);
    }

    private boolean canReach(LivingEntity target, double reach) {
        return target.isAlive() && mob.canAttack(target)
                && MutantCombatRules.withinMeleeReach(horizontalDistSqr(target), reach,
                        mob.getBoundingBox().minY, mob.getBoundingBox().maxY,
                        target.getBoundingBox().minY, target.getBoundingBox().maxY)
                && CombatPerception.visible(mob, target);
    }

    private void face(LivingEntity target) {
        if (mob.getX() != target.getX() || mob.getZ() != target.getZ()) {
            float turn = MutantCombatRules.attackTrackTurnDegrees(MutantContent.kind(mob.getType()).id());
            mob.setYRot(Mth.approachDegrees(mob.getYRot(), yawTo(target), turn));
        }
    }

    private float yawTo(LivingEntity target) {
        return (float) Math.toDegrees(Math.atan2(target.getZ() - mob.getZ(), target.getX() - mob.getX())) - 90F;
    }
}
