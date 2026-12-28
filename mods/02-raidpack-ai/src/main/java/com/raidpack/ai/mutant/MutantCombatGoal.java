package com.raidpack.ai.mutant;

import com.raidpack.ai.awareness.CombatPerception;
import com.raidpack.ai.compat.tacznpcs.TaczSimulationAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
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
    private PseudogiantRules.Phase pgPhase = PseudogiantRules.Phase.PRESS;
    private int pgPhaseTicks;
    private int pgChargeCooldown;
    private Vec3 pgChargeDir;
    private Vec3 pgChargeDest;
    private ChimeraRules.Phase chPhase = ChimeraRules.Phase.ARC;
    private int chFlankSide = 1;
    private int chPhaseTicks;
    private int chLeapCooldown;
    private int chStaggerTicks;
    private int chAirTicks;
    private boolean chLeapHitDone;
    private Vec3 chEvadeTarget;
    private boolean chPendingEvade;
    private int dogRetreatTicks;
    private Vec3 dogRetreatPos;
    private int dartTicks;
    private Vec3 dartPos;
    private int dartSide = 1;
    private int chargeElapsedTicks;
    private Vec3 scatterPos;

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
        pgPhase = PseudogiantRules.Phase.PRESS;
        pgPhaseTicks = 0;
        pgChargeCooldown = 25;
        pgChargeDir = null;
        pgChargeDest = null;
        mob.setPseudogiantWallStaggered(false);
        chPhase = ChimeraRules.Phase.ARC;
        chFlankSide = (mob.getUUID().hashCode() & 1) == 0 ? 1 : -1;
        chPhaseTicks = 0;
        chLeapCooldown = 16;
        chStaggerTicks = 0;
        chAirTicks = 0;
        chLeapHitDone = false;
        chEvadeTarget = null;
        chPendingEvade = false;
        dogRetreatTicks = 0;
        dogRetreatPos = null;
        dartTicks = 0;
        dartPos = null;
        dartSide = (mob.getUUID().hashCode() & 1) == 0 ? 1 : -1;
        chargeElapsedTicks = 0;
        scatterPos = null;
        mob.setBoarChargingState(false);
        mob.setChimeraPose(ChimeraRules.POSE_NONE);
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
        pgPhase = PseudogiantRules.Phase.PRESS;
        pgPhaseTicks = 0;
        pgChargeCooldown = 0;
        pgChargeDir = null;
        pgChargeDest = null;
        mob.setPseudogiantWallStaggered(false);
        chPhase = ChimeraRules.Phase.ARC;
        chPhaseTicks = 0;
        chLeapCooldown = 0;
        chStaggerTicks = 0;
        chAirTicks = 0;
        chLeapHitDone = false;
        chEvadeTarget = null;
        chPendingEvade = false;
        dogRetreatTicks = 0;
        dogRetreatPos = null;
        dartTicks = 0;
        dartPos = null;
        chargeElapsedTicks = 0;
        scatterPos = null;
        mob.setBoarChargingState(false);
        mob.setChimeraPose(ChimeraRules.POSE_NONE);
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
            cancelPseudogiantCharge();
            cancelChimeraAction();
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
        if ("dog".equals(kind) && dogMoraleRetreat(target)) return;
        if ("tushkan".equals(kind) && tushkanScatter(target)) return;
        if (!targetInZone && tryLungeImpact(target, kind)) return;
        if (!targetInZone && ("cat".equals(kind) || "snork".equals(kind)) && tickDiagonalDart(target, kind)) return;
        if (!targetInZone && "boar".equals(kind) && charge(target)) return;
        if ("pseudogigant".equals(kind) && pseudogiant(target, targetInZone)) return;
        if (!targetInZone && "chimera".equals(kind) && chimera(target, destination)) return;
        if (!targetInZone && "krovosos".equals(kind) && bloodsucker(target, destination)) return;
        if (tryStrike(target, false)) return;
        if (targetInZone && mob.nearAnomalyZone(1)) {
            mob.getNavigation().stop();
            mob.setRunning(false);
            movement.reset();
            return;
        }
        if (!targetInZone && "boar".equals(kind) && boarFanApproach(target, destination)) return;
        if (!targetInZone && MutantCombatRules.canPackFlank(kind)
                && flank(target, destination, "tushkan".equals(kind))) return;
        pursue(target, pursueSpeed(kind, target));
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

    private double pursueSpeed(String kind) {
        return pursueSpeed(kind, mob.getTarget());
    }

    private double pursueSpeed(String kind, LivingEntity target) {
        return switch (kind) {
            case "krovosos" -> 1.80;
            case "cat" -> 1.75;
            case "dog" -> {
                if (target != null) {
                    Vec3 look = target.getLookAngle();
                    double frontDot = BloodsuckerRules.targetFrontDot(
                            target.getX(), target.getZ(), look.x, look.z, mob.getX(), mob.getZ());
                    int alive = (int) pack.stream().filter(k -> k.isAlive() && !k.isRemoved()).count();
                    yield PackMutantRules.dogPursuitSpeed(frontDot, Math.max(1, alive), mob.isPackRallied());
                }
                yield mob.isPackRallied() ? 1.70D * PackMutantRules.DOG_RALLY_SPEED_BONUS : 1.70D;
            }
            case "pseudodog" -> mob.isPackRallied() ? 1.74D : 1.68D;
            case "chimera" -> ChimeraRules.ARC_SPEED;
            case "flesh", "tushkan" -> 1.65;
            case "snork" -> 1.60;
            case "boar" -> 1.55;
            case "pseudogigant" -> PseudogiantRules.pursuitSpeed(mob.isPseudogiantEnraged());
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
        boolean alphaYield = "pseudodog".equals(MutantContent.kind(mob.getType()).id())
                && alivePack.stream().filter(kin -> "dog".equals(MutantContent.kind(kin.getType()).id())).count() >= 2;
        if (lead == mob && !alphaYield) {
            slot = 0;
        } else {
            int rawIndex = Math.max(0, alivePack.indexOf(mob));
            int leadIndex = Math.max(0, alivePack.indexOf(lead));
            slot = rawIndex < leadIndex ? rawIndex + 1 : Math.max(1, rawIndex);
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
                chargeElapsedTicks = 0;
                mob.setBoarChargingState(true);
                mob.playSound(MutantContent.sound(mob.getType(), "attack"), 1.4F, .8F);
            }
            return true;
        }
        if (chargeTicks > 0) {
            chargeElapsedTicks++;
            if (tryStrike(target, true)) {
                finishCharge(false);
                return true;
            }
            Vec3 forward = chargeDestination.subtract(mob.position()).multiply(1, 0, 1);
            if (forward.lengthSqr() > 1.0E-4) {
                Vec3 ahead = mob.position().add(forward.normalize().scale(2.0));
                if (mob.inAnomalyZone(ahead.x, ahead.z, 0)) {
                    finishCharge(false);
                    return true;
                }
            }
            mob.setRunning(true);
            boolean moving = movement.move(chargeDestination, 2.20, "charge");
            boolean wallCrash = mob.horizontalCollision && chargeElapsedTicks >= PackMutantRules.BOAR_WALL_CRASH_MIN_TICKS;
            if (wallCrash) {
                finishCharge(true);
                return true;
            }
            if (--chargeTicks == 0 || mob.horizontalCollision || !moving
                    || mob.position().distanceToSqr(chargeDestination) < 2) finishCharge(false);
            return true;
        }
        if (!mob.isAttacking() && chargeCooldown == 0 && mob.onGround()
                && MutantCombatRules.canCharge(mob.distanceTo(target),
                        target.getY() - mob.getY(), CombatPerception.visible(mob, target))) {
            long latestKinCharge = Long.MIN_VALUE;
            boolean anyCharging = false;
            for (MutantEntity kin : pack) {
                if (kin == mob || !kin.isAlive() || kin.isRemoved()) continue;
                if (kin.isBoarChargingNow()) anyCharging = true;
                if (kin.lastChargeTick() > latestKinCharge) latestKinCharge = kin.lastChargeTick();
            }
            if (!PackMutantRules.canBoarChargeWithPack(mob.level().getGameTime(), latestKinCharge, anyCharging)) {
                return false;
            }
            Vec3 raw = target.position().subtract(mob.position()).multiply(1, 0, 1);
            if (raw.lengthSqr() < 1.0E-6) return false;
            Vec3 dest = resolveChargeDestination(target, raw.normalize());
            if (dest == null || !MutantCombatRules.allowSpecialAdvance(mob.inAnomalyZone(target),
                    mob.laneCrossesAnomalyZone(mob.getX(), mob.getZ(), dest.x, dest.z, 0))) {
                return false;
            }
            windup = 8;
            mob.setBoarChargingState(true);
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
        chargeElapsedTicks = 0;
        recovery = 0;
        chargeDestination = null;
        mob.setBoarChargingState(false);
    }

    private void finishCharge() {
        finishCharge(false);
    }

    private void finishCharge(boolean wallCrash) {
        chargeTicks = 0;
        chargeElapsedTicks = 0;
        chargeCooldown = 70;
        recovery = wallCrash ? PackMutantRules.BOAR_WALL_STAGGER_TICKS : 12;
        mob.setBoarChargingState(false);
        movement.reset();
    }

    /** Blind dog pack morale retreat when the alpha falls or wounded remnants lose pack support. */
    private boolean dogMoraleRetreat(LivingEntity target) {
        List<MutantEntity> alive = pack.stream().filter(kin -> kin.isAlive() && !kin.isRemoved()).toList();
        boolean hasAlpha = alive.stream().anyMatch(kin -> "pseudodog".equals(MutantContent.kind(kin.getType()).id()));
        float hp = mob.getHealth() / Math.max(1.0F, mob.getMaxHealth());
        if (dogRetreatTicks == 0 && PackMutantRules.dogShouldRetreat(
                hp, Math.max(1, alive.size()), hasAlpha, mob.underPressure(), mob.packMoraleShockTicks())) {
            dogRetreatTicks = PackMutantRules.DOG_MORALE_RETREAT_TICKS;
            dogRetreatPos = pickSafeEscape(mob.pursuitPosition());
            mob.playSound(MutantContent.sound(mob.getType(), "pain"), 0.9F, 1.25F);
            movement.reset();
        }
        if (dogRetreatTicks <= 0) return false;
        dogRetreatTicks--;
        if (dogRetreatPos == null || mob.position().distanceToSqr(dogRetreatPos) < 4.0D
                || mob.inAnomalyZone(dogRetreatPos.x, dogRetreatPos.z, 0)) {
            dogRetreatPos = pickSafeEscape(mob.pursuitPosition());
        }
        if (dogRetreatPos == null || (mob.getNavigation().isDone() && horizontalDistSqr(target) < 9.0D)) {
            dogRetreatTicks = 0;
            return false;
        }
        mob.setRunning(true);
        movement.move(dogRetreatPos, 1.76D, "dog_morale");
        return true;
    }

    /** Panicked tushkan swarm scatter ("cockroaches from light") after multiple packmates die at once. */
    private boolean tushkanScatter(LivingEntity target) {
        if (!mob.isSwarmScattering()) {
            scatterPos = null;
            return false;
        }
        if (scatterPos == null || mob.position().distanceToSqr(scatterPos) < 2.5D
                || mob.inAnomalyZone(scatterPos.x, scatterPos.z, 0)) {
            var pt = PackMutantRules.tushkanScatterWaypoint(
                    mob.getX(), mob.getZ(), target.getX(), target.getZ(),
                    mob.getUUID().getLeastSignificantBits());
            scatterPos = validFlankPoint(pt.x(), mob.getY(), pt.z());
            if (scatterPos == null) scatterPos = pickSafeEscape(target.position());
        }
        if (scatterPos == null) return false;
        mob.setRunning(true);
        movement.move(scatterPos, 1.82D, "tushkan_scatter");
        return true;
    }

    /** Short forward-facing diagonal dart used by Bayun cats (hit-and-dart) and snorks after a missed leap. */
    private boolean tickDiagonalDart(LivingEntity target, String kind) {
        if ("snork".equals(kind) && dartTicks == 0 && mob.consumeSnorkMissEvade()
                && horizontalDistSqr(target) <= 5.5D * 5.5D) {
            startDiagonalDart(target.position(), 6.0D, PackMutantRules.SNORK_MISS_EVADE_TICKS);
        }
        if (dartTicks <= 0) return false;
        dartTicks--;
        boolean reached = dartPos == null || mob.position().distanceToSqr(dartPos) < 2.25D;
        boolean blocked = dartTicks < 10 && mob.horizontalCollision;
        if (reached || blocked || dartTicks == 0) {
            dartTicks = 0;
            dartPos = null;
            return false;
        }
        mob.setRunning(true);
        double speed = "cat".equals(kind) ? PackMutantRules.CAT_DART_SPEED : 1.72D;
        if (!movement.move(dartPos, speed, "dart")) {
            dartTicks = 0;
            dartPos = null;
            return false;
        }
        return true;
    }

    private void startDiagonalDart(Vec3 fromDanger, double distance, int ticks) {
        dartSide = -dartSide;
        for (int s : new int[]{dartSide, -dartSide}) {
            var pt = PackMutantRules.diagonalDartWaypoint(mob.getX(), mob.getZ(), fromDanger.x, fromDanger.z, s, distance);
            Vec3 snapped = validFlankPoint(pt.x(), mob.getY(), pt.z());
            if (snapped != null) {
                dartPos = snapped;
                dartTicks = ticks;
                movement.reset();
                return;
            }
        }
        dartPos = null;
        dartTicks = 0;
    }

    /** Long-range fan spread for boar herds so they don't run single-file into automatic fire. */
    private boolean boarFanApproach(LivingEntity target, Vec3 destination) {
        List<MutantEntity> alive = pack.stream().filter(k -> k.isAlive() && !k.isRemoved()).toList();
        if (alive.size() < 2 || !CombatPerception.visible(mob, target)) return false;
        int slot = Math.max(0, alive.indexOf(mob));
        var pt = PackMutantRules.boarFanWaypoint(mob.getX(), mob.getZ(), destination.x, destination.z, slot);
        if (pt == null) return false;
        Vec3 dest = validFlankPoint(pt.x(), destination.y, pt.z());
        if (dest == null) return false;
        mob.setRunning(true);
        return movement.move(dest, 1.55D, "boar_fan");
    }

    /**
     * Pseudogiant apex predator loop: relentless momentum pursuit, enrage surges,
     * juggernaut bull-charge with wall-crash stagger vulnerability, and two-ring
     * seismic shockwave slams that punish kiting and crate-camping.
     */
    private boolean pseudogiant(LivingEntity target, boolean targetInZone) {
        if (pgChargeCooldown > 0) pgChargeCooldown--;
        boolean enraged = mob.isPseudogiantEnraged();
        boolean visible = CombatPerception.visible(mob, target);

        if (pgPhase == PseudogiantRules.Phase.WALL_STAGGER) {
            mob.setPseudogiantWallStaggered(true);
            mob.setRunning(false);
            mob.getNavigation().stop();
            face(target);
            if (++pgPhaseTicks >= PseudogiantRules.WALL_STAGGER_TICKS) {
                mob.setPseudogiantWallStaggered(false);
                pgPhase = PseudogiantRules.Phase.PRESS;
                pgPhaseTicks = 0;
            }
            return true;
        }
        mob.setPseudogiantWallStaggered(false);

        if (pgPhase == PseudogiantRules.Phase.RECOVER) {
            pgPhaseTicks++;
            if (trySlam(target)) {
                pgPhase = PseudogiantRules.Phase.PRESS;
                pgPhaseTicks = 0;
                return true;
            }
            if (pgPhaseTicks >= PseudogiantRules.CHARGE_RECOVERY_TICKS) {
                pgPhase = PseudogiantRules.Phase.PRESS;
                pgPhaseTicks = 0;
            } else {
                pursue(target, PseudogiantRules.STAGGER_SPEED);
                return true;
            }
        }

        if (pgPhase == PseudogiantRules.Phase.CHARGE_WINDUP) {
            pgPhaseTicks++;
            mob.setRunning(false);
            face(target);
            pursue(target, PseudogiantRules.CHARGE_WINDUP_SPEED);
            if (pgPhaseTicks >= PseudogiantRules.CHARGE_WINDUP_TICKS) {
                if (targetInZone || !visible || !mob.onGround()) {
                    finishPseudogiantCharge(enraged, false, false);
                    return true;
                }
                double chargeSpeed = MutantCombatRules.expectedRunSpeedPerTick(
                        "pseudogigant", PseudogiantRules.chargeSpeed(enraged));
                MutantCombatRules.Point2D lead = MutantCombatRules.interceptPoint(
                        mob.getX(), mob.getZ(), target.getX(), target.getZ(),
                        targetVx, targetVz, chargeSpeed, 10.0D, 0.55D);
                Vec3 raw = new Vec3(lead.x() - mob.getX(), 0.0D, lead.z() - mob.getZ());
                if (raw.lengthSqr() < 1.0E-5D) {
                    finishPseudogiantCharge(enraged, false, false);
                    return true;
                }
                Vec3 dir = raw.normalize();
                Vec3 dest = resolvePseudogiantChargeDestination(target, dir);
                if (dest == null || !MutantCombatRules.allowSpecialAdvance(targetInZone,
                        mob.laneCrossesAnomalyZone(mob.getX(), mob.getZ(), dest.x, dest.z, 0))) {
                    finishPseudogiantCharge(enraged, false, false);
                    return true;
                }
                pgChargeDir = dir;
                pgChargeDest = dest;
                pgPhase = PseudogiantRules.Phase.CHARGE;
                pgPhaseTicks = 0;
                movement.reset();
                mob.playSound(MutantContent.sound(mob.getType(), "attack"), 1.9F, 0.66F);
            }
            return true;
        }

        if (pgPhase == PseudogiantRules.Phase.CHARGE) {
            pgPhaseTicks++;
            if (pgChargeDir == null || pgChargeDest == null || targetInZone) {
                finishPseudogiantCharge(enraged, false, false);
                return true;
            }
            // Trample check: plowing into the target or any hostile mob along the charge path.
            if (tryPseudogiantTrample(target, enraged)) {
                return true;
            }
            // Wall-crash stagger: dodging behind a pillar/wall rewards the player with a +40% damage window.
            if (PseudogiantRules.shouldWallCrash(pgPhaseTicks, mob.horizontalCollision)) {
                mob.emitPseudogiantFeedback(PseudogiantFeedbackPacket.KIND_WALL_CRASH,
                        mob.getX(), mob.getY(), mob.getZ(),
                        (float) PseudogiantRules.CRASH_SHAKE_RANGE, 1.15F, null);
                mob.playSound(MutantContent.sound(mob.getType(), "pain"), 1.8F, 0.58F);
                finishPseudogiantCharge(enraged, true, false);
                return true;
            }
            // Slight heavy steering during mid/long range so the giant tracks lazily without 90-deg snaps.
            if (visible && horizontalDistSqr(target) > 3.5D * 3.5D) {
                float curYaw = (float) Math.toDegrees(Math.atan2(pgChargeDir.z, pgChargeDir.x)) - 90.0F;
                float wantYaw = yawTo(target);
                float nextYaw = Mth.approachDegrees(curYaw, wantYaw, PseudogiantRules.CHARGE_TURN_DEGREES);
                pgChargeDir = Vec3.directionFromRotation(0.0F, nextYaw);
            }
            Vec3 aheadCheck = mob.position().add(pgChargeDir.scale(2.4D));
            if (mob.inAnomalyZone(aheadCheck.x, aheadCheck.y, aheadCheck.z, 0)
                    || !mob.withinTerritory(aheadCheck.x, aheadCheck.y, aheadCheck.z)
                    || !hasGroundNear(aheadCheck.x, mob.getY(), aheadCheck.z)) {
                finishPseudogiantCharge(enraged, false, false);
                return true;
            }
            double chargeSpeed = PseudogiantRules.chargeSpeed(enraged);
            mob.setRunning(true);
            Vec3 stepTarget = mob.position().add(pgChargeDir.scale(4.5D));
            Vec3 snappedStep = snapWalkable(stepTarget.x, mob.getY(), stepTarget.z);
            double moveY = snappedStep != null && Math.abs(snappedStep.y - mob.getY()) <= 2.0D
                    ? snappedStep.y : mob.getY();
            mob.getNavigation().stop();
            mob.getMoveControl().setWantedPosition(stepTarget.x, moveY, stepTarget.z, chargeSpeed);

            boolean closeEnd = mob.position().distanceToSqr(pgChargeDest) < 4.0D;
            if (pgPhaseTicks >= PseudogiantRules.CHARGE_MAX_TICKS || closeEnd) {
                boolean nearTarget = visible && horizontalDistSqr(target)
                        <= PseudogiantRules.POST_CHARGE_SLAM_RANGE * PseudogiantRules.POST_CHARGE_SLAM_RANGE;
                finishPseudogiantCharge(enraged, false, nearTarget);
            }
            return true;
        }

        // Phase.PRESS: close melee -> seismic slam -> mid/long-range juggernaut bull-charge -> relentless pursuit.
        if (tryStrike(target, false)) return true;
        if (trySlam(target)) return true;
        if (!targetInZone && !mob.isAttacking() && pgChargeCooldown == 0 && mob.onGround()) {
            double horizDist = Math.sqrt(horizontalDistSqr(target));
            double dy = target.getY() - mob.getY();
            if (PseudogiantRules.canStartCharge(horizDist, dy, visible, enraged)) {
                Vec3 raw = target.position().subtract(mob.position()).multiply(1.0D, 0.0D, 1.0D);
                if (raw.lengthSqr() > 1.0E-5D) {
                    Vec3 dir = raw.normalize();
                    Vec3 previewDest = resolvePseudogiantChargeDestination(target, dir);
                    if (previewDest != null && MutantCombatRules.allowSpecialAdvance(false,
                            mob.laneCrossesAnomalyZone(mob.getX(), mob.getZ(), previewDest.x, previewDest.z, 0))) {
                        pgPhase = PseudogiantRules.Phase.CHARGE_WINDUP;
                        pgPhaseTicks = 0;
                        mob.emitPseudogiantFeedback(PseudogiantFeedbackPacket.KIND_ROAR,
                                mob.getX(), mob.getY(), mob.getZ(),
                                (float) PseudogiantRules.ROAR_SHAKE_RANGE, 0.75F, null);
                        mob.playSound(MutantContent.sound(mob.getType(), "attack"), 1.8F, 0.54F);
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean tryPseudogiantTrample(LivingEntity primaryTarget, boolean enraged) {
        double reach = PseudogiantRules.chargeTrampleReach(mob.getBbWidth(), 0.8D);
        AABB box = mob.getBoundingBox().inflate(reach, 0.65D, reach);
        List<LivingEntity> candidates = mob.level().getEntitiesOfClass(LivingEntity.class, box,
                entity -> entity != mob && entity.isAlive() && !entity.isSpectator()
                        && !(entity instanceof com.raidpack.ai.corpse.CorpseEntity)
                        && !(entity instanceof Player p && p.getAbilities().invulnerable)
                        && !mob.isAlliedTo(entity)
                        && !(entity instanceof MutantEntity m && MutantCombatRules.related(
                                "pseudogigant", MutantContent.kind(m.getType()).id())));
        LivingEntity victim = null;
        if (candidates.contains(primaryTarget)) {
            victim = primaryTarget;
        } else if (!candidates.isEmpty()) {
            victim = candidates.get(0);
        }
        if (victim == null) return false;
        double contactReach = PseudogiantRules.chargeTrampleReach(mob.getBbWidth(), victim.getBbWidth());
        double dx = victim.getX() - mob.getX();
        double dz = victim.getZ() - mob.getZ();
        if (!MutantCombatRules.withinMeleeReach(dx * dx + dz * dz, contactReach,
                mob.getBoundingBox().minY, mob.getBoundingBox().maxY,
                victim.getBoundingBox().minY, victim.getBoundingBox().maxY)
                || !CombatPerception.visible(mob, victim)) {
            return false;
        }
        double damage = mob.getAttributeValue(Attributes.ATTACK_DAMAGE) * PseudogiantRules.CHARGE_DAMAGE_MULTIPLIER;
        Vec3 push = pgChargeDir != null ? pgChargeDir : new Vec3(dx, 0.0D, dz).normalize();
        if (victim.hurt(mob.damageSources().mobAttack(mob), (float) damage)) {
            victim.setDeltaMovement(victim.getDeltaMovement().add(push.x * 1.55D, 0.48D, push.z * 1.55D));
            victim.hurtMarked = true;
            victim.setSprinting(false);
            victim.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 32, 1, false, false, false));
            if (victim instanceof ServerPlayer sp) {
                mob.emitPseudogiantFeedback(PseudogiantFeedbackPacket.KIND_TRAMPLE,
                        mob.getX(), mob.getY(), mob.getZ(),
                        (float) PseudogiantRules.CRASH_SHAKE_RANGE, 1.05F, Map.of(sp.getUUID(), 0.85F));
            }
        }
        mob.playSound(MutantContent.sound(mob.getType(), "attack"), 1.6F, 0.72F);
        // Play sweeping follow-through without locking motion or double-hitting.
        long now = mob.level().getGameTime();
        attackReadyAt = Math.max(attackReadyAt, now + MutantAttack.MELEE_MOVE.timing("pseudogigant").durationTicks() + 6);
        attackTarget = null;
        chargeImpact = false;
        attackSoundPlayed = true;
        attackConnected = true;
        mob.startAttack(MutantAttack.MELEE_MOVE, now);
        mob.setAttackMovementLocked(false);
        finishPseudogiantCharge(enraged, false, true);
        return true;
    }

    private Vec3 resolvePseudogiantChargeDestination(LivingEntity target, Vec3 direction) {
        double distToTarget = Math.sqrt(horizontalDistSqr(target));
        double[] spans = {Math.min(20.0D, distToTarget + 6.0D), Math.min(16.0D, distToTarget + 2.5D), distToTarget};
        for (double span : spans) {
            if (span < 4.0D) continue;
            Vec3 raw = mob.position().add(direction.scale(span));
            Vec3 snapped = snapWalkable(raw.x, target.getY(), raw.z);
            if (snapped == null || Math.abs(snapped.y - mob.getY()) > 4.0D) continue;
            if (mob.inAnomalyZone(snapped.x, snapped.y, snapped.z, 0)) continue;
            if (!mob.withinTerritory(snapped.x, snapped.y, snapped.z)) continue;
            return snapped;
        }
        return null;
    }

    private void finishPseudogiantCharge(boolean enraged, boolean wallCrash, boolean comboSlam) {
        pgChargeDir = null;
        pgChargeDest = null;
        pgPhaseTicks = 0;
        pgChargeCooldown = PseudogiantRules.chargeCooldown(enraged);
        movement.reset();
        if (wallCrash) {
            pgPhase = PseudogiantRules.Phase.WALL_STAGGER;
            mob.setPseudogiantWallStaggered(true);
            mob.getNavigation().stop();
            mob.setRunning(false);
        } else {
            pgPhase = PseudogiantRules.Phase.RECOVER;
            if (comboSlam) {
                long soon = mob.level().getGameTime() + PseudogiantRules.POST_CHARGE_SLAM_DELAY_TICKS;
                if (slamReadyAt > soon) slamReadyAt = soon;
            }
        }
    }

    private void cancelPseudogiantCharge() {
        pgPhase = PseudogiantRules.Phase.PRESS;
        pgPhaseTicks = 0;
        pgChargeDir = null;
        pgChargeDest = null;
        mob.setPseudogiantWallStaggered(false);
    }

    /**
     * Chimera predatory loop: wide flanking arcs off the player's barrel, telegraphed
     * feline crouch/coil (interruptible by accurate burst fire), distance-scaled
     * ballistic pounce with clean mid-air slash, and forward-facing diagonal gallop
     * breakaways into the next angled jump instead of standing flat-footed in melee.
     */
    private boolean chimera(LivingEntity target, Vec3 destination) {
        if (chLeapCooldown > 0) chLeapCooldown--;
        boolean visible = CombatPerception.visible(mob, target);
        double dist = visible ? Math.sqrt(horizontalDistSqr(target)) : mob.position().distanceTo(destination);
        Vec3 look = target.getLookAngle();
        float hpFraction = mob.getHealth() / Math.max(1.0F, mob.getMaxHealth());

        if (chStaggerTicks > 0) {
            chStaggerTicks--;
            mob.setRunning(false);
            mob.getNavigation().stop();
            face(target);
            if (chStaggerTicks == 0) {
                chPendingEvade = true;
            }
            return true;
        }

        if (chPhase == ChimeraRules.Phase.LEAP) {
            chAirTicks++;
            if (!chLeapHitDone && tryChimeraLeapImpact(target)) {
                chLeapHitDone = true;
                chPendingEvade = true;
            }
            boolean landed = (chAirTicks >= 3 && mob.onGround()) || chAirTicks >= 22 || mob.isInWater();
            if (landed) {
                mob.dampenChimeraLanding();
                mob.startChimeraLandPose();
                chLeapCooldown = ChimeraRules.leapCooldown(hpFraction, !chLeapHitDone);
                if (chLeapHitDone) {
                    // Landed the pounce hit: dart out cleanly on a diagonal breakaway.
                    chPendingEvade = true;
                    chPhase = ChimeraRules.Phase.ARC;
                } else if (dist < 5.5D) {
                    // Missed or landed just short of prey: follow up with aggressive claw swipes instead of running away!
                    chPhase = ChimeraRules.Phase.BRAWL;
                } else {
                    chPhase = ChimeraRules.Phase.ARC;
                }
                chPhaseTicks = 0;
                chAirTicks = 0;
            } else {
                return true;
            }
        }

        if (chPhase == ChimeraRules.Phase.COIL) {
            chPhaseTicks++;
            mob.setChimeraPose(ChimeraRules.POSE_COIL);
            mob.setRunning(false);
            face(target);
            if (mob.consumeChimeraCoilInterrupt()) {
                mob.setChimeraPose(ChimeraRules.POSE_NONE);
                chPhase = ChimeraRules.Phase.ARC;
                chPhaseTicks = 0;
                chStaggerTicks = ChimeraRules.COIL_STAGGER_TICKS;
                chLeapCooldown = 40;
                mob.playSound(MutantContent.sound(mob.getType(), "idle"), 1.15F, 1.35F);
                return true;
            }
            if (!visible || !mob.onGround()) {
                mob.setChimeraPose(ChimeraRules.POSE_NONE);
                chPhase = ChimeraRules.Phase.ARC;
                chPhaseTicks = 0;
                return false;
            }
            mob.getNavigation().stop();
            movement.reset();
            if (chPhaseTicks >= ChimeraRules.COIL_TICKS) {
                if (launchChimeraPounce(target)) {
                    chPhase = ChimeraRules.Phase.LEAP;
                    chPhaseTicks = 0;
                    chAirTicks = 0;
                    chLeapHitDone = false;
                    return true;
                }
                mob.setChimeraPose(ChimeraRules.POSE_NONE);
                chPhase = ChimeraRules.Phase.ARC;
                chPhaseTicks = 0;
            }
            return true;
        }

        boolean closeBurst = chPhase != ChimeraRules.Phase.EVADE && dist <= 5.5D && mob.consumeChimeraCloseBurst();
        if (chPendingEvade || closeBurst) {
            chPendingEvade = false;
            chFlankSide = -chFlankSide;
            Vec3 breakaway = pickChimeraEvade(destination, look);
            if (breakaway != null) {
                chEvadeTarget = breakaway;
                chPhase = ChimeraRules.Phase.EVADE;
                chPhaseTicks = 0;
                movement.reset();
            } else {
                chPhase = ChimeraRules.Phase.BRAWL;
                chPhaseTicks = 0;
            }
        }

        if (chPhase == ChimeraRules.Phase.EVADE) {
            chPhaseTicks++;
            boolean reached = chEvadeTarget == null || mob.position().distanceToSqr(chEvadeTarget) < 3.0D;
            boolean blocked = chPhaseTicks > 6 && mob.horizontalCollision;
            boolean goodRange = chPhaseTicks >= ChimeraRules.EVADE_MIN_TICKS && dist >= 8.0D && chLeapCooldown == 0;
            boolean done = chPhaseTicks >= ChimeraRules.EVADE_MAX_TICKS || reached || blocked || goodRange;
            if (!done) {
                mob.setRunning(true);
                if (movement.move(chEvadeTarget, ChimeraRules.EVADE_SPEED, "ch_evade") || chPhaseTicks <= 6) {
                    return true;
                }
            }
            chEvadeTarget = null;
            chPhaseTicks = 0;
            if (blocked && dist <= 3.6D && visible && tryStrike(target, false)) {
                return true;
            }
            chPhase = ChimeraRules.Phase.ARC;
        }

        if (chPhase == ChimeraRules.Phase.BRAWL) {
            chPhaseTicks++;
            if (tryStrike(target, false)) return true;
            if (chPhaseTicks >= 20 || dist >= 5.5D) {
                chPhase = ChimeraRules.Phase.ARC;
                chPhaseTicks = 0;
            } else {
                pursue(target, ChimeraRules.BRAWL_SPEED);
                return true;
            }
        }

        // Phase.ARC: close swipe if cornered/point-blank -> coil & leap from 5..16m -> wide flanking arc off crosshair.
        if (dist <= 3.4D && tryStrike(target, false)) return true;
        double heightDiff = target.getY() - mob.getY();
        if (!mob.isAttacking() && mob.onGround()
                && ChimeraRules.canStartCoil(dist, heightDiff, visible, chLeapCooldown, false)
                && clearChimeraLeapLane(target)) {
            chPhase = ChimeraRules.Phase.COIL;
            chPhaseTicks = 0;
            mob.resetChimeraCoilDamage();
            mob.setChimeraPose(ChimeraRules.POSE_COIL);
            mob.playSound(MutantContent.sound(mob.getType(), "idle"), 1.35F, 0.72F);
            return true;
        }
        if (visible && Math.abs(heightDiff) <= 3.0D && dist > 3.4D) {
            boolean leapReady = chLeapCooldown <= 8;
            Vec3 arc = validChimeraPoint(ChimeraRules.arcWaypoint(
                    mob.getX(), mob.getZ(), destination.x, destination.z,
                    look.x, look.z, chFlankSide, leapReady), destination.y);
            if (arc == null) {
                chFlankSide = -chFlankSide;
                arc = validChimeraPoint(ChimeraRules.arcWaypoint(
                        mob.getX(), mob.getZ(), destination.x, destination.z,
                        look.x, look.z, chFlankSide, leapReady), destination.y);
            }
            if (arc != null && arc.distanceToSqr(destination) > 2.0D) {
                mob.setRunning(true);
                if (movement.move(arc, ChimeraRules.ARC_SPEED, "ch_arc")) return true;
            }
        }
        pursue(target, ChimeraRules.ARC_SPEED);
        return true;
    }

    private boolean clearChimeraLeapLane(LivingEntity target) {
        Vec3 eye = mob.getEyePosition();
        Vec3 chest = new Vec3(target.getX(), target.getY() + target.getBbHeight() * 0.55D, target.getZ());
        if (mob.level().clip(new ClipContext(eye, chest, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mob))
                .getType() != HitResult.Type.MISS) {
            return false;
        }
        return MutantCombatRules.allowSpecialAdvance(mob.inAnomalyZone(target),
                mob.laneCrossesAnomalyZone(mob.getX(), mob.getZ(), target.getX(), target.getZ(), 0));
    }

    private boolean launchChimeraPounce(LivingEntity target) {
        Vec3 rawDir = target.position().subtract(mob.position()).multiply(1.0D, 0.0D, 1.0D);
        if (rawDir.lengthSqr() < 1.0E-5D) return false;
        double rawDist = Math.sqrt(rawDir.lengthSqr());
        double heightDiff = target.getY() - mob.getY();
        boolean lowCeiling = mob.hasLowCeiling(target);
        MutantCombatRules.LungeImpulse baseImpulse = ChimeraRules.leapImpulse(rawDist, heightDiff, lowCeiling);
        if (baseImpulse == null) return false;
        double airTicks = MutantCombatRules.lungeAirTicks(baseImpulse.vertical(), heightDiff);
        MutantCombatRules.Point2D predicted = MutantCombatRules.lungeAimPoint(
                mob.getX(), mob.getZ(), target.getX(), target.getZ(), targetVx, targetVz, airTicks, 0.80D);
        Vec3 aimPoint = new Vec3(predicted.x(), target.getY(), predicted.z());
        Vec3 eye = mob.getEyePosition();
        Vec3 chestAim = new Vec3(aimPoint.x, target.getY() + target.getBbHeight() * 0.55D, aimPoint.z);
        if (mob.level().clip(new ClipContext(eye, chestAim, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mob))
                .getType() != HitResult.Type.MISS) {
            aimPoint = target.position();
        }
        Vec3 direction = aimPoint.subtract(mob.position()).multiply(1.0D, 0.0D, 1.0D);
        if (direction.lengthSqr() < 1.0E-5D) return false;
        double aimDist = Math.sqrt(direction.lengthSqr());
        MutantCombatRules.LungeImpulse impulse = ChimeraRules.leapImpulse(aimDist, heightDiff, lowCeiling);
        if (impulse == null) impulse = baseImpulse;
        Vec3 norm = direction.normalize();
        Vec3 landing = aimPoint.add(norm.scale(0.8D));
        if (!mob.withinTerritory(landing.x, landing.y, landing.z)) return false;
        if (!MutantCombatRules.allowSpecialAdvance(mob.inAnomalyZone(target),
                mob.laneCrossesAnomalyZone(mob.getX(), mob.getZ(), landing.x, landing.z, 0))) return false;
        mob.getNavigation().stop();
        movement.reset();
        mob.launchChimeraLeap(norm, impulse);
        return true;
    }

    private boolean tryChimeraLeapImpact(LivingEntity target) {
        long now = mob.level().getGameTime();
        if (now < attackReadyAt || !target.isAlive() || !mob.canAttack(target) || !CombatPerception.visible(mob, target)) {
            return false;
        }
        double reach = MutantCombatRules.pounceReach(mob.getBbWidth(), target.getBbWidth()) + 0.15D;
        if (!MutantCombatRules.withinMeleeReach(horizontalDistSqr(target), reach,
                mob.getBoundingBox().minY, mob.getBoundingBox().maxY,
                target.getBoundingBox().minY, target.getBoundingBox().maxY)) {
            return false;
        }
        mob.dampenChimeraLanding();
        face(target);
        mob.playSound(MutantContent.sound(mob.getType(), "attack"), 1.25F, 0.92F);
        double damage = mob.getAttributeValue(Attributes.ATTACK_DAMAGE) * ChimeraRules.LEAP_DAMAGE_MULTIPLIER;
        if (target.hurt(mob.damageSources().mobAttack(mob), (float) damage)) {
            Vec3 away = target.position().subtract(mob.position()).multiply(1.0D, 0.0D, 1.0D);
            Vec3 norm = away.lengthSqr() > 1.0E-4D ? away.normalize() : Vec3.directionFromRotation(0.0F, mob.getYRot());
            target.setDeltaMovement(target.getDeltaMovement().add(norm.x * 0.72D, 0.26D, norm.z * 0.72D));
            target.hurtMarked = true;
        }
        attackReadyAt = Math.max(attackReadyAt, now + 12);
        return true;
    }

    private Vec3 pickChimeraEvade(Vec3 destination, Vec3 targetLook) {
        for (int candidateSide : new int[]{chFlankSide, -chFlankSide}) {
            Vec3 candidate = validChimeraPoint(ChimeraRules.evadeWaypoint(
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

    private Vec3 validChimeraPoint(ChimeraRules.Point2D point, double refY) {
        if (point == null) return null;
        Vec3 resolved = snapWalkable(point.x(), refY, point.z());
        if (resolved == null || Math.abs(resolved.y - refY) > 4.0D) return null;
        if (mob.inAnomalyZone(resolved.x, resolved.y, resolved.z, 0)) return null;
        if (!mob.withinTerritory(resolved.x, resolved.y, resolved.z)) return null;
        return resolved;
    }

    private void cancelChimeraAction() {
        chPhase = ChimeraRules.Phase.ARC;
        chPhaseTicks = 0;
        chStaggerTicks = 0;
        chAirTicks = 0;
        chEvadeTarget = null;
        chPendingEvade = false;
        mob.setChimeraPose(ChimeraRules.POSE_NONE);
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
        float pounceVol = "cat".equals(kind) ? 0.72F : 1.0F;
        float pouncePitch = "cat".equals(kind) ? (0.94F + mob.getRandom().nextFloat() * 0.14F) : 1.0F;
        mob.playSound(MutantContent.sound(mob.getType(), "attack"), pounceVol, pouncePitch);
        if (mob.doHurtTarget(target)) {
            target.knockback(0.45D, mob.getX() - target.getX(), mob.getZ() - target.getZ());
            if ("pseudodog".equals(kind)) {
                target.setSprinting(false);
                target.addEffect(new MobEffectInstance(
                        MobEffects.MOVEMENT_SLOWDOWN, PackMutantRules.PSEUDODOG_LUNGE_SLOW_TICKS, 0, false, false, false));
            } else if ("cat".equals(kind)) {
                startDiagonalDart(target.position(), PackMutantRules.CAT_DART_DISTANCE, PackMutantRules.CAT_DART_MAX_TICKS);
            }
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
        if (mob.isAttacking() || now < slamReadyAt || now < attackReadyAt || !mob.onGround() || !target.isAlive()) {
            return false;
        }
        double horizDist = Math.sqrt(horizontalDistSqr(target));
        double dy = target.getY() - mob.getY();
        boolean visible = CombatPerception.visible(mob, target);
        boolean enraged = mob.isPseudogiantEnraged();
        if (!PseudogiantRules.canStartSlam(horizDist, dy, visible, enraged)) return false;
        slamReadyAt = now + PseudogiantRules.slamCooldown(enraged);
        // Telegraph the upcoming stomp with a deep low roar so attentive players can jump over the wave.
        mob.playSound(MutantContent.sound(mob.getType(), "idle"), 1.65F, 0.58F);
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
                float atkVol = "cat".equals(kind) ? 0.74F : 1.0F;
                float atkPitch = "cat".equals(kind) ? (0.94F + mob.getRandom().nextFloat() * 0.14F) : 1.0F;
                mob.playSound(MutantContent.sound(mob.getType(), "attack"), atkVol, atkPitch);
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
        if ("chimera".equals(kind)) {
            chPendingEvade = true;
        }
        if ("cat".equals(kind)) {
            startDiagonalDart(target.position(), PackMutantRules.CAT_DART_DISTANCE, PackMutantRules.CAT_DART_MAX_TICKS);
        }
        if (chargeImpact) {
            target.knockback(1.1, mob.getX() - target.getX(), mob.getZ() - target.getZ());
            target.setSprinting(false);
        }
        if ("tushkan".equals(kind)) {
            long swarmCount = pack.stream().filter(k -> k.isAlive() && !k.isRemoved()).count();
            if (swarmCount >= PackMutantRules.TUSHKAN_SWARM_MIN_PACK) {
                target.setSprinting(false);
                target.addEffect(new MobEffectInstance(
                        MobEffects.MOVEMENT_SLOWDOWN, PackMutantRules.TUSHKAN_ANKLE_SLOW_TICKS, 0, false, false, false));
            }
        }
        if ("pseudogigant".equals(kind)) {
            target.knockback(0.85D, mob.getX() - target.getX(), mob.getZ() - target.getZ());
            target.setDeltaMovement(target.getDeltaMovement().add(0.0D, 0.24D, 0.0D));
            target.hurtMarked = true;
        }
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
