package com.raidpack.anomalies.roaming;

import com.raidpack.anomalies.AnomalyReactionMotion;
import com.raidpack.anomalies.AnomalyType;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Катун (Katun — Gravitational Bubble) roaming predator behavior.
 *
 * <p>Indestructible rolling sphere of distorted air that patrols calmly until a player
 * comes within ~20 blocks, then executes a readable 3-pass assault rhythm:
 * short inward-compression telegraph -> fast rolling pass with gentle mid-pass steering
 * and elastic billiard-ball wall/tree/rock ricochets -> brief pause -> repeat up to 3 passes
 * -> mandatory safe 5.5-second cooldown window where lensing fades, orbiting debris drops,
 * and contact deals zero damage or knockback.</p>
 */
public final class KatunBehavior implements RoamingAnomalyBehavior {
    public static final double HOVER_HEIGHT = 1.15D;
    public static final double COOLDOWN_HOVER_HEIGHT = 0.78D;
    public static final double STEP_UP_HEIGHT = 1.15D;

    public static final double PATROL_DETECT_RANGE = 20.0D;
    public static final double PURSUIT_RETAIN_RANGE = 28.0D;
    public static final double PATROL_SPEED = 0.14D;
    public static final double HUNT_SPEED = 0.52D;
    public static final double RESTITUTION = 0.96D;
    /** Gentle curving (~1.8 deg/tick) — feels alive while keeping sidestepping reliable. */
    public static final double MAX_STEER_RAD_PER_TICK = 0.032D;

    public static final int MAX_PASSES = 3;
    public static final int TELEGRAPH_TICKS = 20;
    public static final int TELEGRAPH_AIM_LOCK_TICK = 15;
    public static final int HUNT_TICKS = 42;
    public static final int INTER_PASS_PAUSE_TICKS = 10;
    public static final int COOLDOWN_TICKS = 110;
    public static final int BOUNCE_CUE_COOLDOWN_TICKS = 4;
    public static final int POST_BOUNCE_STEER_GRACE_TICKS = 5;

    public static final double CONTACT_HORIZONTAL_MARGIN = 0.55D;
    public static final float COOLDOWN_IDLE_INTENSITY = 0.08F;
    public static final float PATROL_INTENSITY = 0.28F;

    /** Pure pass-completion outcome for deterministic state-machine verification. */
    public enum PassOutcome {
        INTER_PASS_PAUSE,
        MANDATORY_COOLDOWN,
        RETURN_TO_PATROL
    }

    @Override
    public RoamingAnomalyType type() {
        return RoamingAnomalyType.KATUN;
    }

    @Override
    public void onSpawn(ServerLevel level, RoamingAnomalyInstance instance) {
        instance.setPhase(RoamingPhase.PATROL, 0);
        instance.setAuxCounter(0);
        instance.setIntensity(PATROL_INTENSITY);
        instance.setSecondaryMetric(0.0F);
        instance.clearTarget();

        double initAngle = ((instance.seed() & 0xFFFFL) / 65536.0D) * Math.PI * 2.0D;
        instance.setCustomDouble0(initAngle);
        instance.setCustomDouble1(PATROL_SPEED);
        instance.setCustomInt0(100); // ticksSinceLastBounce
        instance.setCustomInt1(0);   // passHitFlag
        instance.setCustomInt2(45);  // patrolTurnTicks
        instance.setCustomInt3(0);   // ambientTick
        instance.setCustomVec0(new Vec3(Math.cos(initAngle), 0.0D, Math.sin(initAngle)));
        instance.setCustomVec1(Vec3.ZERO);
    }

    @Override
    public void tick(ServerLevel level, RoamingAnomalyInstance instance, Context ctx) {
        instance.setCustomInt0(Math.min(1000, instance.customInt0() + 1));
        instance.setCustomInt3(instance.customInt3() + 1);

        switch (instance.phase()) {
            case PATROL -> tickPatrol(level, instance, ctx);
            case TELEGRAPH -> tickTelegraph(level, instance, ctx);
            case HUNT -> tickHunt(level, instance, ctx);
            case SEARCH, STRIKE -> tickInterPassPause(level, instance, ctx);
            case COOLDOWN -> tickCooldown(level, instance, ctx);
        }
    }

    private void tickPatrol(ServerLevel level, RoamingAnomalyInstance instance, Context ctx) {
        ServerPlayer target = findNearestTarget(level, instance, ctx.validPlayers(), PATROL_DETECT_RANGE, true);
        if (target != null) {
            startTelegraph(instance, target, 1, ctx);
            return;
        }

        double angle = instance.customDouble0();
        int turnTicks = instance.customInt2() - 1;
        Vec3 pos = instance.pos();
        Vec3 home = instance.homePos();
        double dxHome = home.x - pos.x;
        double dzHome = home.z - pos.z;
        double homeDistSqr = dxHome * dxHome + dzHome * dzHome;
        double softLeash = instance.leashRadius() * 0.85D;

        boolean outsideArea = homeDistSqr > softLeash * softLeash
                || !RoamingAnomalyPhysics.insideBoundary(level, instance.boundaryId(), pos.x, pos.z)
                || RoamingAnomalyPhysics.isInProtectedZone(level, pos.x, pos.z);

        if (outsideArea && homeDistSqr > 1.0D) {
            Vec3 currentDir = new Vec3(Math.cos(angle), 0.0D, Math.sin(angle));
            Vec3 toHome = new Vec3(dxHome, 0.0D, dzHome);
            Vec3 steered = steerHorizontalDirection(currentDir, toHome, 0.14D);
            angle = Math.atan2(steered.z, steered.x);
            turnTicks = 25;
        } else if (turnTicks <= 0) {
            angle += (level.random.nextDouble() - 0.5D) * 1.15D;
            turnTicks = 45 + level.random.nextInt(45);
        }
        instance.setCustomInt2(turnTicks);

        Vec3 desiredVel = new Vec3(Math.cos(angle) * PATROL_SPEED, 0.0D, Math.sin(angle) * PATROL_SPEED);
        // Avoid rolling into safe/extraction zones during patrol.
        Vec3 probeNext = pos.add(desiredVel.scale(6.0D));
        if (RoamingAnomalyPhysics.isInProtectedZone(level, probeNext.x, probeNext.z)) {
            angle += Math.PI * 0.72D;
            desiredVel = new Vec3(Math.cos(angle) * PATROL_SPEED, 0.0D, Math.sin(angle) * PATROL_SPEED);
        }

        RoamingAnomalyPhysics.CollisionResult res = RoamingAnomalyPhysics.moveHorizontalWithCollision(
                level, pos, desiredVel, instance.radius(), STEP_UP_HEIGHT, HOVER_HEIGHT, true, 0.90D);
        if (res.hitWall()) {
            double hLen = Math.hypot(res.vel().x, res.vel().z);
            if (hLen > 1.0E-4D) {
                angle = Math.atan2(res.vel().z, res.vel().x);
            } else {
                angle += Math.PI * 0.65D;
            }
        }
        instance.setCustomDouble0(angle);
        instance.setCustomVec0(new Vec3(Math.cos(angle), 0.0D, Math.sin(angle)));
        instance.moveTo(res.pos(), res.vel());

        float nextIntensity = instance.intensity() + (PATROL_INTENSITY - instance.intensity()) * 0.12F;
        instance.setIntensity(nextIntensity);
        instance.setSecondaryMetric(Math.max(0.0F, instance.secondaryMetric() - 0.08F));
    }

    private void startTelegraph(RoamingAnomalyInstance instance, ServerPlayer target, int passNumber, Context ctx) {
        int clampedPass = Math.max(1, Math.min(MAX_PASSES, passNumber));
        instance.setPhase(RoamingPhase.TELEGRAPH, TELEGRAPH_TICKS);
        instance.setAuxCounter(clampedPass);
        instance.setTarget(target.getUUID(), target.getId());
        instance.setCustomInt1(0); // clear per-pass hit flag

        Vec3 aim = horizontalUnitOrDefault(target.position().subtract(instance.pos()), instance.customVec0());
        instance.setCustomVec0(aim);
        instance.setIntensity(0.58F);
        instance.setSecondaryMetric(0.0F);

        float pitch = 0.94F + (clampedPass - 1) * 0.06F;
        ctx.playSound(instance.pos(), "predator_katun_telegraph", 1.15F, pitch);
        ctx.emitEvent(instance, RoamingEventKind.TELEGRAPH_PULSE, instance.pos(), aim, 0.85F + 0.10F * clampedPass);
    }

    private void tickTelegraph(ServerLevel level, RoamingAnomalyInstance instance, Context ctx) {
        ServerPlayer target = resolveActiveTarget(level, instance, ctx, PURSUIT_RETAIN_RANGE);
        if (target == null) {
            if (instance.auxCounter() >= MAX_PASSES) {
                enterCooldown(instance, ctx);
            } else {
                returnToPatrol(instance);
            }
            return;
        }

        // Track target during initial wind-up, then lock heading for the final 5 ticks so sidestepping is fair.
        if (instance.phaseTicks() <= TELEGRAPH_AIM_LOCK_TICK) {
            Vec3 desired = target.position().subtract(instance.pos());
            Vec3 aim = steerHorizontalDirection(instance.customVec0(), desired, 0.28D);
            instance.setCustomVec0(aim);
        }

        // Slow/hover cleanly in place while compressing air inward.
        Vec3 damped = new Vec3(instance.vel().x * 0.74D, 0.0D, instance.vel().z * 0.74D);
        RoamingAnomalyPhysics.CollisionResult res = RoamingAnomalyPhysics.moveHorizontalWithCollision(
                level, instance.pos(), damped, instance.radius(), STEP_UP_HEIGHT, HOVER_HEIGHT, true, 0.85D);
        instance.moveTo(res.pos(), res.vel());

        float progress = instance.phaseProgress();
        instance.setIntensity(0.55F + 0.35F * progress);
        instance.setSecondaryMetric(progress);

        if (instance.phaseTicks() >= instance.phaseDurationTicks()) {
            Vec3 launchDir = horizontalUnitOrDefault(instance.customVec0(), new Vec3(1.0D, 0.0D, 0.0D));
            instance.setPhase(RoamingPhase.HUNT, HUNT_TICKS);
            instance.setCustomInt1(0); // fresh hit allowance for this pass
            instance.setCustomDouble1(HUNT_SPEED);
            instance.setCustomVec0(launchDir);
            instance.setVel(launchDir.scale(HUNT_SPEED));
            instance.setIntensity(0.95F);
            instance.setSecondaryMetric(0.28F);
        }
    }

    private void tickHunt(ServerLevel level, RoamingAnomalyInstance instance, Context ctx) {
        Vec3 pos = instance.pos();
        Vec3 currVel = instance.vel();
        double currSpeed = Math.hypot(currVel.x, currVel.z);
        Vec3 currDir = currSpeed > 1.0E-4D
                ? new Vec3(currVel.x / currSpeed, 0.0D, currVel.z / currSpeed)
                : horizontalUnitOrDefault(instance.customVec0(), new Vec3(1.0D, 0.0D, 0.0D));

        // Gentle mid-pass curving toward the target (paused briefly right after a bounce so ricochets stay crisp).
        ServerPlayer target = ctx.findValidTarget(instance.targetUuid());
        if (target != null && instance.customInt0() > POST_BOUNCE_STEER_GRACE_TICKS) {
            Vec3 toTarget = new Vec3(target.getX() - pos.x, 0.0D, target.getZ() - pos.z);
            double distSqr = toTarget.lengthSqr();
            if (distSqr > 0.25D && distSqr <= PURSUIT_RETAIN_RANGE * PURSUIT_RETAIN_RANGE) {
                Vec3 desiredDir = toTarget.normalize();
                // Only steer gently when the target is not already behind Katun (prevents 180-degree U-turns).
                if (currDir.x * desiredDir.x + currDir.z * desiredDir.z > -0.25D) {
                    currDir = steerHorizontalDirection(currDir, desiredDir, MAX_STEER_RAD_PER_TICK);
                }
            }
        }

        double speed = currSpeed < 0.10D ? HUNT_SPEED : RoamingAnomalyPhysics.lerp(currSpeed, HUNT_SPEED, 0.14D);
        Vec3 desiredVel = currDir.scale(speed);

        // Bounce cleanly off protected safe/extraction zone boundaries so Katun never enters safe zones.
        Vec3 nextProbe = pos.add(desiredVel);
        if (RoamingAnomalyPhysics.isInProtectedZone(level, nextProbe.x, nextProbe.z)) {
            Vec3 normal = new Vec3(-currDir.x, 0.0D, -currDir.z);
            Vec3 reflected = RoamingAnomalyPhysics.reflectHorizontal(desiredVel, normal, RESTITUTION);
            instance.moveTo(pos, reflected);
            instance.setCustomVec0(horizontalUnitOrDefault(reflected, normal));
            handleBounceCue(level, instance, pos, normal, ctx);
        } else {
            RoamingAnomalyPhysics.CollisionResult res = RoamingAnomalyPhysics.moveHorizontalWithCollision(
                    level, pos, desiredVel, instance.radius(), STEP_UP_HEIGHT, HOVER_HEIGHT, true, RESTITUTION);
            instance.moveTo(res.pos(), res.vel());
            if (res.hitWall()) {
                Vec3 reflectedDir = horizontalUnitOrDefault(res.vel(), res.wallNormal());
                instance.setCustomVec0(reflectedDir);
                instance.setCustomVec1(res.wallNormal());
                handleBounceCue(level, instance, res.pos(), res.wallNormal(), ctx);
            } else {
                instance.setCustomVec0(currDir);
            }
        }

        // Decay bounce flash smoothly.
        float bounceFlash = Math.max(0.0F, instance.secondaryMetric() - 0.12F);
        instance.setSecondaryMetric(bounceFlash);
        instance.setIntensity(0.86F + 0.14F * bounceFlash);

        // Contact strike check (max once per pass).
        if (instance.customInt1() == 0 && checkAndApplyContactStrike(level, instance, ctx)) {
            finishPass(instance, ctx, true);
            return;
        }

        if (instance.phaseTicks() >= instance.phaseDurationTicks()) {
            finishPass(instance, ctx, false);
        }
    }

    private void handleBounceCue(ServerLevel level, RoamingAnomalyInstance instance,
                                 Vec3 pos, Vec3 wallNormal, Context ctx) {
        if (!isBounceCueAllowed(instance.customInt0())) {
            return;
        }
        instance.setCustomInt0(0);
        instance.setSecondaryMetric(1.0F);
        Vec3 normal = horizontalUnitOrDefault(wallNormal, new Vec3(1.0D, 0.0D, 0.0D));
        Vec3 impactPos = pos.subtract(normal.scale(instance.radius() * 0.42D));
        float pitch = 0.91F + level.random.nextFloat() * 0.18F;
        ctx.playSound(impactPos, "predator_katun_bounce", 1.18F, pitch);
        ctx.emitEvent(instance, RoamingEventKind.BOUNCE, impactPos, normal, 1.0F);
    }

    private boolean checkAndApplyContactStrike(ServerLevel level, RoamingAnomalyInstance instance, Context ctx) {
        Vec3 pos = instance.pos();
        double reach = instance.radius() + CONTACT_HORIZONTAL_MARGIN;
        AABB box = new AABB(
                pos.x - reach - 0.5D, pos.y - HOVER_HEIGHT - 0.6D, pos.z - reach - 0.5D,
                pos.x + reach + 0.5D, pos.y + instance.radius() + 1.0D, pos.z + reach + 0.5D);
        List<LivingEntity> candidates = level.getEntitiesOfClass(LivingEntity.class, box,
                entity -> entity != null && entity.isAlive() && !entity.isSpectator());

        LivingEntity bestVictim = null;
        double bestDistSqr = Double.MAX_VALUE;
        for (LivingEntity entity : candidates) {
            if (entity instanceof ServerPlayer sp && !RoamingAnomalyPhysics.isValidTarget(level, sp)) {
                continue;
            }
            double hDist = Math.hypot(entity.getX() - pos.x, entity.getZ() - pos.z);
            double vGap = verticalGap(pos.y, instance.radius(), entity.getY(), entity.getY() + entity.getBbHeight());
            if (!shouldDealContactDamage(instance.phase(), instance.customInt1() != 0, hDist, vGap, instance.radius())) {
                continue;
            }
            // Prefer valid player targets when overlapping with mobs.
            double score = hDist * hDist - (entity instanceof ServerPlayer ? 4.0D : 0.0D);
            if (score < bestDistSqr) {
                bestDistSqr = score;
                bestVictim = entity;
            }
        }
        if (bestVictim == null) {
            return false;
        }

        instance.setCustomInt1(1); // per-pass hit latch prevents double hits
        Vec3 rollDir = horizontalUnitOrDefault(instance.vel(),
                horizontalUnitOrDefault(bestVictim.position().subtract(pos), instance.customVec0()));
        Vec3 awayDir = horizontalUnitOrDefault(bestVictim.position().subtract(pos), rollDir);
        Vec3 knockDir = horizontalUnitOrDefault(rollDir.scale(0.65D).add(awayDir.scale(0.35D)), rollDir);

        RoamingAnomalyPhysics.dealAnomalyDamage(level, bestVictim, RoamingAnomalyType.KATUN, instance.type().baseDamage());
        RoamingAnomalyPhysics.setEntityMotion(bestVictim, new Vec3(knockDir.x * 1.18D, 0.48D, knockDir.z * 1.18D));
        bestVictim.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 32, 0, false, false, false));
        ctx.triggerPlayerReaction(bestVictim, AnomalyType.TRAMPOLINE, AnomalyReactionMotion.PHASE_HIT);

        Vec3 hitPos = pos.lerp(bestVictim.position().add(0.0D, bestVictim.getBbHeight() * 0.5D, 0.0D), 0.5D);
        float pitch = 0.94F + level.random.nextFloat() * 0.12F;
        ctx.playSound(hitPos, "predator_katun_strike", 1.25F, pitch);
        ctx.emitEvent(instance, RoamingEventKind.STRIKE, hitPos, knockDir, 1.15F);
        return true;
    }

    private void finishPass(RoamingAnomalyInstance instance, Context ctx, boolean wasStrike) {
        PassOutcome outcome = nextPassTransition(instance.auxCounter(), true);
        if (outcome == PassOutcome.MANDATORY_COOLDOWN) {
            enterCooldown(instance, ctx);
            return;
        }
        instance.setPhase(wasStrike ? RoamingPhase.STRIKE : RoamingPhase.SEARCH, INTER_PASS_PAUSE_TICKS);
        instance.setSecondaryMetric(wasStrike ? 0.75F : 0.25F);
    }

    private void tickInterPassPause(ServerLevel level, RoamingAnomalyInstance instance, Context ctx) {
        // Zero damage during brief inter-pass braking pause.
        Vec3 damped = new Vec3(instance.vel().x * 0.74D, 0.0D, instance.vel().z * 0.74D);
        RoamingAnomalyPhysics.CollisionResult res = RoamingAnomalyPhysics.moveHorizontalWithCollision(
                level, instance.pos(), damped, instance.radius(), STEP_UP_HEIGHT, HOVER_HEIGHT, true, 0.85D);
        instance.moveTo(res.pos(), res.vel());

        instance.setIntensity(instance.intensity() + (0.44F - instance.intensity()) * 0.22F);
        instance.setSecondaryMetric(Math.max(0.0F, instance.secondaryMetric() - 0.10F));

        if (instance.phaseTicks() >= instance.phaseDurationTicks()) {
            ServerPlayer target = resolveActiveTarget(level, instance, ctx, PURSUIT_RETAIN_RANGE);
            PassOutcome outcome = nextPassTransition(instance.auxCounter(), target != null);
            if (outcome == PassOutcome.MANDATORY_COOLDOWN) {
                enterCooldown(instance, ctx);
            } else if (outcome == PassOutcome.INTER_PASS_PAUSE && target != null) {
                startTelegraph(instance, target, instance.auxCounter() + 1, ctx);
            } else {
                returnToPatrol(instance);
            }
        }
    }

    private void enterCooldown(RoamingAnomalyInstance instance, Context ctx) {
        instance.setPhase(RoamingPhase.COOLDOWN, COOLDOWN_TICKS);
        instance.setAuxCounter(0);
        instance.clearTarget();
        instance.setCustomInt1(0);
        instance.setIntensity(COOLDOWN_IDLE_INTENSITY);
        instance.setSecondaryMetric(0.0F);
        ctx.playSound(instance.pos(), "predator_katun_cooldown", 1.15F, 0.96F);
        ctx.emitEvent(instance, RoamingEventKind.PHASE_SHIFT, instance.pos(), Vec3.ZERO, 0.85F);
    }

    private void tickCooldown(ServerLevel level, RoamingAnomalyInstance instance, Context ctx) {
        // Mandatory safe window: zero damage, zero knockback, brakes to a gentle low hover.
        Vec3 damped = new Vec3(instance.vel().x * 0.68D, 0.0D, instance.vel().z * 0.68D);
        if (damped.lengthSqr() < 1.0E-5D) {
            damped = Vec3.ZERO;
        }
        float progress = instance.phaseProgress();
        double hover = RoamingAnomalyPhysics.lerp(COOLDOWN_HOVER_HEIGHT, HOVER_HEIGHT,
                progress > 0.78F ? (progress - 0.78F) / 0.22F : 0.0F);
        RoamingAnomalyPhysics.CollisionResult res = RoamingAnomalyPhysics.moveHorizontalWithCollision(
                level, instance.pos(), damped, instance.radius(), STEP_UP_HEIGHT, hover, false, 0.0D);
        instance.moveTo(res.pos(), res.vel());

        instance.setSecondaryMetric(progress);
        instance.setIntensity(computeCooldownIntensity(progress));

        if (instance.phaseTicks() >= instance.phaseDurationTicks()) {
            ctx.emitEvent(instance, RoamingEventKind.PHASE_SHIFT, instance.pos(), Vec3.ZERO, 0.45F);
            returnToPatrol(instance);
        }
    }

    private void returnToPatrol(RoamingAnomalyInstance instance) {
        instance.setPhase(RoamingPhase.PATROL, 0);
        instance.setAuxCounter(0);
        instance.clearTarget();
        instance.setCustomInt1(0);
        instance.setIntensity(PATROL_INTENSITY);
        instance.setSecondaryMetric(0.0F);
    }

    private ServerPlayer resolveActiveTarget(ServerLevel level, RoamingAnomalyInstance instance,
                                             Context ctx, double retainRange) {
        ServerPlayer current = ctx.findValidTarget(instance.targetUuid());
        if (current != null
                && current.position().distanceToSqr(instance.pos()) <= retainRange * retainRange
                && Math.abs(current.getY() - instance.pos().y) <= 12.0D) {
            return current;
        }
        ServerPlayer fallback = findNearestTarget(level, instance, ctx.validPlayers(), PATROL_DETECT_RANGE, true);
        if (fallback != null) {
            instance.setTarget(fallback.getUUID(), fallback.getId());
        }
        return fallback;
    }

    private ServerPlayer findNearestTarget(ServerLevel level, RoamingAnomalyInstance instance,
                                           List<ServerPlayer> players, double maxRange, boolean requireLosAtRange) {
        if (players == null || players.isEmpty()) {
            return null;
        }
        Vec3 pos = instance.pos();
        double bestDistSqr = maxRange * maxRange;
        ServerPlayer best = null;
        for (ServerPlayer player : players) {
            double dy = Math.abs(player.getY() - pos.y);
            if (dy > 10.0D) {
                continue;
            }
            double distSqr = player.position().distanceToSqr(pos);
            if (distSqr > bestDistSqr) {
                continue;
            }
            if (requireLosAtRange && distSqr > 36.0D && !RoamingAnomalyPhysics.hasLineOfSight(level, pos, player)) {
                continue;
            }
            bestDistSqr = distSqr;
            best = player;
        }
        return best;
    }

    // -------------------------------------------------------------------------
    // Pure static simulation helpers (directly verified by KatunBehaviorTest)
    // -------------------------------------------------------------------------

    /**
     * Decides the post-pass transition for Katun's 3-pass rhythm.
     * Pass 3 ALWAYS triggers {@link PassOutcome#MANDATORY_COOLDOWN}, even if the target is still nearby.
     */
    public static PassOutcome nextPassTransition(int completedPass, boolean targetStillInRange) {
        if (completedPass >= MAX_PASSES) {
            return PassOutcome.MANDATORY_COOLDOWN;
        }
        return targetStillInRange ? PassOutcome.INTER_PASS_PAUSE : PassOutcome.RETURN_TO_PATROL;
    }

    /**
     * Rotates a horizontal direction vector smoothly toward {@code desiredDir}, strictly clamped
     * to {@code maxTurnRad} per step so Katun curves gently instead of snapping 90 degrees.
     */
    public static Vec3 steerHorizontalDirection(Vec3 currentDir, Vec3 desiredDir, double maxTurnRad) {
        Vec3 cur = horizontalUnitOrDefault(currentDir, new Vec3(1.0D, 0.0D, 0.0D));
        double dLen = Math.hypot(desiredDir.x, desiredDir.z);
        if (dLen < 1.0E-6D || maxTurnRad <= 0.0D) {
            return cur;
        }
        double tx = desiredDir.x / dLen;
        double tz = desiredDir.z / dLen;
        double dot = Math.max(-1.0D, Math.min(1.0D, cur.x * tx + cur.z * tz));
        double cross = cur.x * tz - cur.z * tx;
        double angle = Math.atan2(cross, dot);
        double clamped = Math.max(-maxTurnRad, Math.min(maxTurnRad, angle));
        double cos = Math.cos(clamped);
        double sin = Math.sin(clamped);
        double rx = cur.x * cos - cur.z * sin;
        double rz = cur.x * sin + cur.z * cos;
        double rLen = Math.hypot(rx, rz);
        return rLen > 1.0E-6D ? new Vec3(rx / rLen, 0.0D, rz / rLen) : cur;
    }

    /**
     * Contact damage & cooldown safety invariant.
     * Guarantees ZERO damage/knockback outside active {@link RoamingPhase#HUNT} (especially during COOLDOWN)
     * and prevents double-hits within a single pass.
     */
    public static boolean shouldDealContactDamage(RoamingPhase phase, boolean alreadyHitInPass,
                                                  double horizontalDistance, double verticalGap, float radius) {
        if (phase != RoamingPhase.HUNT || alreadyHitInPass) {
            return false;
        }
        if (!Double.isFinite(horizontalDistance) || !Double.isFinite(verticalGap)) {
            return false;
        }
        return horizontalDistance <= (radius + CONTACT_HORIZONTAL_MARGIN) && verticalGap <= 0.0D;
    }

    /** Vertical separation between Katun's sphere and a victim's bounding height (<= 0 means overlapping). */
    public static double verticalGap(double katunY, float radius, double victimMinY, double victimMaxY) {
        double katunMinY = katunY - HOVER_HEIGHT - 0.25D;
        double katunMaxY = katunY + radius * 0.85D;
        if (victimMaxY < katunMinY) {
            return katunMinY - victimMaxY;
        }
        if (victimMinY > katunMaxY) {
            return victimMinY - katunMaxY;
        }
        return 0.0D;
    }

    /** Caps bounce sound/event emission rate so tight corners never spam cues. */
    public static boolean isBounceCueAllowed(int ticksSinceLastBounce) {
        return ticksSinceLastBounce >= BOUNCE_CUE_COOLDOWN_TICKS;
    }

    /** Smooth dimmed intensity curve during COOLDOWN (stays low ~0.08, gently wakes in final 20%). */
    public static float computeCooldownIntensity(float progress) {
        float p = Math.max(0.0F, Math.min(1.0F, progress));
        if (p <= 0.80F) {
            return COOLDOWN_IDLE_INTENSITY;
        }
        float wake = (p - 0.80F) / 0.20F;
        return COOLDOWN_IDLE_INTENSITY + (PATROL_INTENSITY - COOLDOWN_IDLE_INTENSITY) * wake * wake;
    }

    private static Vec3 horizontalUnitOrDefault(Vec3 v, Vec3 fallback) {
        if (v != null) {
            double len = Math.hypot(v.x, v.z);
            if (len > 1.0E-5D) {
                return new Vec3(v.x / len, 0.0D, v.z / len);
            }
        }
        if (fallback != null) {
            double fLen = Math.hypot(fallback.x, fallback.z);
            if (fLen > 1.0E-5D) {
                return new Vec3(fallback.x / fLen, 0.0D, fallback.z / fLen);
            }
        }
        return new Vec3(1.0D, 0.0D, 0.0D);
    }
}
