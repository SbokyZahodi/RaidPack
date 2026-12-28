package com.raidpack.anomalies.roaming;

import com.raidpack.anomalies.AnomalyReactionMotion;
import com.raidpack.anomalies.AnomalyType;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.Vec3;

/**
 * Server-side simulation for the Ball Lightning (Шаровая молния) roaming predator anomaly.
 *
 * <p>Direct, immediately readable pursuit predator:
 * patrols eerily over its territory, locks on with a crisp electrical telegraph,
 * pursues relentlessly faster than walking speed but slower than sprinting (so running
 * away always opens distance and breaks the lock past 32 blocks or broken LOS past 22 blocks),
 * glides over low obstacles and curves around trees/walls, discharges a heavy electric shock
 * on contact, and enters a visible dimmed cooldown window to prevent stun-locking.</p>
 */
public final class BallLightningBehavior implements RoamingAnomalyBehavior {
    /** Vanilla player walk speed is ~0.215 blocks/tick; sprint speed is ~0.280 blocks/tick. */
    public static final double PATROL_SPEED = 0.115D;
    public static final double CHASE_SPEED = 0.228D;
    public static final double SEARCH_SPEED = 0.075D;
    public static final double COOLDOWN_SPEED = 0.095D;

    public static final double BASE_HOVER_HEIGHT = 1.38D;
    public static final double STEP_UP_HEIGHT = 1.6D;

    public static final double DETECT_LOS_RANGE = 24.0D;
    public static final double DETECT_CLOSE_RANGE = 14.0D;
    public static final double ESCAPE_HARD_RANGE = 32.0D;
    public static final double ESCAPE_LOS_RANGE = 22.0D;
    public static final int ESCAPE_NO_LOS_TICKS = 50;

    public static final int TELEGRAPH_TICKS = 14;
    public static final int STRIKE_HOLD_TICKS = 6;
    public static final int SEARCH_TICKS = 30;
    public static final int SEARCH_REACQUIRE_GRACE_TICKS = 12;
    public static final double SEARCH_REACQUIRE_RANGE = 12.0D;
    public static final int COOLDOWN_TICKS = 45;

    public static final double STRIKE_REACH_MARGIN = 0.55D;
    public static final double CLOSE_DISCHARGE_RANGE = 6.0D;
    public static final int CLOSE_DISCHARGE_INTERVAL = 11;

    private static final double OBSTACLE_STEER_TICKS = 12.0D;

    /** Pure deterministic phase transition result used by both server ticks and unit tests. */
    public record TransitionResult(
            RoamingPhase nextPhase,
            int nextDurationTicks,
            boolean clearTarget,
            boolean triggerStrike,
            boolean emitTelegraph,
            boolean emitCloseDischarge,
            int nextNoLosTicks,
            int nextCloseDischargeCooldown,
            float intensity,
            float secondaryMetric
    ) {
    }

    @Override
    public RoamingAnomalyType type() {
        return RoamingAnomalyType.BALL_LIGHTNING;
    }

    @Override
    public void onSpawn(ServerLevel level, RoamingAnomalyInstance instance) {
        double initialAngle = ((instance.seed() & 0xFFFFL) / (double) 0xFFFFL) * Math.PI * 2.0D;
        instance.setPhase(RoamingPhase.PATROL, 0);
        instance.setIntensity(0.28F);
        instance.setSecondaryMetric(0.0F);
        instance.setAuxCounter(0);
        instance.setCustomDouble0(initialAngle);
        instance.setCustomDouble1(0.0D);
        instance.setCustomDouble2(1.0D);
        instance.setCustomDouble3(0.0D);
        instance.setCustomInt0(0);
        instance.setCustomInt1(0);
        instance.setCustomInt2(35);
        instance.setCustomVec0(instance.pos());
        instance.setCustomVec1(Vec3.ZERO);
    }

    @Override
    public void tick(ServerLevel level, RoamingAnomalyInstance instance, Context ctx) {
        RoamingPhase phase = instance.phase();
        ServerPlayer target = null;
        double targetDist = Double.POSITIVE_INFINITY;
        boolean hasLos = false;

        if (phase == RoamingPhase.PATROL) {
            TargetSighting sighting = findBestTarget(level, instance, ctx, DETECT_LOS_RANGE, DETECT_CLOSE_RANGE);
            if (sighting != null) {
                target = sighting.player();
                targetDist = sighting.distance();
                hasLos = sighting.hasLineOfSight();
            }
        } else if (phase == RoamingPhase.SEARCH) {
            TargetSighting sighting = findBestTarget(level, instance, ctx, SEARCH_REACQUIRE_RANGE, 0.0D);
            if (sighting != null) {
                target = sighting.player();
                targetDist = sighting.distance();
                hasLos = sighting.hasLineOfSight();
            }
        } else if (phase == RoamingPhase.TELEGRAPH || phase == RoamingPhase.HUNT) {
            target = ctx.findValidTarget(instance.targetUuid());
            if (target != null) {
                targetDist = distanceToTargetBody(instance.pos(), target);
                hasLos = RoamingAnomalyPhysics.hasLineOfSight(level, instance.pos(), target);
            }
        }

        TransitionResult step = evaluatePhaseStep(
                phase,
                instance.phaseTicks(),
                instance.radius(),
                target != null,
                targetDist,
                hasLos,
                instance.customInt0(),
                instance.customInt1());

        instance.setCustomInt0(step.nextNoLosTicks());
        instance.setCustomInt1(step.nextCloseDischargeCooldown());
        instance.setIntensity(step.intensity());
        instance.setSecondaryMetric(step.secondaryMetric());

        if (step.clearTarget()) {
            instance.clearTarget();
        }

        if (step.emitTelegraph() && target != null) {
            instance.setTarget(target.getUUID(), target.getId());
            instance.setCustomVec0(target.position());
            instance.setPhase(step.nextPhase(), step.nextDurationTicks());
            Vec3 dir = directionHorizontal(instance.pos(), target.position());
            ctx.emitEvent(instance, RoamingEventKind.TELEGRAPH_PULSE, instance.pos(), dir, 0.92F);
            ctx.playSound(instance.pos(), type().telegraphSoundId(),
                    1.05F, 0.96F + level.random.nextFloat() * 0.08F);
            return;
        }

        if (step.triggerStrike() && target != null) {
            performStrike(level, instance, target, ctx, step);
            return;
        }

        if (step.nextPhase() != phase) {
            if (step.nextPhase() == RoamingPhase.COOLDOWN) {
                ctx.emitEvent(instance, RoamingEventKind.PHASE_SHIFT, instance.pos(), Vec3.ZERO, 0.45F);
            }
            instance.setPhase(step.nextPhase(), step.nextDurationTicks());
            phase = step.nextPhase();
        }

        if (step.emitCloseDischarge() && target != null) {
            Vec3 aimDir = directionToTargetBody(instance.pos(), target);
            instance.setAuxCounter(instance.auxCounter() + 1);
            ctx.emitEvent(instance, RoamingEventKind.DISCHARGE, instance.pos(), aimDir, 0.72F);
        }

        // Advance phase-specific locomotion and hover motion.
        double hoverHeight = computeHoverHeight(phase, level.getGameTime(), instance.seed());
        switch (phase) {
            case PATROL -> tickPatrolMove(level, instance, hoverHeight);
            case TELEGRAPH -> tickTelegraphMove(level, instance, target, hoverHeight);
            case HUNT -> tickHuntMove(level, instance, target, hoverHeight);
            case STRIKE -> tickStrikeMove(level, instance, hoverHeight);
            case SEARCH -> tickSearchMove(level, instance, hoverHeight);
            case COOLDOWN -> tickCooldownMove(level, instance, hoverHeight);
        }
    }

    /**
     * Pure state-machine evaluation for Ball Lightning's lifecycle:
     * PATROL -> TELEGRAPH -> HUNT -> (STRIKE -> COOLDOWN -> PATROL | SEARCH -> PATROL).
     */
    public static TransitionResult evaluatePhaseStep(
            RoamingPhase phase,
            int phaseTicks,
            float radius,
            boolean hasValidTarget,
            double targetDist,
            boolean hasLineOfSight,
            int noLosTicks,
            int closeDischargeCooldown) {
        return switch (phase) {
            case PATROL -> {
                if (hasValidTarget && shouldDetect(targetDist, hasLineOfSight)) {
                    yield new TransitionResult(
                            RoamingPhase.TELEGRAPH, TELEGRAPH_TICKS,
                            false, false, true, false,
                            0, CLOSE_DISCHARGE_INTERVAL / 2,
                            0.62F, 0.75F);
                }
                yield new TransitionResult(
                        RoamingPhase.PATROL, 0,
                        false, false, false, false,
                        0, 0,
                        0.28F, 0.0F);
            }
            case TELEGRAPH -> {
                if (!hasValidTarget || targetDist > ESCAPE_HARD_RANGE) {
                    yield new TransitionResult(
                            RoamingPhase.PATROL, 0,
                            true, false, false, false,
                            0, 0,
                            0.28F, 0.0F);
                }
                if (phaseTicks >= TELEGRAPH_TICKS) {
                    yield new TransitionResult(
                            RoamingPhase.HUNT, 0,
                            false, false, false, false,
                            hasLineOfSight ? 0 : 1, CLOSE_DISCHARGE_INTERVAL / 2,
                            computeChaseIntensity(targetDist), computeProximityMetric(targetDist));
                }
                float progress = clamp01(phaseTicks / (float) TELEGRAPH_TICKS);
                yield new TransitionResult(
                        RoamingPhase.TELEGRAPH, TELEGRAPH_TICKS,
                        false, false, false, false,
                        0, closeDischargeCooldown,
                        0.58F + 0.38F * progress, 0.65F + 0.35F * progress);
            }
            case HUNT -> {
                if (!hasValidTarget) {
                    yield new TransitionResult(
                            RoamingPhase.SEARCH, SEARCH_TICKS,
                            true, false, false, false,
                            0, 0,
                            0.52F, 0.15F);
                }
                int nextNoLos = hasLineOfSight ? 0 : noLosTicks + 1;
                if (shouldEscape(targetDist, hasLineOfSight, nextNoLos)) {
                    yield new TransitionResult(
                            RoamingPhase.SEARCH, SEARCH_TICKS,
                            true, false, false, false,
                            0, 0,
                            0.50F, 0.12F);
                }
                if (shouldStrike(targetDist, radius)) {
                    yield new TransitionResult(
                            RoamingPhase.STRIKE, STRIKE_HOLD_TICKS,
                            false, true, false, false,
                            0, CLOSE_DISCHARGE_INTERVAL,
                            1.0F, 1.0F);
                }
                boolean discharge = false;
                int nextDischargeCd = Math.max(0, closeDischargeCooldown - 1);
                if (targetDist < CLOSE_DISCHARGE_RANGE && closeDischargeCooldown <= 0) {
                    discharge = true;
                    nextDischargeCd = CLOSE_DISCHARGE_INTERVAL;
                }
                yield new TransitionResult(
                        RoamingPhase.HUNT, 0,
                        false, false, false, discharge,
                        nextNoLos, nextDischargeCd,
                        computeChaseIntensity(targetDist), computeProximityMetric(targetDist));
            }
            case STRIKE -> {
                if (phaseTicks >= STRIKE_HOLD_TICKS) {
                    yield new TransitionResult(
                            RoamingPhase.COOLDOWN, COOLDOWN_TICKS,
                            true, false, false, false,
                            0, 0,
                            0.16F, 0.0F);
                }
                float progress = clamp01(phaseTicks / (float) STRIKE_HOLD_TICKS);
                yield new TransitionResult(
                        RoamingPhase.STRIKE, STRIKE_HOLD_TICKS,
                        false, false, false, false,
                        0, CLOSE_DISCHARGE_INTERVAL,
                        1.0F - 0.18F * progress, 1.0F);
            }
            case SEARCH -> {
                if (hasValidTarget
                        && phaseTicks >= SEARCH_REACQUIRE_GRACE_TICKS
                        && targetDist <= SEARCH_REACQUIRE_RANGE
                        && hasLineOfSight) {
                    yield new TransitionResult(
                            RoamingPhase.TELEGRAPH, TELEGRAPH_TICKS,
                            false, false, true, false,
                            0, CLOSE_DISCHARGE_INTERVAL / 2,
                            0.62F, 0.75F);
                }
                if (phaseTicks >= SEARCH_TICKS) {
                    yield new TransitionResult(
                            RoamingPhase.PATROL, 0,
                            true, false, false, false,
                            0, 0,
                            0.28F, 0.0F);
                }
                float progress = clamp01(phaseTicks / (float) SEARCH_TICKS);
                yield new TransitionResult(
                        RoamingPhase.SEARCH, SEARCH_TICKS,
                        false, false, false, false,
                        0, 0,
                        0.52F - 0.24F * progress, 0.18F * (1.0F - progress));
            }
            case COOLDOWN -> {
                if (phaseTicks >= COOLDOWN_TICKS) {
                    yield new TransitionResult(
                            RoamingPhase.PATROL, 0,
                            true, false, false, false,
                            0, 0,
                            0.28F, 0.0F);
                }
                float progress = clamp01(phaseTicks / (float) COOLDOWN_TICKS);
                yield new TransitionResult(
                        RoamingPhase.COOLDOWN, COOLDOWN_TICKS,
                        false, false, false, false,
                        0, 0,
                        0.14F + 0.10F * progress, 0.0F);
            }
        };
    }

    /** True if a valid target at {@code distance} is spotted by Ball Lightning. */
    public static boolean shouldDetect(double distance, boolean hasLineOfSight) {
        if (!Double.isFinite(distance) || distance < 0.0D) {
            return false;
        }
        return distance <= DETECT_CLOSE_RANGE || (distance <= DETECT_LOS_RANGE && hasLineOfSight);
    }

    /** True if the chased player has successfully broken Ball Lightning's lock. */
    public static boolean shouldEscape(double distance, boolean hasLineOfSight, int noLosTicks) {
        if (!Double.isFinite(distance)) {
            return true;
        }
        if (distance > ESCAPE_HARD_RANGE) {
            return true;
        }
        return !hasLineOfSight && distance > ESCAPE_LOS_RANGE && noLosTicks > ESCAPE_NO_LOS_TICKS;
    }

    /** True if the orb is within contact discharge distance of its target. */
    public static boolean shouldStrike(double distance, float radius) {
        return Double.isFinite(distance) && distance <= radius + STRIKE_REACH_MARGIN;
    }

    /** Normalized [0..1] chase intensity increasing as the orb closes on prey. */
    public static float computeChaseIntensity(double distance) {
        float close = computeProximityMetric(distance);
        return clamp01(0.74F + 0.24F * close);
    }

    /** Normalized [0..1] proximity tension used for forward whip-arcs and chase crackle volume. */
    public static float computeProximityMetric(double distance) {
        if (!Double.isFinite(distance)) {
            return 0.0F;
        }
        return clamp01((float) ((16.0D - distance) / 12.0D));
    }

    /** Computes gentle vertical hovering height above ground for the given phase and tick. */
    public static double computeHoverHeight(RoamingPhase phase, long gameTime, long seed) {
        double phaseOff = (seed & 1023L) * 0.013D;
        return switch (phase) {
            case PATROL -> BASE_HOVER_HEIGHT + 0.16D * Math.sin(gameTime * 0.11D + phaseOff);
            case TELEGRAPH -> 1.50D + 0.06D * Math.sin(gameTime * 0.35D + phaseOff);
            case HUNT -> 1.34D + 0.10D * Math.sin(gameTime * 0.24D + phaseOff);
            case STRIKE -> 1.44D;
            case SEARCH -> 1.42D + 0.14D * Math.sin(gameTime * 0.14D + phaseOff);
            case COOLDOWN -> 1.12D + 0.08D * Math.sin(gameTime * 0.09D + phaseOff);
        };
    }

    /**
     * Chooses a consistent tangential steering sign (+1 or -1) around an obstacle wall normal
     * so Ball Lightning cleanly curves around tree trunks and corners without oscillating.
     */
    public static double chooseSteerSign(Vec3 desiredDir, Vec3 wallNormal, double previousSign) {
        double nLen = Math.hypot(wallNormal.x, wallNormal.z);
        if (nLen < 1.0E-5D) {
            return previousSign < 0.0D ? -1.0D : 1.0D;
        }
        double nx = wallNormal.x / nLen;
        double nz = wallNormal.z / nLen;
        // Tangent +1 is (-nz, 0, nx)
        double dotPos = desiredDir.x * (-nz) + desiredDir.z * nx;
        if (Math.abs(dotPos) < 0.12D) {
            return previousSign < 0.0D ? -1.0D : 1.0D;
        }
        return dotPos >= 0.0D ? 1.0D : -1.0D;
    }

    /**
     * Computes a normalized horizontal steering vector blending {@code desiredDir} smoothly
     * around an obstacle with surface normal {@code wallNormal}.
     */
    public static Vec3 computeObstacleAvoidanceDir(Vec3 desiredDir, Vec3 wallNormal,
                                                   double steerSign, double blend) {
        double dLen = Math.hypot(desiredDir.x, desiredDir.z);
        double dx = dLen > 1.0E-5D ? desiredDir.x / dLen : 1.0D;
        double dz = dLen > 1.0E-5D ? desiredDir.z / dLen : 0.0D;

        double nLen = Math.hypot(wallNormal.x, wallNormal.z);
        if (nLen < 1.0E-5D || blend <= 0.0D) {
            return new Vec3(dx, 0.0D, dz);
        }
        double nx = wallNormal.x / nLen;
        double nz = wallNormal.z / nLen;
        double sign = steerSign < 0.0D ? -1.0D : 1.0D;

        // Tangent around obstacle plus slight outward push to clear tree trunks cleanly.
        double tx = -nz * sign + nx * 0.24D;
        double tz = nx * sign + nz * 0.24D;
        double tLen = Math.hypot(tx, tz);
        if (tLen > 1.0E-5D) {
            tx /= tLen;
            tz /= tLen;
        }

        double b = Math.max(0.0D, Math.min(1.0D, blend));
        double rx = dx * (1.0D - b) + tx * b;
        double rz = dz * (1.0D - b) + tz * b;
        double rLen = Math.hypot(rx, rz);
        if (rLen < 1.0E-5D) {
            return new Vec3(tx, 0.0D, tz);
        }
        return new Vec3(rx / rLen, 0.0D, rz / rLen);
    }

    private void performStrike(ServerLevel level, RoamingAnomalyInstance instance,
                               ServerPlayer target, Context ctx, TransitionResult step) {
        Vec3 orbPos = instance.pos();
        Vec3 toTarget = directionToTargetBody(orbPos, target);
        Vec3 awayHoriz = directionHorizontal(orbPos, target.position());

        RoamingAnomalyPhysics.dealAnomalyDamage(level, target, type(), type().baseDamage());
        target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 28, 1, false, false, false));
        target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 40, 0, false, false, false));

        Vec3 knockback = new Vec3(awayHoriz.x * 0.78D, 0.30D, awayHoriz.z * 0.78D);
        RoamingAnomalyPhysics.addEntityMotion(target, knockback);
        ctx.triggerPlayerReaction(target, AnomalyType.ELECTRA, AnomalyReactionMotion.PHASE_HIT);

        instance.setAuxCounter(instance.auxCounter() + 1);
        instance.setPhase(step.nextPhase(), step.nextDurationTicks());
        // Drift slightly opposite to the struck target during the upcoming cooldown window.
        instance.setCustomVec1(new Vec3(-awayHoriz.x, 0.0D, -awayHoriz.z));
        instance.setCustomDouble3(0.0D);

        ctx.emitEvent(instance, RoamingEventKind.STRIKE, orbPos, toTarget, 1.20F);
        ctx.playSound(orbPos, type().strikeSoundId(),
                1.25F, 0.94F + level.random.nextFloat() * 0.12F);
    }

    private void tickPatrolMove(ServerLevel level, RoamingAnomalyInstance instance, double hoverHeight) {
        int turnCd = instance.customInt2() - 1;
        double angle = instance.customDouble0();
        if (turnCd <= 0) {
            angle += (level.random.nextDouble() - 0.5D) * 1.15D;
            turnCd = 32 + level.random.nextInt(44);
        }
        instance.setCustomInt2(turnCd);

        Vec3 home = instance.homePos();
        Vec3 pos = instance.pos();
        double dxHome = home.x - pos.x;
        double dzHome = home.z - pos.z;
        double distHome = Math.hypot(dxHome, dzHome);
        boolean outsideBoundary = !RoamingAnomalyPhysics.insideBoundary(level, instance.boundaryId(), pos.x, pos.z);
        boolean inSafe = RoamingAnomalyPhysics.isInProtectedZone(level, pos.x, pos.z);

        Vec3 desiredDir;
        if (outsideBoundary || inSafe || distHome > instance.leashRadius() * 0.85D) {
            double toHomeAngle = Math.atan2(dzHome, dxHome);
            angle = lerpAngle(angle, toHomeAngle, 0.22D);
            desiredDir = new Vec3(Math.cos(angle), 0.0D, Math.sin(angle));
        } else {
            desiredDir = new Vec3(Math.cos(angle), 0.0D, Math.sin(angle));
        }

        Vec3 desiredVel = blendVelocity(instance.vel(), desiredDir.scale(PATROL_SPEED), 0.16D);
        RoamingAnomalyPhysics.CollisionResult res = RoamingAnomalyPhysics.moveHorizontalWithCollision(
                level, pos, desiredVel, instance.radius(), STEP_UP_HEIGHT, hoverHeight, false, 0.0D);
        if (res.hitWall()) {
            double sign = chooseSteerSign(desiredDir, res.wallNormal(), instance.customDouble2());
            Vec3 steered = computeObstacleAvoidanceDir(desiredDir, res.wallNormal(), sign, 0.85D);
            angle = Math.atan2(steered.z, steered.x);
            instance.setCustomDouble2(sign);
            instance.moveTo(res.pos(), steered.scale(PATROL_SPEED * 0.75D));
        } else {
            instance.moveTo(res.pos(), res.vel());
        }
        instance.setCustomDouble0(angle);
    }

    private void tickTelegraphMove(ServerLevel level, RoamingAnomalyInstance instance,
                                   ServerPlayer target, double hoverHeight) {
        Vec3 pos = instance.pos();
        Vec3 vel = instance.vel().scale(0.72D);
        if (target != null) {
            instance.setCustomVec0(target.position());
            Vec3 toTarget = directionHorizontal(pos, target.position());
            vel = blendVelocity(vel, toTarget.scale(0.045D), 0.25D);
        }
        RoamingAnomalyPhysics.CollisionResult res = RoamingAnomalyPhysics.moveHorizontalWithCollision(
                level, pos, vel, instance.radius(), STEP_UP_HEIGHT, hoverHeight, false, 0.0D);
        instance.moveTo(res.pos(), res.vel());
    }

    private void tickHuntMove(ServerLevel level, RoamingAnomalyInstance instance,
                              ServerPlayer target, double hoverHeight) {
        if (target == null) {
            return;
        }
        Vec3 pos = instance.pos();
        instance.setCustomVec0(target.position());

        Vec3 toTarget = directionHorizontal(pos, target.position());
        double steerTicks = instance.customDouble3();
        Vec3 moveDir = toTarget;
        if (steerTicks > 0.0D) {
            double blend = Mth.clamp(steerTicks / OBSTACLE_STEER_TICKS, 0.0D, 1.0D) * 0.78D;
            moveDir = computeObstacleAvoidanceDir(toTarget, instance.customVec1(), instance.customDouble2(), blend);
            instance.setCustomDouble3(Math.max(0.0D, steerTicks - 1.0D));
        }

        // Prevent chasing inside protected safe/extraction zones.
        Vec3 probeNext = pos.add(moveDir.scale(CHASE_SPEED * 2.0D));
        if (RoamingAnomalyPhysics.isInProtectedZone(level, probeNext.x, probeNext.z)) {
            instance.clearTarget();
            instance.setPhase(RoamingPhase.SEARCH, SEARCH_TICKS);
            instance.setVel(instance.vel().scale(0.4D));
            return;
        }

        Vec3 desiredVel = blendVelocity(instance.vel(), moveDir.scale(CHASE_SPEED), 0.28D);
        RoamingAnomalyPhysics.CollisionResult res = RoamingAnomalyPhysics.moveHorizontalWithCollision(
                level, pos, desiredVel, instance.radius(), STEP_UP_HEIGHT, hoverHeight, false, 0.0D);

        if (res.hitWall()) {
            double sign = chooseSteerSign(toTarget, res.wallNormal(), instance.customDouble2());
            Vec3 avoid = computeObstacleAvoidanceDir(toTarget, res.wallNormal(), sign, 0.88D);
            instance.setCustomDouble2(sign);
            instance.setCustomDouble3(OBSTACLE_STEER_TICKS);
            instance.setCustomVec1(res.wallNormal());
            // Keep smooth gliding momentum along the tangent around the tree/wall.
            Vec3 slideVel = avoid.scale(CHASE_SPEED * 0.85D);
            instance.moveTo(res.pos(), slideVel);
        } else {
            instance.moveTo(res.pos(), res.vel());
        }
    }

    private void tickStrikeMove(ServerLevel level, RoamingAnomalyInstance instance, double hoverHeight) {
        Vec3 damp = instance.vel().scale(0.60D);
        RoamingAnomalyPhysics.CollisionResult res = RoamingAnomalyPhysics.moveHorizontalWithCollision(
                level, instance.pos(), damp, instance.radius(), STEP_UP_HEIGHT, hoverHeight, false, 0.0D);
        instance.moveTo(res.pos(), res.vel());
    }

    private void tickSearchMove(ServerLevel level, RoamingAnomalyInstance instance, double hoverHeight) {
        Vec3 pos = instance.pos();
        Vec3 lastKnown = instance.customVec0();
        double dist = Math.hypot(lastKnown.x - pos.x, lastKnown.z - pos.z);
        Vec3 desiredVel;
        if (dist > 1.2D) {
            Vec3 dir = directionHorizontal(pos, lastKnown);
            desiredVel = blendVelocity(instance.vel(), dir.scale(SEARCH_SPEED), 0.16D);
        } else {
            double angle = instance.customDouble0() + 0.09D;
            instance.setCustomDouble0(angle);
            desiredVel = blendVelocity(instance.vel(),
                    new Vec3(Math.cos(angle) * SEARCH_SPEED * 0.65D, 0.0D, Math.sin(angle) * SEARCH_SPEED * 0.65D),
                    0.18D);
        }
        RoamingAnomalyPhysics.CollisionResult res = RoamingAnomalyPhysics.moveHorizontalWithCollision(
                level, pos, desiredVel, instance.radius(), STEP_UP_HEIGHT, hoverHeight, false, 0.0D);
        instance.moveTo(res.pos(), res.vel());
    }

    private void tickCooldownMove(ServerLevel level, RoamingAnomalyInstance instance, double hoverHeight) {
        Vec3 pos = instance.pos();
        Vec3 driftDir = instance.customVec1();
        if (Math.hypot(driftDir.x, driftDir.z) < 0.05D) {
            driftDir = directionHorizontal(pos, instance.homePos());
        }
        double distHome = Math.hypot(instance.homePos().x - pos.x, instance.homePos().z - pos.z);
        if (distHome > instance.leashRadius()) {
            driftDir = directionHorizontal(pos, instance.homePos());
        }
        float decay = 1.0F - clamp01(instance.phaseTicks() / (float) COOLDOWN_TICKS) * 0.45F;
        Vec3 desiredVel = blendVelocity(instance.vel(), driftDir.scale(COOLDOWN_SPEED * decay), 0.14D);
        RoamingAnomalyPhysics.CollisionResult res = RoamingAnomalyPhysics.moveHorizontalWithCollision(
                level, pos, desiredVel, instance.radius(), STEP_UP_HEIGHT, hoverHeight, false, 0.0D);
        instance.moveTo(res.pos(), res.vel());
    }

    private record TargetSighting(ServerPlayer player, double distance, boolean hasLineOfSight) {
    }

    private static TargetSighting findBestTarget(ServerLevel level, RoamingAnomalyInstance instance,
                                                 Context ctx, double losRange, double closeRange) {
        TargetSighting best = null;
        double maxRange = Math.max(losRange, closeRange);
        Vec3 pos = instance.pos();
        for (ServerPlayer player : ctx.validPlayers()) {
            double dist = distanceToTargetBody(pos, player);
            if (dist > maxRange) {
                continue;
            }
            if (best != null && dist >= best.distance()) {
                continue;
            }
            boolean closeEnough = closeRange > 0.0D && dist <= closeRange;
            boolean hasLos = RoamingAnomalyPhysics.hasLineOfSight(level, pos, player);
            if (closeEnough || (dist <= losRange && hasLos)) {
                best = new TargetSighting(player, dist, hasLos);
            }
        }
        return best;
    }

    private static double distanceToTargetBody(Vec3 orbPos, ServerPlayer target) {
        double dx = target.getX() - orbPos.x;
        double dy = (target.getY() + target.getBbHeight() * 0.55D) - orbPos.y;
        double dz = target.getZ() - orbPos.z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static Vec3 directionToTargetBody(Vec3 orbPos, ServerPlayer target) {
        double dx = target.getX() - orbPos.x;
        double dy = (target.getY() + target.getBbHeight() * 0.55D) - orbPos.y;
        double dz = target.getZ() - orbPos.z;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        return len > 1.0E-5D ? new Vec3(dx / len, dy / len, dz / len) : new Vec3(1.0D, 0.0D, 0.0D);
    }

    private static Vec3 directionHorizontal(Vec3 from, Vec3 to) {
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        double len = Math.hypot(dx, dz);
        return len > 1.0E-5D ? new Vec3(dx / len, 0.0D, dz / len) : new Vec3(1.0D, 0.0D, 0.0D);
    }

    private static Vec3 blendVelocity(Vec3 current, Vec3 desired, double alpha) {
        return new Vec3(
                current.x + (desired.x - current.x) * alpha,
                0.0D,
                current.z + (desired.z - current.z) * alpha);
    }

    private static double lerpAngle(double a, double b, double t) {
        double diff = Math.atan2(Math.sin(b - a), Math.cos(b - a));
        return a + diff * t;
    }

    private static float clamp01(float v) {
        return v < 0.0F ? 0.0F : Math.min(1.0F, v);
    }
}
