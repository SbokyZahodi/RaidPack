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
 * Server-side predator behavior for <b>Воронка (Vortex — Mobile Carousel)</b>.
 *
 * <p>Line-of-sight cover predator: glides steadily toward visible prey while ramping
 * ranged suction tension ({@code secondaryMetric} in {@code [0..1]}). In the open,
 * suction pulls increasingly harder against the player's stride until peak tension
 * (or close contact) triggers a Carousel-style capture spin and high-energy sideways
 * fling, followed by a calm post-throw cooldown window. Stepping behind solid cover
 * immediately snaps suction and rapidly drains tension.</p>
 */
public final class VortexBehavior implements RoamingAnomalyBehavior {
    public static final double DETECT_RANGE = 22.0D;
    public static final double SUCTION_RANGE = 18.0D;
    public static final double BREAK_RANGE = 20.0D;

    public static final double PATROL_SPEED = 0.09D;
    public static final double TELEGRAPH_SPEED = 0.11D;
    public static final double HUNT_SPEED_MIN = 0.14D;
    public static final double HUNT_SPEED_MAX = 0.17D;
    public static final double SEARCH_SPEED = 0.11D;
    public static final double COOLDOWN_DRIFT_SPEED = 0.045D;

    public static final int TELEGRAPH_TICKS = 14;
    public static final int SEARCH_TICKS = 50;
    public static final int STRIKE_RELEASE_TICK = 20;
    public static final int STRIKE_DURATION_TICKS = 24;
    public static final int COOLDOWN_TICKS = 110;

    public static final float COOLDOWN_INTENSITY = 0.12F;
    public static final float TENSION_DECAY_PER_TICK = 0.032F;
    public static final double THROW_HORIZONTAL_SPEED = 1.35D;
    public static final double THROW_VERTICAL_SPEED = 0.72D;
    public static final double CORE_CAPTURE_MARGIN = 0.50D;

    private static final double HOVER_HEIGHT = 0.10D;
    private static final double STEP_UP_HEIGHT = 1.25D;
    private static final int CONFUSION_DURATION_TICKS = 70;

    // Scratch register conventions on RoamingAnomalyInstance:
    // customVec0    : patrol waypoint (PATROL) or last-seen target position (TELEGRAPH/HUNT/SEARCH)
    // customDouble0 : current capture orbit angle in radians (STRIKE) or patrol heading (PATROL)
    // customInt0    : strike release flag (0 = spinning, 1 = thrown) or patrol pause ticks
    // customInt1    : periodic dust/telegraph tick counter

    @Override
    public RoamingAnomalyType type() {
        return RoamingAnomalyType.VORTEX;
    }

    @Override
    public void onSpawn(ServerLevel level, RoamingAnomalyInstance instance) {
        instance.setPhase(RoamingPhase.PATROL, 0);
        instance.setIntensity(0.26F);
        instance.setSecondaryMetric(0.0F);
        instance.clearTarget();
        double angle = (Math.floorMod(instance.seed(), 3600L) / 3600.0D) * Math.PI * 2.0D;
        instance.setCustomDouble0(angle);
        instance.setCustomVec0(pickPatrolWaypoint(level, instance, angle));
        instance.setCustomInt0(0);
        instance.setCustomInt1(0);
    }

    @Override
    public void tick(ServerLevel level, RoamingAnomalyInstance instance, Context ctx) {
        instance.setCustomInt1(instance.customInt1() + 1);
        switch (instance.phase()) {
            case PATROL -> tickPatrol(level, instance, ctx);
            case TELEGRAPH -> tickTelegraph(level, instance, ctx);
            case HUNT -> tickHunt(level, instance, ctx);
            case SEARCH -> tickSearch(level, instance, ctx);
            case STRIKE -> tickStrike(level, instance, ctx);
            case COOLDOWN -> tickCooldown(level, instance);
        }
    }

    private void tickPatrol(ServerLevel level, RoamingAnomalyInstance instance, Context ctx) {
        instance.clearTarget();
        float tension = Math.max(0.0F, instance.secondaryMetric() - TENSION_DECAY_PER_TICK);
        instance.setSecondaryMetric(tension);
        instance.setIntensity(Mth.lerp(0.15F, instance.intensity(), 0.26F));

        // Scan for any valid player within sight range with unobstructed line-of-sight.
        ServerPlayer spotted = findClosestVisiblePlayer(level, instance.pos(), ctx, DETECT_RANGE);
        if (spotted != null) {
            beginTelegraph(instance, spotted, ctx);
            return;
        }

        // Gentle patrol glide within home leash & boundary.
        Vec3 waypoint = instance.customVec0();
        if (waypoint.lengthSqr() < 1.0E-4D || horizontalDistance(instance.pos(), waypoint) < 2.2D
                || instance.phaseTicks() % 140 == 0) {
            double nextAngle = instance.customDouble0() + 0.85D + (level.random.nextDouble() - 0.5D) * 1.4D;
            instance.setCustomDouble0(nextAngle);
            waypoint = pickPatrolWaypoint(level, instance, nextAngle);
            instance.setCustomVec0(waypoint);
        }

        Vec3 desiredVel = horizontalStepToward(instance.pos(), waypoint, PATROL_SPEED);
        RoamingAnomalyPhysics.CollisionResult moved = glideWithGuards(level, instance, desiredVel);
        if (moved.hitWall()) {
            double bounceAngle = Math.atan2(moved.wallNormal().z, moved.wallNormal().x)
                    + (level.random.nextDouble() - 0.5D) * 1.1D;
            instance.setCustomDouble0(bounceAngle);
            instance.setCustomVec0(pickPatrolWaypoint(level, instance, bounceAngle));
        }
    }

    private void beginTelegraph(RoamingAnomalyInstance instance, ServerPlayer target, Context ctx) {
        instance.setTarget(target.getUUID(), target.getId());
        instance.setCustomVec0(target.position());
        instance.setPhase(RoamingPhase.TELEGRAPH, TELEGRAPH_TICKS);
        Vec3 dir = horizontalDir(instance.pos(), target.position());
        ctx.emitEvent(instance, RoamingEventKind.TELEGRAPH_PULSE, instance.pos(), dir, 0.85F);
        ctx.playSound(instance.pos(), type().telegraphSoundId(), 0.72F, 0.86F);
    }

    private void tickTelegraph(ServerLevel level, RoamingAnomalyInstance instance, Context ctx) {
        ServerPlayer target = ctx.findValidTarget(instance.targetUuid());
        if (target == null || !hasClearSightWithin(level, instance.pos(), target, DETECT_RANGE + 2.0D)) {
            enterSearch(instance);
            return;
        }

        instance.setCustomVec0(target.position());
        float progress = instance.phaseProgress();
        instance.setIntensity(Mth.lerp(progress, 0.34F, 0.56F));
        instance.setSecondaryMetric(Math.max(instance.secondaryMetric(), 0.12F * progress));

        Vec3 desiredVel = horizontalStepToward(instance.pos(), target.position(), TELEGRAPH_SPEED);
        glideWithGuards(level, instance, desiredVel);

        if (instance.phaseTicks() >= TELEGRAPH_TICKS) {
            instance.setPhase(RoamingPhase.HUNT, 0);
        }
    }

    private void tickHunt(ServerLevel level, RoamingAnomalyInstance instance, Context ctx) {
        ServerPlayer target = ctx.findValidTarget(instance.targetUuid());
        if (target == null) {
            target = findClosestVisiblePlayer(level, instance.pos(), ctx, BREAK_RANGE);
            if (target != null) {
                instance.setTarget(target.getUUID(), target.getId());
            }
        }
        if (target == null) {
            enterSearch(instance);
            return;
        }

        double dist = instance.pos().distanceTo(target.position());
        double hDist = horizontalDistance(instance.pos(), target.position());
        boolean los = dist <= BREAK_RANGE && RoamingAnomalyPhysics.hasLineOfSight(level, instance.pos(), target);

        if (!los) {
            // Cover counterplay: suction stops immediately on the very first tick behind cover!
            float decayed = stepTension(instance.secondaryMetric(), dist, false);
            instance.setSecondaryMetric(decayed);
            enterSearch(instance);
            return;
        }

        // Visible in the open: climb tension, glide steadily toward player, apply escalating suction pull.
        instance.setCustomVec0(target.position());
        float tension = stepTension(instance.secondaryMetric(), dist, true);
        instance.setSecondaryMetric(tension);
        instance.setIntensity(0.50F + 0.48F * tension);

        double speed = RoamingAnomalyPhysics.lerp(HUNT_SPEED_MIN, HUNT_SPEED_MAX, tension);
        Vec3 desiredVel = horizontalStepToward(instance.pos(), target.position(), speed);
        glideWithGuards(level, instance, desiredVel);

        Vec3 pull = computeSuctionImpulse(instance.pos(), target.position(), tension, true);
        if (pull.lengthSqr() > 1.0E-8D) {
            RoamingAnomalyPhysics.addEntityMotion(target, pull);
        }

        if (shouldTriggerStrike(tension, hDist, instance.radius(), true)) {
            beginStrike(level, instance, target, ctx);
        }
    }

    private void enterSearch(RoamingAnomalyInstance instance) {
        // Clear target immediately so client suction tether & FOV pull snap cleanly behind cover.
        instance.clearTarget();
        instance.setPhase(RoamingPhase.SEARCH, SEARCH_TICKS);
    }

    private void tickSearch(ServerLevel level, RoamingAnomalyInstance instance, Context ctx) {
        instance.clearTarget();
        float tension = Math.max(0.0F, instance.secondaryMetric() - TENSION_DECAY_PER_TICK);
        instance.setSecondaryMetric(tension);
        instance.setIntensity(Mth.lerp(0.18F, instance.intensity(), 0.30F + 0.28F * tension));

        // Re-acquire any valid visible player within sight range.
        ServerPlayer spotted = findClosestVisiblePlayer(level, instance.pos(), ctx, DETECT_RANGE);
        if (spotted != null) {
            if (tension >= 0.22F) {
                instance.setTarget(spotted.getUUID(), spotted.getId());
                instance.setCustomVec0(spotted.position());
                instance.setPhase(RoamingPhase.HUNT, 0);
            } else {
                beginTelegraph(instance, spotted, ctx);
            }
            return;
        }

        // Hover / drift gently toward last seen spot.
        Vec3 lastSeen = instance.customVec0();
        double distToLast = horizontalDistance(instance.pos(), lastSeen);
        Vec3 desiredVel;
        if (lastSeen.lengthSqr() > 1.0E-4D && distToLast > 2.2D) {
            desiredVel = horizontalStepToward(instance.pos(), lastSeen, SEARCH_SPEED);
        } else {
            double swirlAngle = instance.phaseTicks() * 0.09D + (instance.seed() & 63L);
            desiredVel = new Vec3(Math.cos(swirlAngle) * 0.045D, 0.0D, Math.sin(swirlAngle) * 0.045D);
        }
        glideWithGuards(level, instance, desiredVel);

        if (instance.phaseTicks() >= SEARCH_TICKS) {
            instance.setPhase(RoamingPhase.PATROL, 0);
            instance.setCustomVec0(pickPatrolWaypoint(level, instance, instance.customDouble0() + 1.0D));
        }
    }

    private void beginStrike(ServerLevel level, RoamingAnomalyInstance instance, ServerPlayer target, Context ctx) {
        instance.setTarget(target.getUUID(), target.getId());
        instance.setPhase(RoamingPhase.STRIKE, STRIKE_DURATION_TICKS);
        instance.setIntensity(1.0F);
        instance.setSecondaryMetric(1.0F);
        instance.setCustomInt0(0);
        double startAngle = Math.atan2(target.getZ() - instance.pos().z, target.getX() - instance.pos().x);
        instance.setCustomDouble0(startAngle);
        ctx.playSound(instance.pos(), type().telegraphSoundId(), 1.15F, 1.04F);
        ctx.triggerPlayerReaction(target, AnomalyType.CAROUSEL, AnomalyReactionMotion.PHASE_CAPTURE);
    }

    private void tickStrike(ServerLevel level, RoamingAnomalyInstance instance, Context ctx) {
        // Hold Vortex nearly stationary while spinning violently.
        Vec3 slowed = new Vec3(instance.vel().x * 0.60D, 0.0D, instance.vel().z * 0.60D);
        glideWithGuards(level, instance, slowed);

        ServerPlayer target = ctx.findValidTarget(instance.targetUuid());
        boolean thrown = instance.customInt0() != 0;

        if (!thrown) {
            instance.setIntensity(1.0F);
            instance.setSecondaryMetric(1.0F);
            if (target == null || target.position().distanceToSqr(instance.pos()) > 24.0D * 24.0D) {
                enterCooldown(instance, ctx);
                return;
            }

            double orbitAngle = instance.customDouble0() + 0.34D;
            instance.setCustomDouble0(orbitAngle);

            if (instance.phaseTicks() < STRIKE_RELEASE_TICK) {
                float spinProgress = Mth.clamp(instance.phaseTicks() / (float) STRIKE_RELEASE_TICK, 0.0F, 1.0F);
                Vec3 orbitVel = computeOrbitVelocity(instance.pos(), target.position(), orbitAngle, spinProgress);
                target.fallDistance = 0.0F;
                RoamingAnomalyPhysics.setEntityMotion(target, orbitVel);
            } else {
                // Release: violent sideways + upward fling!
                instance.setCustomInt0(1);
                Vec3 fling = computeThrowImpulse(instance.pos(), target.position(), orbitAngle);
                target.fallDistance = 0.0F;
                RoamingAnomalyPhysics.dealAnomalyDamage(level, target, RoamingAnomalyType.VORTEX, type().baseDamage());
                RoamingAnomalyPhysics.setEntityMotion(target, fling);
                target.addEffect(new MobEffectInstance(
                        MobEffects.CONFUSION, CONFUSION_DURATION_TICKS, 0, true, false));
                ctx.triggerPlayerReaction(target, AnomalyType.CAROUSEL, AnomalyReactionMotion.PHASE_DISCHARGE);
                ctx.emitEvent(instance, RoamingEventKind.THROW, instance.pos(), fling.normalize(), 1.15F);
                ctx.playSound(instance.pos(), type().strikeSoundId(),
                        1.25F, 0.96F + level.random.nextFloat() * 0.08F);
                instance.setSecondaryMetric(0.0F);
            }
        } else {
            instance.setSecondaryMetric(0.0F);
            instance.setIntensity(Mth.lerp(0.35F, instance.intensity(), COOLDOWN_INTENSITY));
        }

        if (instance.phaseTicks() >= STRIKE_DURATION_TICKS) {
            enterCooldown(instance, ctx);
        }
    }

    private void enterCooldown(RoamingAnomalyInstance instance, Context ctx) {
        instance.clearTarget();
        instance.setSecondaryMetric(0.0F);
        instance.setIntensity(COOLDOWN_INTENSITY);
        instance.setCustomInt0(0);
        instance.setPhase(RoamingPhase.COOLDOWN, COOLDOWN_TICKS);
        ctx.emitEvent(instance, RoamingEventKind.PHASE_SHIFT, instance.pos(), Vec3.ZERO, 0.42F);
    }

    private void tickCooldown(ServerLevel level, RoamingAnomalyInstance instance) {
        // Guaranteed safe recovery window: zero sensing, zero pull, zero damage.
        instance.clearTarget();
        instance.setSecondaryMetric(0.0F);
        instance.setIntensity(COOLDOWN_INTENSITY);

        // Drift gently back toward home so it gives the landed player space.
        Vec3 home = instance.homePos();
        Vec3 desiredVel;
        if (horizontalDistance(instance.pos(), home) > 3.5D) {
            desiredVel = horizontalStepToward(instance.pos(), home, COOLDOWN_DRIFT_SPEED);
        } else {
            double driftAngle = instance.phaseTicks() * 0.04D + (instance.seed() & 31L);
            desiredVel = new Vec3(Math.cos(driftAngle) * 0.025D, 0.0D, Math.sin(driftAngle) * 0.025D);
        }
        glideWithGuards(level, instance, desiredVel);

        if (instance.phaseTicks() >= COOLDOWN_TICKS) {
            instance.setPhase(RoamingPhase.PATROL, 0);
            instance.setCustomVec0(pickPatrolWaypoint(level, instance, instance.customDouble0() + 0.7D));
        }
    }

    // -------------------------------------------------------------------------
    // Movement & Sensing Helpers
    // -------------------------------------------------------------------------

    private RoamingAnomalyPhysics.CollisionResult glideWithGuards(ServerLevel level,
                                                                  RoamingAnomalyInstance instance,
                                                                  Vec3 desiredVel) {
        Vec3 safeVel = applyTerritoryLeash(level, instance, desiredVel);
        RoamingAnomalyPhysics.CollisionResult result = RoamingAnomalyPhysics.moveHorizontalWithCollision(
                level, instance.pos(), safeVel, instance.radius(),
                STEP_UP_HEIGHT, HOVER_HEIGHT, false, 0.0D);
        Vec3 nextPos = result.pos();
        if (RoamingAnomalyPhysics.isInProtectedZone(level, nextPos.x, nextPos.z)
                || !RoamingAnomalyPhysics.insideBoundary(level, instance.boundaryId(), nextPos.x, nextPos.z)) {
            // Stay safely outside protected zones and inside authored boundary.
            Vec3 backToHome = horizontalStepToward(instance.pos(), instance.homePos(), Math.min(0.08D, safeVel.horizontalDistance()));
            RoamingAnomalyPhysics.CollisionResult fallback = RoamingAnomalyPhysics.moveHorizontalWithCollision(
                    level, instance.pos(), backToHome, instance.radius(),
                    STEP_UP_HEIGHT, HOVER_HEIGHT, false, 0.0D);
            instance.moveTo(fallback.pos(), fallback.vel());
            return fallback;
        }
        instance.moveTo(nextPos, result.vel());
        return result;
    }

    private Vec3 applyTerritoryLeash(ServerLevel level, RoamingAnomalyInstance instance, Vec3 desiredVel) {
        Vec3 home = instance.homePos();
        double maxDist = instance.phase() == RoamingPhase.HUNT
                ? instance.leashRadius() * 1.35D
                : instance.leashRadius();
        double dx = instance.pos().x - home.x;
        double dz = instance.pos().z - home.z;
        double dist = Math.hypot(dx, dz);
        if (dist > maxDist && dist > 1.0E-4D) {
            double nx = dx / dist;
            double nz = dz / dist;
            double outward = desiredVel.x * nx + desiredVel.z * nz;
            if (outward > 0.0D) {
                desiredVel = new Vec3(
                        desiredVel.x - outward * nx - nx * 0.04D,
                        0.0D,
                        desiredVel.z - outward * nz - nz * 0.04D);
            }
        }
        return desiredVel;
    }

    private Vec3 pickPatrolWaypoint(ServerLevel level, RoamingAnomalyInstance instance, double angle) {
        double radius = Math.min(instance.leashRadius() * 0.75D, 14.0D);
        double frac = 0.45D + 0.50D * (0.5D + 0.5D * Math.sin(angle * 1.7D));
        double wx = instance.homePos().x + Math.cos(angle) * radius * frac;
        double wz = instance.homePos().z + Math.sin(angle) * radius * frac;
        if (level != null && (RoamingAnomalyPhysics.isInProtectedZone(level, wx, wz)
                || !RoamingAnomalyPhysics.insideBoundary(level, instance.boundaryId(), wx, wz))) {
            return instance.homePos();
        }
        return new Vec3(wx, instance.homePos().y, wz);
    }

    private static ServerPlayer findClosestVisiblePlayer(ServerLevel level, Vec3 pos, Context ctx, double maxRange) {
        ServerPlayer best = null;
        double bestDistSqr = maxRange * maxRange;
        for (ServerPlayer player : ctx.validPlayers()) {
            double dSqr = player.position().distanceToSqr(pos);
            if (dSqr <= bestDistSqr && RoamingAnomalyPhysics.hasLineOfSight(level, pos, player)) {
                bestDistSqr = dSqr;
                best = player;
            }
        }
        return best;
    }

    private static boolean hasClearSightWithin(ServerLevel level, Vec3 pos, ServerPlayer target, double maxRange) {
        return target.position().distanceToSqr(pos) <= maxRange * maxRange
                && RoamingAnomalyPhysics.hasLineOfSight(level, pos, target);
    }

    private static double horizontalDistance(Vec3 a, Vec3 b) {
        return Math.hypot(b.x - a.x, b.z - a.z);
    }

    private static Vec3 horizontalDir(Vec3 from, Vec3 to) {
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        double len = Math.hypot(dx, dz);
        return len < 1.0E-5D ? new Vec3(1.0D, 0.0D, 0.0D) : new Vec3(dx / len, 0.0D, dz / len);
    }

    private static Vec3 horizontalStepToward(Vec3 from, Vec3 to, double speed) {
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        double len = Math.hypot(dx, dz);
        if (len < 1.0E-4D) {
            return Vec3.ZERO;
        }
        double step = Math.min(speed, len);
        return new Vec3((dx / len) * step, 0.0D, (dz / len) * step);
    }

    // -------------------------------------------------------------------------
    // Pure Deterministic Simulation Math (directly covered by unit tests)
    // -------------------------------------------------------------------------

    /**
     * Tension climb rate per 20 Hz tick while target is in unobstructed line-of-sight.
     * Roughly 0.012/tick at 16 blocks rising to 0.028/tick at 6 blocks (full tension in ~2.5–4 s).
     */
    public static float tensionClimbPerTick(double distance) {
        if (!Double.isFinite(distance) || distance > SUCTION_RANGE) {
            return 0.0F;
        }
        if (distance >= 16.0D) {
            double u = (SUCTION_RANGE - distance) / (SUCTION_RANGE - 16.0D);
            return (float) (0.008D + 0.004D * Mth.clamp(u, 0.0D, 1.0D));
        }
        if (distance >= 6.0D) {
            double u = (16.0D - distance) / 10.0D;
            return (float) (0.012D + 0.016D * Mth.clamp(u, 0.0D, 1.0D));
        }
        double u = (6.0D - Math.max(0.0D, distance)) / 6.0D;
        return (float) (0.028D + 0.008D * Mth.clamp(u, 0.0D, 1.0D));
    }

    /** Rapid tension decay per tick when behind cover or out of range (~1.5 s full reset). */
    public static float tensionDecayPerTick() {
        return TENSION_DECAY_PER_TICK;
    }

    /** Advances normalized suction tension [0..1] for one tick given distance and line-of-sight. */
    public static float stepTension(float currentTension, double distance, boolean hasLineOfSight) {
        float clamped = Mth.clamp(currentTension, 0.0F, 1.0F);
        if (!hasLineOfSight || distance > SUCTION_RANGE) {
            return Math.max(0.0F, clamped - TENSION_DECAY_PER_TICK);
        }
        return Math.min(1.0F, clamped + tensionClimbPerTick(distance));
    }

    /**
     * Magnitude of the inward horizontal suction velocity bias applied per tick.
     * Returns strictly {@code 0.0} the very instant line-of-sight is blocked.
     */
    public static double suctionPullStrength(float tension, double distance, boolean hasLineOfSight) {
        if (!hasLineOfSight || tension <= 0.01F || !Double.isFinite(distance)
                || distance > SUCTION_RANGE || distance < 0.15D) {
            return 0.0D;
        }
        double t = Mth.clamp(tension, 0.0F, 1.0F);
        double distFactor = Mth.clamp(1.0D - (distance / 22.0D) * 0.45D, 0.45D, 1.0D);
        return (0.010D + 0.084D * Math.pow(t, 1.25D)) * distFactor;
    }

    /**
     * Computes the per-tick suction impulse vector pulling {@code targetPos} toward {@code vortexPos}.
     * Returns {@link Vec3#ZERO} immediately when behind cover or out of suction range.
     */
    public static Vec3 computeSuctionImpulse(Vec3 vortexPos, Vec3 targetPos,
                                             float tension, boolean hasLineOfSight) {
        if (!hasLineOfSight || vortexPos == null || targetPos == null) {
            return Vec3.ZERO;
        }
        double dx = vortexPos.x - targetPos.x;
        double dz = vortexPos.z - targetPos.z;
        double hDist = Math.hypot(dx, dz);
        double dist3d = vortexPos.distanceTo(targetPos);
        double strength = suctionPullStrength(tension, dist3d, true);
        if (strength <= 0.0D || hDist < 0.15D) {
            return Vec3.ZERO;
        }
        double nx = dx / hDist;
        double nz = dz / hDist;
        double lift = tension > 0.65F ? 0.005D * tension * tension : 0.0D;
        return new Vec3(nx * strength, lift, nz * strength);
    }

    /** True when peak tension or direct core contact (with line-of-sight) triggers capture spin & throw. */
    public static boolean shouldTriggerStrike(float tension, double horizontalDist,
                                              float vortexRadius, boolean hasLineOfSight) {
        if (!hasLineOfSight) {
            return false;
        }
        return tension >= 1.0F || horizontalDist < (vortexRadius + CORE_CAPTURE_MARGIN);
    }

    /**
     * Computes bounded orbital velocity that lifts and spins the captured player tightly
     * around the Vortex core during the pre-throw spin-up window.
     */
    public static Vec3 computeOrbitVelocity(Vec3 vortexPos, Vec3 targetPos,
                                            double orbitAngle, float progress) {
        double p = Mth.clamp(progress, 0.0F, 1.0F);
        double orbitRadius = RoamingAnomalyPhysics.lerp(0.95D, 0.50D, p);
        double desiredX = vortexPos.x + Math.cos(orbitAngle) * orbitRadius;
        double desiredY = vortexPos.y + 0.65D + p * 1.45D;
        double desiredZ = vortexPos.z + Math.sin(orbitAngle) * orbitRadius;

        double vx = Mth.clamp((desiredX - targetPos.x) * 0.42D, -0.58D, 0.58D);
        double vy = Mth.clamp((desiredY - targetPos.y) * 0.36D, -0.20D, 0.34D);
        double vz = Mth.clamp((desiredZ - targetPos.z) * 0.42D, -0.58D, 0.58D);
        return new Vec3(vx, vy, vz);
    }

    /**
     * Computes the violent sideways + upward fling velocity at the climax of {@link RoamingPhase#STRIKE}.
     */
    public static Vec3 computeThrowImpulse(Vec3 vortexPos, Vec3 targetPos, double orbitAngle) {
        double outX = targetPos.x - vortexPos.x;
        double outZ = targetPos.z - vortexPos.z;
        double outLen = Math.hypot(outX, outZ);
        double tanX = -Math.sin(orbitAngle);
        double tanZ = Math.cos(orbitAngle);

        double dirX;
        double dirZ;
        if (outLen > 0.15D) {
            // Blend outward radial eject + tangential whip so the player launches cleanly away from core.
            dirX = (outX / outLen) * 0.72D + tanX * 0.69D;
            dirZ = (outZ / outLen) * 0.72D + tanZ * 0.69D;
        } else {
            dirX = Math.cos(orbitAngle);
            dirZ = Math.sin(orbitAngle);
        }
        double dirLen = Math.hypot(dirX, dirZ);
        if (dirLen < 1.0E-5D) {
            dirX = 1.0D;
            dirZ = 0.0D;
            dirLen = 1.0D;
        }
        return new Vec3(
                (dirX / dirLen) * THROW_HORIZONTAL_SPEED,
                THROW_VERTICAL_SPEED,
                (dirZ / dirLen) * THROW_HORIZONTAL_SPEED);
    }

    /** True during the calm post-throw recovery phase where suction & damage are disabled. */
    public static boolean isCooldownSafe(RoamingPhase phase) {
        return phase == RoamingPhase.COOLDOWN;
    }
}
