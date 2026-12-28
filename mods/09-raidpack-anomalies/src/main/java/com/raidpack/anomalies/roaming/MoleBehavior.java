package com.raidpack.anomalies.roaming;

import com.raidpack.anomalies.AnomalyReactionMotion;
import com.raidpack.anomalies.AnomalyType;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Server-side 20 Hz behavior for <b>Крот (Mole — Earth-Crawling Predator)</b>.
 *
 * <p>Senses players strictly through footstep vibrations on soft earth via
 * {@link PlayerMovementTracker.PlayerMotion#footstepSignal()}. Standing still, moving on
 * Shift (crouching), jumping, or stepping onto hard cover (stone, concrete, asphalt, planks,
 * roofs, metal, FramedBlocks) cuts the vibration to zero so standing still or sneaking is
 * always safe: the Mole loses its lock, halts at the soft-earth edge, churns loose soil in
 * place, visibly subsides, and crawls away. Normal walking or sprinting is heard: after a
 * short telegraph the Mole rushes faster than a sprinting player, strikes from below and
 * tosses the victim straight up like a trampoline, then fully recharges for 4 seconds,
 * ignoring all footsteps until the recharge ends.</p>
 */
public final class MoleBehavior implements RoamingAnomalyBehavior {
    public static final double HOVER_HEIGHT = 0.05D;
    public static final double STEP_UP_HEIGHT = 1.1D;

    public static final double PATROL_SPEED = 0.07D;
    public static final double TELEGRAPH_CREEP_SPEED = 0.10D;
    /** Fast rush: faster than a sprinting player (vanilla sprint ~0.28 blocks/tick). */
    public static final double HUNT_BASE_SPEED = 0.40D;
    public static final double HUNT_MAX_SPEED = 0.44D;
    public static final double COOLDOWN_SPEED = 0.095D;

    public static final float SILENT_SIGNAL_THRESHOLD = 0.08F;
    public static final int FREEZE_LOSE_TICKS = 8;
    public static final int EDGE_BLOCK_LOSE_TICKS = 8;

    public static final int TELEGRAPH_TICKS = 6;
    public static final int MAX_HUNT_TICKS = 240;
    public static final int STRIKE_TICKS = 10;
    public static final int SEARCH_CHURN_TICKS = 20;
    public static final int SEARCH_TOTAL_TICKS = 34;
    public static final int COOLDOWN_AFTER_SEARCH_TICKS = 30;
    public static final int COOLDOWN_AFTER_STRIKE_TICKS = 80;

    public static final double MAX_VERTICAL_SENSE_DIFF = 5.5D;
    public static final double CATCH_EXTRA_RADIUS = 0.45D;
    public static final double CATCH_MAX_Y_DIFF = 1.85D;
    /** Trampoline toss on strike: strong vertical launch, small sideways component. */
    public static final double ERUPT_LAUNCH_UP = 0.68D;
    public static final double ERUPT_LAUNCH_SIDE = 0.16D;

    public static final float MOUND_PATROL = 0.35F;
    public static final float MOUND_TELEGRAPH_PEAK = 0.78F;
    public static final float MOUND_HUNT_PEAK = 1.00F;
    public static final float MOUND_SEARCH_CHURN = 0.64F;
    public static final float MOUND_SUBSIDED = 0.15F;
    public static final float MOUND_COOLDOWN = 0.26F;

    private static final double[] SOFT_SCAN_OFFSETS = {
            0.0D, 0.55D, -0.55D, 1.05D, -1.05D, 1.75D, -1.75D, 2.45D, -2.45D, Math.PI
    };
    private static final double[] HUNT_FLANK_OFFSETS = { 0.42D, -0.42D, 0.80D, -0.80D };

    /** Pure target sample decouples simulation logic from Minecraft ServerPlayer for deterministic tests. */
    public record TargetReading(
            UUID uuid,
            int entityId,
            Vec3 pos,
            PlayerMovementTracker.PlayerMotion motion,
            boolean onSoftGround
    ) {
    }

    /** Minimal world seam used by both live ServerLevel execution and offline unit tests. */
    public interface SimulationWorld {
        boolean isSoftGround(double x, double z, double refY);

        boolean insideBoundary(String boundaryId, double x, double z);

        RoamingAnomalyPhysics.CollisionResult moveHorizontal(Vec3 pos, Vec3 velocity, double radius);

        List<TargetReading> targets();

        TargetReading findTarget(UUID uuid);

        void applyEruptStrike(TargetReading victim, Vec3 pushDir);

        void emitEvent(RoamingEventKind kind, Vec3 pos, Vec3 dir, float strength);

        void playSound(Vec3 pos, String soundId, float volume, float pitch);

        void spawnParticles(String particleId, Vec3 pos, int count,
                            double dx, double dy, double dz, double speed);

        double nextRandom();
    }

    @Override
    public RoamingAnomalyType type() {
        return RoamingAnomalyType.MOLE;
    }

    @Override
    public void onSpawn(ServerLevel level, RoamingAnomalyInstance instance) {
        initInstance(instance);
    }

    /** Deterministic initialization usable both on live spawn and in offline tests. */
    public static void initInstance(RoamingAnomalyInstance instance) {
        double initialAngle = (Math.floorMod(instance.seed(), 3600L) / 3600.0D) * Math.PI * 2.0D;
        instance.setPhase(RoamingPhase.PATROL, 0);
        instance.setIntensity(0.25F);
        instance.setSecondaryMetric(MOUND_PATROL);
        instance.setAuxCounter(0);
        instance.setCustomDouble0(initialAngle);
        instance.setCustomDouble1(0.0D);
        instance.setCustomDouble2(MOUND_PATROL);
        instance.setCustomDouble3(0.0D);
        instance.setCustomInt0(0);
        instance.setCustomInt1(0);
        instance.setCustomInt2(20);
        instance.setCustomInt3(0);
        instance.setCustomVec0(instance.pos());
        instance.setCustomVec1(new Vec3(Math.cos(initialAngle), 0.0D, Math.sin(initialAngle)));
    }

    @Override
    public void tick(ServerLevel level, RoamingAnomalyInstance instance, Context ctx) {
        List<ServerPlayer> valid = ctx.validPlayers();
        List<TargetReading> readings = new ArrayList<>(valid.size());
        for (ServerPlayer player : valid) {
            PlayerMovementTracker.PlayerMotion motion = ctx.motionOf(player);
            boolean soft = motion.surface() == RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH
                    || RoamingAnomalyPhysics.isSoftGroundAt(level, player.getX(), player.getZ(), player.getY());
            readings.add(new TargetReading(player.getUUID(), player.getId(), player.position(), motion, soft));
        }

        SimulationWorld world = new SimulationWorld() {
            @Override
            public boolean isSoftGround(double x, double z, double refY) {
                return RoamingAnomalyPhysics.isSoftGroundAt(level, x, z, refY);
            }

            @Override
            public boolean insideBoundary(String boundaryId, double x, double z) {
                return RoamingAnomalyPhysics.insideBoundary(level, boundaryId, x, z);
            }

            @Override
            public RoamingAnomalyPhysics.CollisionResult moveHorizontal(Vec3 pos, Vec3 velocity, double radius) {
                return RoamingAnomalyPhysics.moveHorizontalWithCollision(
                        level, pos, velocity, radius, STEP_UP_HEIGHT, HOVER_HEIGHT, false, 0.0D);
            }

            @Override
            public List<TargetReading> targets() {
                return readings;
            }

            @Override
            public TargetReading findTarget(UUID uuid) {
                if (uuid == null) {
                    return null;
                }
                for (TargetReading reading : readings) {
                    if (uuid.equals(reading.uuid())) {
                        return reading;
                    }
                }
                return null;
            }

            @Override
            public void applyEruptStrike(TargetReading victim, Vec3 pushDir) {
                ServerPlayer player = ctx.findValidTarget(victim.uuid());
                if (player == null || !player.isAlive()) {
                    return;
                }
                RoamingAnomalyPhysics.dealAnomalyDamage(
                        level, player, RoamingAnomalyType.MOLE, instance.type().baseDamage());
                RoamingAnomalyPhysics.setEntityMotion(player, eruptLaunchVector(pushDir));
                player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 55, 2, false, false, false));
                player.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 75, 0, false, false, false));
                ctx.triggerPlayerReaction(player, AnomalyType.TRAMPOLINE, AnomalyReactionMotion.PHASE_HIT);
            }

            @Override
            public void emitEvent(RoamingEventKind kind, Vec3 pos, Vec3 dir, float strength) {
                ctx.emitEvent(instance, kind, pos, dir, strength);
            }

            @Override
            public void playSound(Vec3 pos, String soundId, float volume, float pitch) {
                ctx.playSound(pos, soundId, volume, pitch);
            }

            @Override
            public void spawnParticles(String particleId, Vec3 pos, int count,
                                       double dx, double dy, double dz, double speed) {
                ctx.spawnParticles(particleId, pos, count, dx, dy, dz, speed);
            }

            @Override
            public double nextRandom() {
                return level.random.nextDouble();
            }
        };

        tickSimulated(instance, world);
    }

    /** Executes one authoritative 20 Hz simulation tick against {@code world}. */
    public static void tickSimulated(RoamingAnomalyInstance instance, SimulationWorld world) {
        switch (instance.phase()) {
            case PATROL -> tickPatrol(instance, world);
            case TELEGRAPH -> tickTelegraph(instance, world);
            case HUNT -> tickHunt(instance, world);
            case STRIKE -> tickStrike(instance, world);
            case SEARCH -> tickSearch(instance, world);
            case COOLDOWN -> tickCooldown(instance, world);
        }
    }

    // =========================================================================
    // Pure Footstep Sensing & Telemetry Curves
    // =========================================================================

    /**
     * Effective earth vibration signal in [0..1].
     * Strictly zero when standing still, airborne, on liquid, or on hard cover
     * (stone, concrete, asphalt, planks, metal, roofs, FramedBlocks).
     */
    public static float effectiveFootstepSignal(PlayerMovementTracker.PlayerMotion motion) {
        if (motion == null) {
            return 0.0F;
        }
        if (motion.surface() != RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH || !motion.onGround()) {
            return 0.0F;
        }
        // Shift-sneaking is silent for the Mole even while moving.
        if (motion.crouching()) {
            return 0.0F;
        }
        // Standing in place is silent immediately, even if the smoothed signal is still decaying.
        if (!motion.justLanded() && motion.horizontalSpeed() < PlayerMovementTracker.STILL_SPEED_THRESHOLD) {
            return 0.0F;
        }
        return clamp01(motion.footstepSignal());
    }

    /**
     * Footstep detection radius in blocks:
     * - 0 blocks when frozen still, airborne, or on hard cover (stone/planks/roof).
     * - ~15 blocks for walking on soft earth.
     * - up to ~22 blocks for sprinting or landing heavily on soft earth.
     */
    public static double detectionRangeForMotion(PlayerMovementTracker.PlayerMotion motion) {
        float sig = effectiveFootstepSignal(motion);
        if (sig < SILENT_SIGNAL_THRESHOLD) {
            return 0.0D;
        }
        double range = 6.0D + 10.5D * sig;
        if (motion.justLanded()) {
            range = Math.max(range, 22.0D);
        } else if (motion.sprinting()) {
            range = Math.min(22.0D, range + 5.5D);
        }
        return Math.min(22.0D, range);
    }

    /** Unit-safe trampoline launch used by the live erupt strike. */
    public static Vec3 eruptLaunchVector(Vec3 pushDir) {
        Vec3 flat = pushDir == null ? Vec3.ZERO : new Vec3(pushDir.x, 0.0D, pushDir.z);
        double len = Math.hypot(flat.x, flat.z);
        double nx = len < 1.0E-5D ? 0.0D : flat.x / len;
        double nz = len < 1.0E-5D ? 0.0D : flat.z / len;
        return new Vec3(nx * ERUPT_LAUNCH_SIDE, ERUPT_LAUNCH_UP, nz * ERUPT_LAUNCH_SIDE);
    }

    /** Plowing speed during HUNT in blocks/tick (0.40-0.44, always faster than sprinting). */
    public static double huntSpeedForSignal(float signal, boolean sprinting) {
        float s = clamp01(signal);
        double speed = HUNT_BASE_SPEED + 0.030D * s + (sprinting ? 0.030D : 0.0D);
        return Math.min(HUNT_MAX_SPEED, speed);
    }

    /** Target normalized mound height [0..1] for the given lifecycle phase. */
    public static float targetMoundHeight(RoamingPhase phase, int phaseTicks, float signal) {
        return switch (phase) {
            case PATROL -> MOUND_PATROL + 0.025F * (float) Math.sin(phaseTicks * 0.14D);
            case TELEGRAPH -> {
                float p = clamp01(phaseTicks / (float) TELEGRAPH_TICKS);
                yield MOUND_PATROL + (MOUND_TELEGRAPH_PEAK - MOUND_PATROL) * p;
            }
            case HUNT -> 0.92F + 0.08F * clamp01(signal);
            case STRIKE -> {
                float p = clamp01(phaseTicks / (float) STRIKE_TICKS);
                yield MOUND_HUNT_PEAK - 0.42F * p * p;
            }
            case SEARCH -> {
                if (phaseTicks <= SEARCH_CHURN_TICKS) {
                    yield MOUND_SEARCH_CHURN + 0.09F * (float) Math.sin(phaseTicks * 1.15D);
                }
                float subP = clamp01((phaseTicks - SEARCH_CHURN_TICKS) / (float) (SEARCH_TOTAL_TICKS - SEARCH_CHURN_TICKS));
                yield lerpF(MOUND_SEARCH_CHURN, MOUND_SUBSIDED, subP);
            }
            case COOLDOWN -> {
                float p = clamp01(phaseTicks / 40.0F);
                yield lerpF(MOUND_SUBSIDED, MOUND_COOLDOWN, p);
            }
        };
    }

    // =========================================================================
    // Phase Implementations
    // =========================================================================

    private static void tickPatrol(RoamingAnomalyInstance inst, SimulationWorld world) {
        inst.setAuxCounter(0);
        inst.setCustomInt0(0);

        // 1. Listen for footsteps on soft earth.
        TargetReading sensed = findLoudestFootstepTarget(inst, world, 1.0D, SILENT_SIGNAL_THRESHOLD);
        if (sensed != null) {
            beginTelegraph(inst, sensed, world);
            return;
        }

        // 2. Gentle wandering patrol strictly over soft earth.
        double heading = inst.customDouble0();
        int turnTimer = inst.customInt2() - 1;
        if (turnTimer <= 0) {
            heading = normalizeAngle(heading + (world.nextRandom() - 0.5D) * 1.25D);
            turnTimer = 28 + (int) (world.nextRandom() * 36.0D);
        }
        inst.setCustomInt2(turnTimer);

        // Gently pull back toward home when nearing leash or leaving authored boundary.
        Vec3 toHome = inst.homePos().subtract(inst.pos());
        double homeDist = Math.hypot(toHome.x, toHome.z);
        if (homeDist > inst.leashRadius() * 0.85D
                || !world.insideBoundary(inst.boundaryId(), inst.pos().x, inst.pos().z)) {
            double homeAngle = Math.atan2(toHome.z, toHome.x);
            heading = turnToward(heading, homeAngle, 0.24D);
        }

        // Probe soft earth ahead; turn back if approaching stone, buildings, asphalt, or water.
        double probeDist = inst.radius() * 0.80D + 0.65D;
        double probeX = inst.pos().x + Math.cos(heading) * probeDist;
        double probeZ = inst.pos().z + Math.sin(heading) * probeDist;
        boolean aheadSoft = world.isSoftGround(probeX, probeZ, inst.pos().y)
                && world.insideBoundary(inst.boundaryId(), probeX, probeZ);
        if (!aheadSoft) {
            double chosen = pickSoftGroundHeading(inst, world, heading, probeDist);
            if (Double.isFinite(chosen)) {
                heading = chosen;
            } else {
                // Surrounded by hard cover: settle in place without tunneling into stone.
                inst.setCustomDouble0(normalizeAngle(heading + 0.35D));
                RoamingAnomalyPhysics.CollisionResult settled = world.moveHorizontal(inst.pos(), Vec3.ZERO, inst.radius());
                inst.moveTo(settled.pos(), Vec3.ZERO);
                updateTelemetry(inst, 0.22F, targetMoundHeight(RoamingPhase.PATROL, inst.phaseTicks(), 0.0F), 0.18F);
                return;
            }
        }

        Vec3 desiredVel = new Vec3(Math.cos(heading) * PATROL_SPEED, 0.0D, Math.sin(heading) * PATROL_SPEED);
        RoamingAnomalyPhysics.CollisionResult moved = world.moveHorizontal(inst.pos(), desiredVel, inst.radius());
        if (moved.hitWall()) {
            double away = moved.wallNormal().lengthSqr() > 1.0E-4D
                    ? Math.atan2(moved.wallNormal().z, moved.wallNormal().x)
                    : normalizeAngle(heading + Math.PI * 0.75D);
            heading = normalizeAngle(away + (world.nextRandom() - 0.5D) * 0.7D);
            inst.moveTo(moved.pos(), Vec3.ZERO);
        } else {
            inst.moveTo(moved.pos(), desiredVel);
        }
        inst.setCustomDouble0(heading);
        updateTelemetry(inst, 0.25F, targetMoundHeight(RoamingPhase.PATROL, inst.phaseTicks(), 0.0F), 0.20F);
    }

    private static void beginTelegraph(RoamingAnomalyInstance inst, TargetReading target, SimulationWorld world) {
        float sig = effectiveFootstepSignal(target.motion());
        Vec3 dir = horizontalDir(inst.pos(), target.pos());
        double heading = Math.atan2(dir.z, dir.x);
        inst.setTarget(target.uuid(), target.entityId());
        inst.setCustomVec0(target.pos());
        inst.setCustomDouble0(heading);
        inst.setCustomDouble3(sig);
        inst.setCustomInt0(0);
        inst.setCustomInt1(0);
        inst.setCustomInt2(0);
        inst.setAuxCounter(0);
        inst.setPhase(RoamingPhase.TELEGRAPH, TELEGRAPH_TICKS);
        inst.setVel(new Vec3(Math.cos(heading) * TELEGRAPH_CREEP_SPEED, 0.0D, Math.sin(heading) * TELEGRAPH_CREEP_SPEED));

        world.playSound(inst.pos(), RoamingAnomalyType.MOLE.telegraphSoundId(),
                1.05F, 0.94F + (float) (world.nextRandom() * 0.10D));
        world.emitEvent(RoamingEventKind.TELEGRAPH_PULSE, inst.pos(), dir, 0.85F);
    }

    private static void tickTelegraph(RoamingAnomalyInstance inst, SimulationWorld world) {
        inst.setAuxCounter(0);
        TargetReading target = world.findTarget(inst.targetUuid());
        float sig = target == null ? 0.0F : effectiveFootstepSignal(target.motion());
        int silentTicks = inst.customInt0();

        if (target != null && sig >= SILENT_SIGNAL_THRESHOLD
                && Math.abs(target.pos().y - inst.pos().y) <= MAX_VERTICAL_SENSE_DIFF) {
            inst.setCustomVec0(target.pos());
            inst.setCustomDouble3(sig);
            silentTicks = 0;
        } else {
            silentTicks++;
        }
        inst.setCustomInt0(silentTicks);

        // Immediate freeze reward: if the player froze or jumped onto stone during telegraph, abort to SEARCH.
        if (silentTicks >= FREEZE_LOSE_TICKS) {
            enterSearch(inst, world);
            return;
        }

        Vec3 dir = horizontalDir(inst.pos(), inst.customVec0());
        double heading = turnToward(inst.customDouble0(), Math.atan2(dir.z, dir.x), 0.45D);
        inst.setCustomDouble0(heading);

        // Slight tense forward soil heave toward the footstep direction if soft earth allows it.
        double probeX = inst.pos().x + Math.cos(heading) * (inst.radius() * 0.65D + 0.35D);
        double probeZ = inst.pos().z + Math.sin(heading) * (inst.radius() * 0.65D + 0.35D);
        Vec3 creepVel = world.isSoftGround(probeX, probeZ, inst.pos().y)
                ? new Vec3(Math.cos(heading) * TELEGRAPH_CREEP_SPEED, 0.0D, Math.sin(heading) * TELEGRAPH_CREEP_SPEED)
                : Vec3.ZERO;
        RoamingAnomalyPhysics.CollisionResult moved = world.moveHorizontal(inst.pos(), creepVel, inst.radius());
        inst.moveTo(moved.pos(), moved.hitWall() ? Vec3.ZERO : creepVel);

        float prog = inst.phaseProgress();
        updateTelemetry(inst, lerpF(0.45F, 0.78F, prog),
                targetMoundHeight(RoamingPhase.TELEGRAPH, inst.phaseTicks(), (float) inst.customDouble3()), 0.35F);

        if (inst.phaseTicks() >= TELEGRAPH_TICKS) {
            if (target == null) {
                enterSearch(inst, world);
            } else {
                inst.setCustomInt2(0);
                inst.setPhase(RoamingPhase.HUNT, MAX_HUNT_TICKS);
            }
        }
    }

    private static void tickHunt(RoamingAnomalyInstance inst, SimulationWorld world) {
        inst.setAuxCounter(0);
        TargetReading target = world.findTarget(inst.targetUuid());
        float sig = target == null ? 0.0F : effectiveFootstepSignal(target.motion());
        boolean sprinting = target != null && target.motion() != null && target.motion().sprinting();

        // Check if another player is making much louder footsteps right nearby.
        if (target == null || sig < SILENT_SIGNAL_THRESHOLD) {
            TargetReading louder = findLoudestFootstepTarget(inst, world, 0.90D, Math.max(SILENT_SIGNAL_THRESHOLD, 0.25F));
            if (louder != null && (target == null || !louder.uuid().equals(target.uuid()))) {
                target = louder;
                sig = effectiveFootstepSignal(target.motion());
                sprinting = target.motion().sprinting();
                inst.setTarget(target.uuid(), target.entityId());
            }
        }

        int silentTicks = inst.customInt0();
        if (target != null && sig >= SILENT_SIGNAL_THRESHOLD
                && Math.abs(target.pos().y - inst.pos().y) <= MAX_VERTICAL_SENSE_DIFF
                && horizontalDist(inst.pos(), target.pos()) <= detectionRangeForMotion(target.motion()) + 4.5D) {
            inst.setCustomVec0(target.pos());
            inst.setCustomDouble3(sig);
            silentTicks = 0;
        } else {
            silentTicks++;
        }
        inst.setCustomInt0(silentTicks);

        // Rule "не топай — не заметит": losing footsteps for ~8 consecutive ticks drops lock cleanly into SEARCH.
        if (silentTicks >= FREEZE_LOSE_TICKS || inst.phaseTicks() >= MAX_HUNT_TICKS) {
            enterSearch(inst, world);
            return;
        }

        // Check catch & earth-wave strike before moving (only if victim is on soft earth and not yet evaded).
        if (target != null && canCatchVictim(inst, target)) {
            executeEruptStrike(inst, target, world);
            return;
        }

        Vec3 aimTarget = inst.customVec0();
        double distToAim = horizontalDist(inst.pos(), aimTarget);
        if (distToAim < 0.70D && silentTicks > 0) {
            enterSearch(inst, world);
            return;
        }

        // Respect leash & boundary cleanly.
        if (horizontalDist(inst.pos(), inst.homePos()) > inst.leashRadius() * 1.38D
                || !world.insideBoundary(inst.boundaryId(), inst.pos().x, inst.pos().z)) {
            enterSearch(inst, world);
            return;
        }

        Vec3 dirToAim = horizontalDir(inst.pos(), aimTarget);
        double desiredAngle = Math.atan2(dirToAim.z, dirToAim.x);
        double heading = turnToward(inst.customDouble0(), desiredAngle, 0.34D);
        double speed = huntSpeedForSignal((float) inst.customDouble3(), sprinting);

        // Check soft earth ahead: Mole CANNOT plow onto stone, concrete, planks, asphalt, or roofs.
        double probeDist = inst.radius() * 0.65D + 0.55D;
        double moveAngle = resolveHuntSoftHeading(inst, world, heading, desiredAngle, probeDist);
        if (!Double.isFinite(moveAngle)) {
            // Reached hard-cover edge: halt right at the soil border!
            int blocked = inst.customInt2() + 1;
            inst.setCustomInt2(blocked);
            RoamingAnomalyPhysics.CollisionResult halted = world.moveHorizontal(inst.pos(), Vec3.ZERO, inst.radius());
            inst.moveTo(halted.pos(), Vec3.ZERO);
            updateTelemetry(inst, 0.78F, targetMoundHeight(RoamingPhase.HUNT, inst.phaseTicks(), (float) inst.customDouble3()), 0.25F);
            if (blocked >= EDGE_BLOCK_LOSE_TICKS || (target != null && !target.onSoftGround())) {
                enterSearch(inst, world);
            }
            return;
        }

        inst.setCustomInt2(0);
        inst.setCustomDouble0(moveAngle);
        Vec3 desiredVel = new Vec3(Math.cos(moveAngle) * speed, 0.0D, Math.sin(moveAngle) * speed);
        RoamingAnomalyPhysics.CollisionResult moved = world.moveHorizontal(inst.pos(), desiredVel, inst.radius());
        if (moved.hitWall()) {
            // Ensure wall slide stays on soft ground.
            Vec3 slideVel = moved.vel();
            double slideLen = Math.hypot(slideVel.x, slideVel.z);
            double nextX = moved.pos().x + slideVel.x;
            double nextZ = moved.pos().z + slideVel.z;
            if (slideLen < 0.05D || !world.isSoftGround(nextX, nextZ, moved.pos().y)) {
                inst.moveTo(moved.pos(), Vec3.ZERO);
                int blocked = inst.customInt2() + 1;
                inst.setCustomInt2(blocked);
                if (blocked >= EDGE_BLOCK_LOSE_TICKS) {
                    enterSearch(inst, world);
                    return;
                }
            } else {
                inst.moveTo(moved.pos(), slideVel);
            }
        } else {
            inst.moveTo(moved.pos(), desiredVel);
        }

        // Re-check catch after advancing.
        if (target != null && canCatchVictim(inst, target)) {
            executeEruptStrike(inst, target, world);
            return;
        }

        float lastSig = (float) inst.customDouble3();
        updateTelemetry(inst, 0.85F + 0.15F * clamp01(lastSig),
                targetMoundHeight(RoamingPhase.HUNT, inst.phaseTicks(), lastSig), 0.32F);
    }

    private static boolean canCatchVictim(RoamingAnomalyInstance inst, TargetReading target) {
        if (target == null || !target.onSoftGround()) {
            return false;
        }
        // If target is already on hard cover or airborne, never catch them unfairly.
        if (target.motion() != null
                && target.motion().surface() != RoamingAnomalyPhysics.SurfaceKind.SOFT_EARTH) {
            return false;
        }
        double horiz = horizontalDist(inst.pos(), target.pos());
        double dy = Math.abs(target.pos().y - inst.pos().y);
        return horiz <= inst.radius() + CATCH_EXTRA_RADIUS && dy <= CATCH_MAX_Y_DIFF;
    }

    private static void executeEruptStrike(RoamingAnomalyInstance inst, TargetReading victim, SimulationWorld world) {
        Vec3 pushDir = horizontalDir(inst.pos(), victim.pos());
        if (pushDir.lengthSqr() < 1.0E-4D) {
            double h = inst.customDouble0();
            pushDir = new Vec3(Math.cos(h), 0.0D, Math.sin(h));
        }
        Vec3 hitPos = new Vec3(
                (inst.pos().x + victim.pos().x) * 0.5D,
                Math.max(inst.pos().y, victim.pos().y),
                (inst.pos().z + victim.pos().z) * 0.5D);

        world.applyEruptStrike(victim, pushDir);
        world.emitEvent(RoamingEventKind.ERUPT, hitPos, pushDir, 1.0F);
        world.playSound(hitPos, RoamingAnomalyType.MOLE.strikeSoundId(),
                1.25F, 0.92F + (float) (world.nextRandom() * 0.14D));

        // Pick retreat heading opposite the strike so the Mole crawls away afterward.
        inst.setCustomVec1(new Vec3(-pushDir.x, 0.0D, -pushDir.z));
        inst.setCustomInt1(0);
        inst.setAuxCounter(0);
        inst.setIntensity(1.0F);
        inst.setSecondaryMetric(MOUND_HUNT_PEAK);
        inst.setCustomDouble2(MOUND_HUNT_PEAK);
        inst.setPhase(RoamingPhase.STRIKE, STRIKE_TICKS);
    }

    private static void tickStrike(RoamingAnomalyInstance inst, SimulationWorld world) {
        inst.setAuxCounter(0);
        Vec3 slowed = inst.vel().scale(0.65D);
        RoamingAnomalyPhysics.CollisionResult moved = world.moveHorizontal(inst.pos(), slowed, inst.radius());
        inst.moveTo(moved.pos(), moved.hitWall() ? Vec3.ZERO : slowed);

        updateTelemetry(inst, lerpF(1.0F, 0.55F, inst.phaseProgress()),
                targetMoundHeight(RoamingPhase.STRIKE, inst.phaseTicks(), 1.0F), 0.35F);

        if (inst.phaseTicks() >= STRIKE_TICKS) {
            world.emitEvent(RoamingEventKind.SUBSIDE, inst.pos(), Vec3.ZERO, 0.85F);
            world.playSound(inst.pos(), RoamingAnomalyType.MOLE.specialSoundId(),
                    0.95F, 0.94F + (float) (world.nextRandom() * 0.08D));
            enterCooldown(inst, world, COOLDOWN_AFTER_STRIKE_TICKS);
        }
    }

    private static void enterSearch(RoamingAnomalyInstance inst, SimulationWorld world) {
        // Compute retreat vector away from last heard footsteps so after subsiding it crawls away.
        Vec3 away = horizontalDir(inst.customVec0(), inst.pos());
        if (away.lengthSqr() < 1.0E-4D) {
            double opp = normalizeAngle(inst.customDouble0() + Math.PI);
            away = new Vec3(Math.cos(opp), 0.0D, Math.sin(opp));
        }
        inst.setCustomVec1(away);
        inst.setCustomInt0(0);
        inst.setCustomInt1(0);
        inst.setCustomInt2(0);
        inst.setAuxCounter(1); // Actively churning soil
        inst.setVel(Vec3.ZERO);
        inst.setPhase(RoamingPhase.SEARCH, SEARCH_TOTAL_TICKS);
    }

    private static void tickSearch(RoamingAnomalyInstance inst, SimulationWorld world) {
        // Halt forward movement completely while searching/churning.
        RoamingAnomalyPhysics.CollisionResult settled = world.moveHorizontal(inst.pos(), Vec3.ZERO, inst.radius());
        inst.moveTo(settled.pos(), Vec3.ZERO);

        int ticks = inst.phaseTicks();
        if (ticks < SEARCH_CHURN_TICKS) {
            inst.setAuxCounter(1); // Churning soil nervously in place
            // Re-lock promptly if anyone walks or sprints on soft earth near the agitated mound.
            if (ticks >= 3 && ticks < SEARCH_CHURN_TICKS - 1) {
                TargetReading loud = findLoudestFootstepTarget(inst, world, 0.90D, 0.35F);
                if (loud != null) {
                    beginTelegraph(inst, loud, world);
                    return;
                }
            }
            updateTelemetry(inst, 0.56F, targetMoundHeight(RoamingPhase.SEARCH, ticks, 0.0F), 0.30F);
        } else {
            inst.setAuxCounter(0); // Subsiding cleanly
            if (inst.customInt1() == 0) {
                inst.setCustomInt1(1);
                world.emitEvent(RoamingEventKind.SUBSIDE, inst.pos(), Vec3.ZERO, 0.85F);
                world.playSound(inst.pos(), RoamingAnomalyType.MOLE.specialSoundId(),
                        0.95F, 0.94F + (float) (world.nextRandom() * 0.08D));
            }
            float subProg = clamp01((ticks - SEARCH_CHURN_TICKS) / (float) (SEARCH_TOTAL_TICKS - SEARCH_CHURN_TICKS));
            updateTelemetry(inst, lerpF(0.42F, 0.16F, subProg),
                    targetMoundHeight(RoamingPhase.SEARCH, ticks, 0.0F), 0.45F);
        }

        if (ticks >= SEARCH_TOTAL_TICKS) {
            enterCooldown(inst, world, COOLDOWN_AFTER_SEARCH_TICKS);
        }
    }

    private static void enterCooldown(RoamingAnomalyInstance inst, SimulationWorld world, int durationTicks) {
        inst.clearTarget();
        inst.setAuxCounter(0);
        inst.setCustomInt0(0);
        inst.setCustomInt1(0);
        inst.setCustomInt2(0);

        Vec3 retreat = inst.customVec1();
        double desiredHeading = retreat.lengthSqr() > 1.0E-4D
                ? Math.atan2(retreat.z, retreat.x)
                : normalizeAngle(inst.customDouble0() + Math.PI);
        double probeDist = inst.radius() * 0.80D + 0.65D;
        double safeHeading = pickSoftGroundHeading(inst, world, desiredHeading, probeDist);
        if (Double.isFinite(safeHeading)) {
            inst.setCustomDouble0(safeHeading);
        } else {
            inst.setCustomDouble0(desiredHeading);
        }
        inst.setPhase(RoamingPhase.COOLDOWN, durationTicks);
    }

    private static void tickCooldown(RoamingAnomalyInstance inst, SimulationWorld world) {
        inst.setAuxCounter(0);
        int ticks = inst.phaseTicks();
        int duration = Math.max(1, inst.phaseDurationTicks());

        // Full recharge: ignores every footstep (even loud ones) until the timer finishes.
        // No early re-lock; once the timer ends the Mole returns to PATROL and senses normally again.
        double heading = inst.customDouble0();
        Vec3 toHome = inst.homePos().subtract(inst.pos());
        if (Math.hypot(toHome.x, toHome.z) > inst.leashRadius() * 0.75D) {
            heading = turnToward(heading, Math.atan2(toHome.z, toHome.x), 0.18D);
        }

        double probeDist = inst.radius() * 0.80D + 0.65D;
        double probeX = inst.pos().x + Math.cos(heading) * probeDist;
        double probeZ = inst.pos().z + Math.sin(heading) * probeDist;
        if (!world.isSoftGround(probeX, probeZ, inst.pos().y)
                || !world.insideBoundary(inst.boundaryId(), probeX, probeZ)) {
            double safe = pickSoftGroundHeading(inst, world, heading, probeDist);
            if (Double.isFinite(safe)) {
                heading = safe;
            } else {
                RoamingAnomalyPhysics.CollisionResult settled = world.moveHorizontal(inst.pos(), Vec3.ZERO, inst.radius());
                inst.moveTo(settled.pos(), Vec3.ZERO);
                updateTelemetry(inst, 0.18F, targetMoundHeight(RoamingPhase.COOLDOWN, ticks, 0.0F), 0.18F);
                if (ticks >= duration) {
                    inst.setPhase(RoamingPhase.PATROL, 0);
                }
                return;
            }
        }

        Vec3 vel = new Vec3(Math.cos(heading) * COOLDOWN_SPEED, 0.0D, Math.sin(heading) * COOLDOWN_SPEED);
        RoamingAnomalyPhysics.CollisionResult moved = world.moveHorizontal(inst.pos(), vel, inst.radius());
        if (moved.hitWall()) {
            heading = normalizeAngle(heading + Math.PI * 0.65D);
            inst.moveTo(moved.pos(), Vec3.ZERO);
        } else {
            inst.moveTo(moved.pos(), vel);
        }
        inst.setCustomDouble0(heading);
        updateTelemetry(inst, 0.18F, targetMoundHeight(RoamingPhase.COOLDOWN, ticks, 0.0F), 0.16F);

        if (ticks >= duration) {
            inst.setPhase(RoamingPhase.PATROL, 0);
        }
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private static TargetReading findLoudestFootstepTarget(RoamingAnomalyInstance inst, SimulationWorld world,
                                                           double rangeScale, float minSignal) {
        TargetReading best = null;
        double bestScore = -1.0D;
        for (TargetReading reading : world.targets()) {
            float sig = effectiveFootstepSignal(reading.motion());
            if (sig < minSignal) {
                continue;
            }
            if (Math.abs(reading.pos().y - inst.pos().y) > MAX_VERTICAL_SENSE_DIFF) {
                continue;
            }
            double range = detectionRangeForMotion(reading.motion()) * rangeScale;
            if (range <= 0.0D) {
                continue;
            }
            double dist = horizontalDist(inst.pos(), reading.pos());
            if (dist > range) {
                continue;
            }
            double score = sig * 1.5D + (1.0D - dist / Math.max(1.0D, range));
            if (score > bestScore) {
                bestScore = score;
                best = reading;
            }
        }
        return best;
    }

    private static double pickSoftGroundHeading(RoamingAnomalyInstance inst, SimulationWorld world,
                                                double preferred, double probeDist) {
        for (double offset : SOFT_SCAN_OFFSETS) {
            double cand = normalizeAngle(preferred + offset);
            double px = inst.pos().x + Math.cos(cand) * probeDist;
            double pz = inst.pos().z + Math.sin(cand) * probeDist;
            if (world.isSoftGround(px, pz, inst.pos().y)
                    && world.insideBoundary(inst.boundaryId(), px, pz)) {
                return cand;
            }
        }
        return Double.NaN;
    }

    private static double resolveHuntSoftHeading(RoamingAnomalyInstance inst, SimulationWorld world,
                                                 double currentHeading, double desiredHeading, double probeDist) {
        if (isSoftPathAhead(inst, world, currentHeading, probeDist)) {
            return currentHeading;
        }
        for (double off : HUNT_FLANK_OFFSETS) {
            double cand = normalizeAngle(desiredHeading + off);
            if (isSoftPathAhead(inst, world, cand, probeDist)) {
                return cand;
            }
        }
        return Double.NaN;
    }

    private static boolean isSoftPathAhead(RoamingAnomalyInstance inst, SimulationWorld world,
                                           double angle, double probeDist) {
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        double nearX = inst.pos().x + cos * 0.45D;
        double nearZ = inst.pos().z + sin * 0.45D;
        double farX = inst.pos().x + cos * probeDist;
        double farZ = inst.pos().z + sin * probeDist;
        return world.isSoftGround(nearX, nearZ, inst.pos().y)
                && world.isSoftGround(farX, farZ, inst.pos().y)
                && world.insideBoundary(inst.boundaryId(), farX, farZ);
    }

    private static void updateTelemetry(RoamingAnomalyInstance inst, float targetIntensity,
                                        float targetMound, float moundSmooth) {
        float nextIntensity = lerpF(inst.intensity(), clamp01(targetIntensity), 0.25F);
        float prevMound = (float) inst.customDouble2();
        float nextMound = lerpF(prevMound, clamp01(targetMound), moundSmooth);
        inst.setIntensity(nextIntensity);
        inst.setCustomDouble2(nextMound);
        inst.setSecondaryMetric(nextMound);
    }

    private static Vec3 horizontalDir(Vec3 from, Vec3 to) {
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        double len = Math.hypot(dx, dz);
        return len < 1.0E-5D ? Vec3.ZERO : new Vec3(dx / len, 0.0D, dz / len);
    }

    private static double horizontalDist(Vec3 a, Vec3 b) {
        return Math.hypot(a.x - b.x, a.z - b.z);
    }

    private static double normalizeAngle(double angle) {
        while (angle > Math.PI) angle -= Math.PI * 2.0D;
        while (angle < -Math.PI) angle += Math.PI * 2.0D;
        return angle;
    }

    private static double turnToward(double current, double target, double maxStep) {
        double diff = normalizeAngle(target - current);
        if (Math.abs(diff) <= maxStep) {
            return target;
        }
        return normalizeAngle(current + Math.signum(diff) * maxStep);
    }

    private static float clamp01(float v) {
        return Math.max(0.0F, Math.min(1.0F, v));
    }

    private static float lerpF(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
