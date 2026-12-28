package com.raidpack.ai.mutant;

import com.raidpack.ai.awareness.AwarenessTiming;
import com.raidpack.ai.awareness.CombatPerception;
import com.raidpack.ai.awareness.DetectionRules;
import com.raidpack.ai.awareness.ThreatSelectionRules;
import com.raidpack.ai.corpse.CorpseEntity;
import com.raidpack.anomalies.AnomalyImpactDamage;
import com.raidpack.anomalies.AnomalyManager;
import com.raidpack.network.ModNetworking;
import com.raidpack.world.StandingSurface;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.HitResult;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.*;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.network.NetworkHooks;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Server-authoritative melee creature with attack timing shared by AI and rendering.
 *
 * <p>Combat navigation belongs to {@link MutantCombatGoal}; the raid adapter
 * owns movement only outside combat. Framed ramps are walked on their surface:
 * a wide body would otherwise rest on the high lip and the vanilla jump check
 * would launch the mob every tick. Heading and horizontal speed ease toward
 * the path, so a turn keeps its momentum instead of snapping. Clients sample
 * source clips against the actual distance travelled and crossfade gaits.</p>
 */
public final class MutantEntity extends Monster {
    /** Set server-side once a ragdoll corpse took over the body presentation. */
    private static final EntityDataAccessor<Boolean> DATA_CORPSE =
            SynchedEntityData.defineId(MutantEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_RUNNING =
            SynchedEntityData.defineId(MutantEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Byte> DATA_ATTACK =
            SynchedEntityData.defineId(MutantEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Long> DATA_ATTACK_START =
            SynchedEntityData.defineId(MutantEntity.class, EntityDataSerializers.LONG);
    /** Optical camouflage presentation state for bloodsuckers ({@link BloodsuckerRules}). */
    private static final EntityDataAccessor<Byte> DATA_CLOAK_STATE =
            SynchedEntityData.defineId(MutantEntity.class, EntityDataSerializers.BYTE);
    /** Monotonic pulse counter that triggers client glitch/afterimage bursts on state transitions. */
    private static final EntityDataAccessor<Byte> DATA_CLOAK_PULSE =
            SynchedEntityData.defineId(MutantEntity.class, EntityDataSerializers.BYTE);
    /** Synced skeletal pose override for chimera crouch-coil, mid-air leap and landing recovery. */
    private static final EntityDataAccessor<Byte> DATA_CHIMERA_POSE =
            SynchedEntityData.defineId(MutantEntity.class, EntityDataSerializers.BYTE);
    private Vec3 attackAdvance = Vec3.ZERO;
    /** Server-side gate: true while attackAdvance owns planar velocity; false during mobile follow-through. */
    private boolean attackMovementLocked;
    /** Ticks until the snork/chimera/cat may lunge again. */
    private int lungeCooldown;
    /** Active pounce window for mid-air and landing contact damage. */
    private int lungeActiveTicks;
    private int lungeGroundedTicks;
    private boolean lungeHitDone;
    /** Brief fall-damage grace after executing a purposeful leap. */
    private int lungeGraceTicks;
    /** Smoothed horizontal velocity of the current visible combat target (blocks/tick). */
    private double trackedTargetVx, trackedTargetVz;
    /** Ticks until the bloodsucker may enter optical camouflage again. */
    private int vanishCooldown;
    /** Ticks the bloodsucker has remained in active camouflage during the current stalk. */
    private int hiddenTicks;
    /** Ticks until the next close-range predatory breathing cue while cloaked. */
    private int stalkBreathCooldown;
    /** Damage accumulated within a short window while exposed (drives evasive breakaway). */
    private float recentDamageSum;
    private int recentDamageTicks;
    /** Pseudogiant enrage surge, burst-fire counter, wounded roar gate and wall-stagger vulnerability. */
    private int pgEnrageTicks;
    private float pgBurstDamage;
    private int pgBurstTicks;
    private boolean pgWallStaggered;
    private boolean pgWoundedRoarDone;
    /** Chimera coil-interrupt damage, close-range burst damage and landing pose timer. */
    private float chCoilDamage;
    private float chBurstDamage;
    private int chBurstTicks;
    private int chLandPoseTicks;
    /** Pack psychology, wave coordination and swarm panic timers for Zone fauna. */
    private int packRallyTicks;
    private int packMoraleShockTicks;
    private long lastLeapTick = Long.MIN_VALUE;
    private long lastChargeTick = Long.MIN_VALUE;
    private boolean boarChargingNow;
    private int swarmRecentLosses;
    private int swarmLossTimer;
    private int swarmScatterTicks;
    private boolean snorkMissEvadePending;
    /** Ticks until the canine pack may howl again. */
    private int howlCooldown;
    private int packAlertCooldown;
    private int pressureTicks;
    private int anomalyRecoilTicks;
    private int hazardDisengageTicks;
    private java.util.UUID hazardDisengageTarget;
    private boolean speedInitialized;
    private java.util.UUID alertedTarget;
    private LivingEntity rememberedThreat;
    /** Prey only: the danger the herd is currently running from (never a combat target). */
    private LivingEntity fleeThreat;
    private int fleeTicks;
    /** Unseen gunshot/scream investigation point owned by MutantInvestigateGoal. */
    private Vec3 investigatePos;
    private int investigateTicks;
    private long lastNoiseTick = Long.MIN_VALUE;
    /** Cached underground territory bounds/home to avoid per-tick NBT parsing. */
    private boolean ugResolved;
    private UndergroundMutantRules.Bounds ugBoundsCache;
    private BlockPos ugHomeCache;
    private boolean ugReturningHome;
    private int threatMemoryTicks;
    private Vec3 lastThreatPosition;
    private boolean threatVisible;
    private static final int GAIT_BLEND_TICKS = 8;
    private float travel, previousTravel;
    private float motionSpeed, previousMotionSpeed;
    private double inertiaX, inertiaZ;
    private boolean inertiaReady, inertiaAir;
    private float motionYaw, prevMotionYaw;
    private boolean motionYawReady;
    private int stillTicks;
    private boolean strideMoving, strideRunning;
    private String gait = "idle", gaitFrom = "idle";
    private int gaitBlend = GAIT_BLEND_TICKS, prevGaitBlend = GAIT_BLEND_TICKS, gaitSampleTick = -1;
    private float walkTime, prevWalkTime, runTime, prevRunTime;
    private int phaseSampleTick = -1;
    private byte clientAttackType;
    private long clientAttackStartKey;
    private int clientAttackTicks, prevClientAttackTicks;
    private boolean clientAttackActive, clientAttackJustStarted;
    private float cloakAmount, prevCloakAmount;
    private float cloakGlitch, prevCloakGlitch;
    private byte lastCloakPulse;
    private boolean cloakPulseReady, pendingWakeCapture;
    /** Client-side chimera smooth pose blend, ballistic leap pitch and banking turn roll (updated once per tick). */
    private byte chClientPose, chClientPrevPose;
    private float chPoseAge, chPrevPoseAge;
    private float chSpecialWeight, chPrevSpecialWeight;
    private float chCrossWeight = 1.0F, chPrevCrossWeight = 1.0F;
    private String chLastSpecialClip = "attack_move";
    private float chLastSpecialTime = ChimeraRules.LAND_END_SEC;
    private float chPitch, chPrevPitch;
    private float chRoll, chPrevRoll;
    private double chClientVy;

    public MutantEntity(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        this.moveControl = new MutantMoveControl(this);
    }
    @Override protected PathNavigation createNavigation(Level level) { return new MutantNavigation(this, level); }
    @Override protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new MutantAnomalyEscapeGoal(this));
        goalSelector.addGoal(2, new MutantCombatGoal(this));
        // Prey never fights first, so flight owns the same slot: the two goals are
        // mutually exclusive (a target means the combat goal already decided).
        goalSelector.addGoal(2, new MutantFleeGoal(this));
        goalSelector.addGoal(3, new MutantInvestigateGoal(this));
        goalSelector.addGoal(4, new WaterAvoidingRandomStrollGoal(this, .50) {
            { setInterval(45); }
            @Override public boolean canUse() {
                if (getTarget() != null || isEscapingAnomaly() || isFleeing()
                        || isInvestigatingNoise() || ugReturningHome || getTags().contains(
                        com.raidpack.ai.compat.tacznpcs.TaczSimulationAdapter.TAG)) return false;
                if (getTags().contains(RaidMutantDirector.QUEST_ENTITY_TAG)) {
                    var data = getPersistentData();
                    if (!data.contains(RaidMutantDirector.HOME_KEY))
                        data.putLong(RaidMutantDirector.HOME_KEY, blockPosition().asLong());
                    restrictTo(BlockPos.of(data.getLong(RaidMutantDirector.HOME_KEY)), 16);
                } else if (UndergroundMutantDirector.isUnderground(MutantEntity.this)) {
                    BlockPos ugHome = undergroundHome();
                    if (ugHome != null) restrictTo(ugHome, 14);
                }
                return super.canUse();
            }
            @Override public boolean canContinueToUse() {
                return getTarget() == null && !isEscapingAnomaly() && !isFleeing()
                        && !isInvestigatingNoise() && !ugReturningHome && super.canContinueToUse();
            }
            @Override protected Vec3 getPosition() {
                UndergroundMutantRules.Bounds ugBounds = undergroundBounds();
                for (int attempt = 0; attempt < 6; attempt++) {
                    Vec3 candidate = super.getPosition();
                    if (candidate == null) return null;
                    if (!UndergroundMutantRules.allowsStrollTarget(ugBounds, candidate.x, candidate.y, candidate.z)) continue;
                    if (!inAnomalyZone(candidate.x, candidate.y, candidate.z, 1)) return candidate;
                }
                return null;
            }
        });
        goalSelector.addGoal(5, new LookAtPlayerGoal(this, Player.class, 8));
        goalSelector.addGoal(6, new RandomLookAroundGoal(this));
        // Perception and threat memory have one owner (tickThreat). Vanilla target
        // goals used to clear communicated targets when their own range/LOS expired.
    }
    @Override public void aiStep() {
        if (!level().isClientSide && isAlive() && !isNoAi()) {
            boolean returningHome = enforceUndergroundTerritory();
            if (!returningHome) {
                tickThreat();
                if (MutantCombatRules.prey(MutantContent.kind(getType()).id())) tickFear();
            }
        }
        super.aiStep();
        if (level().isClientSide || !isAlive() || isNoAi()) return;
        // Saved entities retain their old base attributes. Apply the species balance
        // once to existing mobs too; equipment/effect modifiers remain intact.
        if (!speedInitialized) {
            String initKind = MutantContent.kind(getType()).id();
            getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(MutantCombatRules.baseSpeed(initKind));
            getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(40);
            var step = getAttribute(ForgeMod.STEP_HEIGHT_ADDITION.get());
            if (step != null) step.setBaseValue(MutantSlopeRules.STEP_BONUS);
            if ("pseudogigant".equals(initKind)) {
                var kb = getAttribute(Attributes.KNOCKBACK_RESISTANCE);
                if (kb != null) kb.setBaseValue(PseudogiantRules.KNOCKBACK_RESISTANCE);
                var hpAttr = getAttribute(Attributes.MAX_HEALTH);
                if (hpAttr != null && hpAttr.getBaseValue() > PseudogiantRules.BASE_HEALTH + 1.0D) {
                    float ratio = getHealth() / Math.max(1.0F, getMaxHealth());
                    hpAttr.setBaseValue(PseudogiantRules.BASE_HEALTH);
                    setHealth(Math.max(1.0F, Math.min(getMaxHealth(), ratio * getMaxHealth())));
                }
            }
            speedInitialized = true;
        }
        if (lungeCooldown > 0) lungeCooldown--;
        if (lungeGraceTicks > 0) lungeGraceTicks--;
        if (lungeActiveTicks > 0) {
            lungeActiveTicks--;
            boolean groundedEnd = onGround() && ++lungeGroundedTicks >= 3;
            if (!onGround()) lungeGroundedTicks = 0;
            if (groundedEnd || lungeActiveTicks == 0) {
                lungeActiveTicks = 0;
                if (isSnork() && chimeraPose() == ChimeraRules.POSE_LEAP) {
                    startChimeraLandPose();
                    if (!lungeHitDone) {
                        snorkMissEvadePending = true;
                    }
                }
            }
        }
        if (vanishCooldown > 0) vanishCooldown--;
        if (stalkBreathCooldown > 0) stalkBreathCooldown--;
        if (recentDamageTicks > 0 && --recentDamageTicks == 0) recentDamageSum = 0.0F;
        if (pgEnrageTicks > 0) pgEnrageTicks--;
        if (pgBurstTicks > 0 && --pgBurstTicks == 0) pgBurstDamage = 0.0F;
        if (chBurstTicks > 0 && --chBurstTicks == 0) chBurstDamage = 0.0F;
        if (chLandPoseTicks > 0 && --chLandPoseTicks == 0 && chimeraPose() == ChimeraRules.POSE_LAND) {
            setChimeraPose(ChimeraRules.POSE_NONE);
        }
        if (packRallyTicks > 0) packRallyTicks--;
        if (packMoraleShockTicks > 0) packMoraleShockTicks--;
        if (swarmScatterTicks > 0) swarmScatterTicks--;
        if (swarmLossTimer > 0 && --swarmLossTimer == 0) swarmRecentLosses = 0;
        if (howlCooldown > 0) howlCooldown--;
        if (packAlertCooldown > 0) packAlertCooldown--;
        if (pressureTicks > 0) pressureTicks--;
        if (anomalyRecoilTicks > 0) anomalyRecoilTicks--;
        if (investigateTicks > 0 && --investigateTicks == 0) investigatePos = null;
        if (hazardDisengageTicks > 0 && --hazardDisengageTicks == 0) hazardDisengageTarget = null;
        if (Math.floorMod(tickCount + getId(), 4) == 0 && inAnomalyZone(getX(), getZ(), 0)) {
            anomalyRecoilTicks = Math.max(anomalyRecoilTicks, 40);
        }
        LivingEntity target = getTarget();
        if (target != null && target.isAlive()) {
            if ((packAlertCooldown == 0 || !target.getUUID().equals(alertedTarget))
                    && threatVisible) {
                alertPack(target, false, 32);
                alertedTarget = target.getUUID();
                packAlertCooldown = 60;
            }
        } else {
            alertedTarget = null;
            if (!isEscapingAnomaly() && !isFleeing() && !isInvestigatingNoise()) setRunning(false);
        }
        switch (MutantContent.kind(getType()).id()) {
            case "snork", "cat" -> { if (!isAttacking() && !isEscapingAnomaly()) tickLunge(); }
            case "pseudodog" -> {
                if (!isAttacking() && !isEscapingAnomaly()) tickLunge();
                tickHowl();
            }
            case "krovosos" -> tickBloodsuckerCloak();
            case "dog" -> tickHowl();
            default -> { }
        }
    }
    @Override
    public boolean causeFallDamage(float fallDistance, float multiplier,
                                   net.minecraft.world.damagesource.DamageSource source) {
        float effective = lungeGraceTicks > 0 ? Math.max(0.0F, fallDistance - 3.0F) : fallDistance;
        return super.causeFallDamage(effective, multiplier, source);
    }
    /** Snork, cat and pseudodog: velocity-led, distance-scaled pounce with pack staggering and LOS checks. */
    private void tickLunge() {
        LivingEntity target = getTarget();
        if (target == null || !onGround() || lungeCooldown > 0 || !CombatPerception.visible(this, target)) return;
        String kind = MutantContent.kind(getType()).id();
        if ("snork".equals(kind)) {
            long latestKinLeap = Long.MIN_VALUE;
            for (MutantEntity kin : combatPack(target, 20.0D)) {
                if (kin != this && kin.lastLeapTick > latestKinLeap) {
                    latestKinLeap = kin.lastLeapTick;
                }
            }
            if (!PackMutantRules.canSnorkLeapWithPack(level().getGameTime(), latestKinLeap)) return;
        }
        Vec3 rawDir = target.position().subtract(position()).multiply(1, 0, 1);
        if (rawDir.lengthSqr() < 1.0E-6) return;
        double rawDist = Math.sqrt(rawDir.lengthSqr());
        double heightDiff = target.getY() - getY();
        boolean lowCeiling = hasLowCeiling(target);
        MutantCombatRules.LungeImpulse baseImpulse = "pseudodog".equals(kind)
                ? PackMutantRules.pseudodogLungeImpulse(rawDist, heightDiff)
                : MutantCombatRules.lungeImpulse(kind, rawDist, heightDiff, lowCeiling);
        if (baseImpulse == null) return;
        double airTicks = MutantCombatRules.lungeAirTicks(baseImpulse.vertical(), heightDiff);
        MutantCombatRules.Point2D predicted = MutantCombatRules.lungeAimPoint(
                getX(), getZ(), target.getX(), target.getZ(), trackedTargetVx, trackedTargetVz, airTicks, 0.78D);
        Vec3 aimPoint = new Vec3(predicted.x(), target.getY(), predicted.z());
        // Verify the predicted leap lane is unobstructed by walls/pillars; fall back to direct target if blocked.
        Vec3 eye = getEyePosition();
        Vec3 chestAim = new Vec3(aimPoint.x, target.getY() + target.getBbHeight() * 0.55D, aimPoint.z);
        if (level().clip(new ClipContext(eye, chestAim, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this))
                .getType() != HitResult.Type.MISS) {
            aimPoint = target.position();
        }
        Vec3 direction = aimPoint.subtract(position()).multiply(1, 0, 1);
        if (direction.lengthSqr() < 1.0E-6) return;
        if (DetectionRules.horizontalAngleDegrees(getYRot(), direction.x, direction.z) > 42.0D) return;
        double aimDist = Math.sqrt(direction.lengthSqr());
        MutantCombatRules.LungeImpulse impulse = "pseudodog".equals(kind)
                ? PackMutantRules.pseudodogLungeImpulse(aimDist, heightDiff)
                : MutantCombatRules.lungeImpulse(kind, aimDist, heightDiff, lowCeiling);
        if (impulse == null) impulse = baseImpulse;
        Vec3 norm = direction.normalize();
        Vec3 landing = aimPoint.add(norm.scale(0.8D));
        UndergroundMutantRules.Bounds ugBounds = undergroundBounds();
        if (!UndergroundMutantRules.allowsThreat(ugBounds, landing.x, landing.y, landing.z)) return;
        if (!MutantCombatRules.allowSpecialAdvance(inAnomalyZone(target),
                laneCrossesAnomalyZone(getX(), getZ(), landing.x, landing.z, 0))) return;
        setYRot((float) Math.toDegrees(Math.atan2(norm.z, norm.x)) - 90.0F);
        double vx = norm.x * impulse.horizontal();
        double vz = norm.z * impulse.horizontal();
        setOnGround(false);
        setDeltaMovement(vx, impulse.vertical(), vz);
        inertiaX = vx;
        inertiaZ = vz;
        inertiaAir = true;
        inertiaReady = true;
        hasImpulse = true;
        lungeGraceTicks = 24;
        lungeActiveTicks = "pseudodog".equals(kind) ? 14 : 18;
        lungeGroundedTicks = 0;
        lungeHitDone = false;
        lastLeapTick = level().getGameTime();
        if ("snork".equals(kind)) {
            snorkMissEvadePending = false;
            setChimeraPose(ChimeraRules.POSE_LEAP);
        }
        lungeCooldown = "pseudodog".equals(kind) ? PackMutantRules.PSEUDODOG_LUNGE_COOLDOWN_TICKS
                : "cat".equals(kind) ? 50 : 65;
        float leapVol = "cat".equals(kind) ? 0.70F : 1.0F;
        float leapPitch = "cat".equals(kind) ? (0.96F + getRandom().nextFloat() * 0.12F) : 0.8F;
        playSound(MutantContent.sound(getType(), "attack"), leapVol, leapPitch);
    }

    void setTrackedTargetVelocity(double vx, double vz) {
        trackedTargetVx = vx;
        trackedTargetVz = vz;
    }

    boolean isPouncing() {
        return lungeActiveTicks > 0 && !lungeHitDone;
    }

    void consumePounceHit() {
        lungeHitDone = true;
        lungeActiveTicks = 0;
        Vec3 v = getDeltaMovement();
        setDeltaMovement(v.x * 0.35D, Math.min(v.y, 0.05D), v.z * 0.35D);
        inertiaX *= 0.35D;
        inertiaZ *= 0.35D;
        if (isSnork()) {
            snorkMissEvadePending = false;
            startChimeraLandPose();
        }
    }

    double planarSpeed() {
        return Math.hypot(inertiaX, inertiaZ);
    }
    boolean hasLowCeiling(LivingEntity target) {
        double headClearY = Math.max(getY(), target.getY()) + getBbHeight() + 1.15D;
        BlockPos aboveSelf = BlockPos.containing(getX(), headClearY, getZ());
        if (!level().getBlockState(aboveSelf).getCollisionShape(level(), aboveSelf).isEmpty()) return true;
        BlockPos aboveMid = BlockPos.containing((getX() + target.getX()) * 0.5D, headClearY, (getZ() + target.getZ()) * 0.5D);
        return !level().getBlockState(aboveMid).getCollisionShape(level(), aboveMid).isEmpty();
    }
    /** Bloodsucker optical-camouflage maintenance: fatigue, shadow handoff and close-range stalking breath. */
    private void tickBloodsuckerCloak() {
        LivingEntity target = getTarget();
        if (target == null || !target.isAlive()) {
            if (cloakState() != BloodsuckerRules.CLOAK_VISIBLE) {
                revealBloodsucker(BloodsuckerRules.CLOAK_VISIBLE, 0);
            } else if (isInvisible()) {
                setInvisible(false);
            }
            return;
        }
        if (isCloaked()) {
            hiddenTicks++;
            if (hiddenTicks >= 5 && !isInvisible()) {
                setInvisible(true);
            }
            if (hiddenTicks >= BloodsuckerRules.MAX_CLOAK_TICKS) {
                revealBloodsucker(BloodsuckerRules.CLOAK_VISIBLE, BloodsuckerRules.FATIGUE_COOLDOWN_TICKS);
                return;
            }
            if (stalkBreathCooldown == 0 && distanceToSqr(target)
                    <= BloodsuckerRules.STALK_BREATH_RANGE * BloodsuckerRules.STALK_BREATH_RANGE) {
                playSound(MutantContent.bloodsuckerSound("stalk_breath"), 0.72F,
                        0.94F + random.nextFloat() * 0.12F);
                stalkBreathCooldown = 44 + random.nextInt(28);
            }
        } else {
            if (isInvisible()) setInvisible(false);
            hiddenTicks = 0;
        }
    }

    public boolean isBloodsucker() {
        return "krovosos".equals(MutantContent.kind(getType()).id());
    }

    public boolean isChimera() {
        return "chimera".equals(MutantContent.kind(getType()).id());
    }

    public boolean isSnork() {
        return "snork".equals(MutantContent.kind(getType()).id());
    }

    boolean isPackRallied() {
        return packRallyTicks > 0;
    }

    int packMoraleShockTicks() {
        return packMoraleShockTicks;
    }

    long lastChargeTick() {
        return lastChargeTick;
    }

    boolean isBoarChargingNow() {
        return boarChargingNow;
    }

    void setBoarChargingState(boolean charging) {
        boarChargingNow = charging;
        if (charging) lastChargeTick = level().getGameTime();
    }

    boolean isSwarmScattering() {
        return swarmScatterTicks > 0;
    }

    boolean consumeSnorkMissEvade() {
        if (!snorkMissEvadePending) return false;
        snorkMissEvadePending = false;
        return true;
    }

    private void recordTushkanPackLoss() {
        if (!isAlive()) return;
        swarmRecentLosses++;
        swarmLossTimer = PackMutantRules.TUSHKAN_SCATTER_LOSS_WINDOW_TICKS;
        if (swarmRecentLosses >= PackMutantRules.TUSHKAN_SCATTER_LOSS_THRESHOLD) {
            swarmScatterTicks = PackMutantRules.TUSHKAN_SCATTER_TICKS;
            swarmRecentLosses = 0;
        }
    }

    public byte chimeraPose() {
        return entityData.get(DATA_CHIMERA_POSE);
    }

    void setChimeraPose(byte pose) {
        if (entityData.get(DATA_CHIMERA_POSE) != pose) {
            entityData.set(DATA_CHIMERA_POSE, pose);
        }
        if (pose != ChimeraRules.POSE_LAND) {
            chLandPoseTicks = 0;
        }
    }

    void startChimeraLandPose() {
        chLandPoseTicks = ChimeraRules.LAND_POSE_TICKS;
        entityData.set(DATA_CHIMERA_POSE, ChimeraRules.POSE_LAND);
    }

    void resetChimeraCoilDamage() {
        chCoilDamage = 0.0F;
    }

    boolean consumeChimeraCoilInterrupt() {
        if (chCoilDamage >= ChimeraRules.COIL_INTERRUPT_DAMAGE) {
            chCoilDamage = 0.0F;
            return true;
        }
        return false;
    }

    boolean consumeChimeraCloseBurst() {
        if (chBurstTicks > 0 && chBurstDamage >= ChimeraRules.CLOSE_BURST_EVADE_DAMAGE) {
            chBurstDamage = 0.0F;
            chBurstTicks = 0;
            return true;
        }
        return false;
    }

    void launchChimeraLeap(Vec3 normDir, MutantCombatRules.LungeImpulse impulse) {
        setYRot((float) Math.toDegrees(Math.atan2(normDir.z, normDir.x)) - 90.0F);
        double vx = normDir.x * impulse.horizontal();
        double vz = normDir.z * impulse.horizontal();
        setOnGround(false);
        setDeltaMovement(vx, impulse.vertical(), vz);
        inertiaX = vx;
        inertiaZ = vz;
        inertiaAir = true;
        inertiaReady = true;
        hasImpulse = true;
        lungeGraceTicks = 28;
        setChimeraPose(ChimeraRules.POSE_LEAP);
        playSound(MutantContent.sound(getType(), "attack"), 1.35F, 0.88F);
    }

    void dampenChimeraLanding() {
        Vec3 v = getDeltaMovement();
        setDeltaMovement(v.x * 0.35D, Math.min(v.y, 0.04D), v.z * 0.35D);
        inertiaX *= 0.35D;
        inertiaZ *= 0.35D;
    }

    public float chimeraPitch(float partial) {
        return Mth.lerp(partial, chPrevPitch, chPitch);
    }

    public float chimeraRoll(float partial) {
        return Mth.lerp(partial, chPrevRoll, chRoll);
    }

    public float chimeraSpecialWeight(float partial) {
        return Mth.lerp(partial, chPrevSpecialWeight, chSpecialWeight);
    }

    public float chimeraCrossWeight(float partial) {
        return Mth.lerp(partial, chPrevCrossWeight, chCrossWeight);
    }

    public byte chimeraClientPose() {
        return chClientPose;
    }

    public byte chimeraClientPrevPose() {
        return chClientPrevPose;
    }

    public float chimeraPoseAge(float partial) {
        return Mth.lerp(partial, chPrevPoseAge, chPoseAge);
    }

    public String chimeraLastSpecialClip() {
        return chLastSpecialClip;
    }

    public float chimeraLastSpecialTime() {
        return chLastSpecialTime;
    }

    public double chimeraClientVy() {
        return chClientVy;
    }

    public byte cloakState() {
        return entityData.get(DATA_CLOAK_STATE);
    }

    public boolean isCloaked() {
        return cloakState() == BloodsuckerRules.CLOAK_STALKING;
    }

    /** Server-side concealment estimate [0..1] consumed by human NPC visual perception. */
    public float serverCloakStrength() {
        if (!isBloodsucker() || !isCloaked()) return 0.0F;
        return hiddenTicks >= 5 ? 1.0F : Math.min(1.0F, hiddenTicks / 5.0F);
    }

    int vanishCooldown() {
        return vanishCooldown;
    }

    boolean canEnterBloodsuckerCloak(double distance, boolean targetVisible, boolean targetInHazard) {
        return isBloodsucker() && !isCloaked()
                && BloodsuckerRules.canEnterCloak(vanishCooldown, isAttacking(), distance, targetVisible, targetInHazard);
    }

    void enterBloodsuckerCloak() {
        if (!isBloodsucker() || isCloaked()) return;
        entityData.set(DATA_CLOAK_STATE, BloodsuckerRules.CLOAK_STALKING);
        bumpCloakPulse();
        hiddenTicks = 0;
        stalkBreathCooldown = 34 + random.nextInt(24);
        playSound(MutantContent.bloodsuckerSound("cloak_on"), 0.95F,
                0.94F + random.nextFloat() * 0.12F);
    }

    void revealBloodsucker(byte reason, int cooldown) {
        boolean wasCloaked = isCloaked() || isInvisible();
        entityData.set(DATA_CLOAK_STATE, reason);
        setInvisible(false);
        vanishCooldown = Math.max(vanishCooldown, cooldown);
        hiddenTicks = 0;
        if (wasCloaked || reason == BloodsuckerRules.CLOAK_DISRUPTED) {
            bumpCloakPulse();
        }
        if (reason == BloodsuckerRules.CLOAK_AMBUSH && wasCloaked) {
            playSound(MutantContent.bloodsuckerSound("cloak_off"), 1.25F,
                    0.96F + random.nextFloat() * 0.10F);
        } else if (reason == BloodsuckerRules.CLOAK_DISRUPTED && wasCloaked) {
            playSound(MutantContent.bloodsuckerSound("cloak_break"), 1.15F,
                    0.95F + random.nextFloat() * 0.12F);
        } else if (wasCloaked) {
            playSound(MutantContent.bloodsuckerSound("cloak_on"), 0.55F,
                    0.84F + random.nextFloat() * 0.08F);
        }
    }

    boolean consumeBurstDamage(float threshold) {
        if (recentDamageTicks > 0 && recentDamageSum >= threshold) {
            recentDamageSum = 0.0F;
            recentDamageTicks = 0;
            return true;
        }
        return false;
    }

    boolean withinTerritory(double x, double y, double z) {
        return UndergroundMutantRules.allowsThreat(undergroundBounds(), x, y, z);
    }

    private UndergroundMutantRules.Bounds undergroundBounds() {
        if (!UndergroundMutantDirector.isUnderground(this)) return null;
        if (!ugResolved) resolveUndergroundCache();
        return ugBoundsCache;
    }

    private BlockPos undergroundHome() {
        if (!UndergroundMutantDirector.isUnderground(this)) return null;
        if (!ugResolved) resolveUndergroundCache();
        return ugHomeCache;
    }

    private void resolveUndergroundCache() {
        UndergroundMutantRules.Bounds bounds = UndergroundMutantDirector.boundsOf(this);
        if (bounds != null) {
            ugBoundsCache = bounds;
            ugHomeCache = UndergroundMutantDirector.homeOf(this);
            ugResolved = true;
        }
    }

    private void bumpCloakPulse() {
        byte next = (byte) ((entityData.get(DATA_CLOAK_PULSE) + 1) & 0x7F);
        entityData.set(DATA_CLOAK_PULSE, next);
    }

    /** Smoothly interpolated client optical-camouflage factor [0 = solid, 1 = full refraction]. */
    public float cloakAmount(float partial) {
        return Mth.lerp(partial, prevCloakAmount, cloakAmount);
    }

    /** Smoothly interpolated client optical disruption pulse [0..1]. */
    public float cloakGlitch(float partial) {
        return Mth.lerp(partial, prevCloakGlitch, cloakGlitch);
    }

    /** Consumes a one-shot flag requesting a refractive afterimage wake snapshot. */
    public boolean consumeWakeCapture() {
        boolean capture = pendingWakeCapture;
        pendingWakeCapture = false;
        return capture;
    }
    public boolean isPseudogiant() {
        return "pseudogigant".equals(MutantContent.kind(getType()).id());
    }

    boolean isPseudogiantEnraged() {
        return isPseudogiant() && PseudogiantRules.isEnraged(
                getHealth() / Math.max(1.0F, getMaxHealth()), pgEnrageTicks);
    }

    void setPseudogiantWallStaggered(boolean staggered) {
        pgWallStaggered = staggered;
    }

    void emitPseudogiantFeedback(byte kind, double x, double y, double z,
                                 float radius, float strength, Map<UUID, Float> playerConcussions) {
        if (!(level() instanceof ServerLevel server)) return;
        double sendRadiusSqr = (radius + 6.0D) * (radius + 6.0D);
        for (ServerPlayer player : server.players()) {
            if (player.isSpectator()) continue;
            double dx = player.getX() - x;
            double dy = player.getY() - y;
            double dz = player.getZ() - z;
            if (dx * dx + dy * dy + dz * dz > sendRadiusSqr) continue;
            float concussion = playerConcussions != null
                    ? playerConcussions.getOrDefault(player.getUUID(), 0.0F) : 0.0F;
            ModNetworking.sendToPlayer(player,
                    new PseudogiantFeedbackPacket(kind, x, y, z, radius, strength, concussion));
        }
    }

    /** Pseudogiant: two-ring seismic shockwave slam with jump counterplay and concussion. */
    void performSlam() {
        double baseDamage = getAttributeValue(Attributes.ATTACK_DAMAGE);
        String kind = MutantContent.kind(getType()).id();
        double r = PseudogiantRules.SLAM_OUTER_RADIUS;
        AABB area = new AABB(getX() - r, getY() - PseudogiantRules.SLAM_MAX_DY_DOWN, getZ() - r,
                getX() + r, getY() + PseudogiantRules.SLAM_MAX_DY_UP, getZ() + r);
        Map<UUID, Float> concussions = new HashMap<>();
        for (LivingEntity victim : level().getEntitiesOfClass(LivingEntity.class, area,
                entity -> entity != this && entity.isAlive() && !entity.isSpectator()
                        && !(entity instanceof CorpseEntity)
                        && !(entity instanceof Player player && player.getAbilities().invulnerable)
                        && !isAlliedTo(entity)
                        && !(entity instanceof MutantEntity m && MutantCombatRules.related(
                                kind, MutantContent.kind(m.getType()).id())))) {
            double dx = victim.getX() - getX();
            double dy = victim.getY() - getY();
            double dz = victim.getZ() - getZ();
            if (!PseudogiantRules.inOuterSlam(dx, dy, dz)) continue;
            if (!CombatPerception.visible(this, victim) && !clearShockwave(victim)) continue;
            PseudogiantRules.SlamEffect effect = PseudogiantRules.evaluateSlam(
                    dx, dy, dz, baseDamage, victim.onGround());
            if (!effect.affected()) continue;
            if (effect.damage() > 0.05D) {
                victim.hurt(damageSources().mobAttack(this), (float) effect.damage());
            }
            if (effect.horizontalKnockback() > 0.01D || effect.verticalKnockback() > 0.01D) {
                Vec3 horiz = new Vec3(dx, 0.0D, dz);
                Vec3 away = horiz.lengthSqr() > 1.0E-4D ? horiz.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
                victim.setDeltaMovement(victim.getDeltaMovement().add(
                        away.x * effect.horizontalKnockback(),
                        effect.verticalKnockback(),
                        away.z * effect.horizontalKnockback()));
                victim.hurtMarked = true;
            }
            if (effect.slownessTicks() > 0) {
                victim.addEffect(new MobEffectInstance(
                        MobEffects.MOVEMENT_SLOWDOWN, effect.slownessTicks(), effect.slownessAmplifier(), false, false, false));
            }
            if (effect.breakSprint()) {
                victim.setSprinting(false);
            }
            if (victim instanceof ServerPlayer sp && effect.concussionTrauma() > 0.01F) {
                concussions.put(sp.getUUID(), effect.concussionTrauma());
            }
        }
        emitPseudogiantFeedback(PseudogiantFeedbackPacket.KIND_SLAM,
                getX(), getY(), getZ(), (float) PseudogiantRules.SLAM_SHAKE_RANGE, 1.35F, concussions);
        playSound(MutantContent.sound(getType(), "attack"), 2.2F, 0.62F);
    }
    private boolean clearShockwave(LivingEntity victim) {
        Vec3 from = position().add(0.0D, 0.5D, 0.0D);
        Vec3 to = victim.position().add(0.0D, 0.5D, 0.0D);
        return level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this))
                .getType() == HitResult.Type.MISS;
    }
    /** Canine packs: a howl calls kin, and a pseudodog alpha rallies dogs + pulses psy interference. */
    private void tickHowl() {
        LivingEntity target = getTarget();
        if (target == null || howlCooldown > 0) return;
        boolean alpha = "pseudodog".equals(MutantContent.kind(getType()).id());
        howlCooldown = alpha ? 220 : 400;
        playSound(MutantContent.sound(getType(), "idle"), alpha ? 3.2F : 3.0F, alpha ? 0.88F : 1.0F);
        if (alpha) {
            for (MutantEntity kin : nearbyKin(24.0D)) {
                kin.packRallyTicks = Math.max(kin.packRallyTicks, PackMutantRules.PSEUDODOG_RALLY_TICKS);
            }
            emitPseudogiantFeedback(PseudogiantFeedbackPacket.KIND_PSY_HOWL,
                    getX(), getY(), getZ(), (float) PackMutantRules.PSEUDODOG_HOWL_PSY_RANGE, 0.72F, null);
        }
        if (packAlertCooldown < 55) {
            alertPack(target, false, 48);
        }
    }
    /** Shared hurt alarm includes fatal shots and works for summon/egg packs as well. */
    private void alertPack(LivingEntity threat, boolean casualty, double radius) {
        if (!validThreat(threat)) return;
        String kind = MutantContent.kind(getType()).id();
        for (MutantEntity kin : nearbyKin(radius)) {
            if (kin == this) continue;
            kin.noticeThreat(threat, ThreatSelectionRules.Signal.ALLY_HIT);
            if (casualty) {
                kin.pressureTicks = Math.max(kin.pressureTicks, 160);
                if ("pseudodog".equals(kind) && "dog".equals(MutantContent.kind(kin.getType()).id())
                        && distanceToSqr(kin) <= 28.0D * 28.0D) {
                    kin.packMoraleShockTicks = Math.max(kin.packMoraleShockTicks,
                            PackMutantRules.PSEUDODOG_ALPHA_DEATH_SHOCK_TICKS);
                } else if ("tushkan".equals(kind) && distanceToSqr(kin) <= 18.0D * 18.0D) {
                    kin.recordTushkanPackLoss();
                }
            }
        }
    }
    private List<MutantEntity> nearbyKin(double radius) {
        String kind = MutantContent.kind(getType()).id();
        return level().getEntitiesOfClass(MutantEntity.class, getBoundingBox().inflate(radius, 16, radius),
                kin -> kin.isAlive() && !kin.isNoAi() && distanceToSqr(kin) <= radius * radius
                        && MutantCombatRules.related(kind, MutantContent.kind(kin.getType()).id())
                        && samePopulation(kin));
    }
    private boolean samePopulation(MutantEntity kin) {
        var mine = getPersistentData();
        var theirs = kin.getPersistentData();
        if (mine.hasUUID("sim_session") && theirs.hasUUID("sim_session")) {
            return mine.getUUID("sim_session").equals(theirs.getUUID("sim_session"));
        }
        return true;
    }
    List<MutantEntity> combatPack(LivingEntity target, double radius) {
        return nearbyKin(radius).stream().filter(kin -> kin == this || kin.getTarget() == target)
                .sorted(Comparator.comparing(MutantEntity::getUUID)).toList();
    }
    boolean underPressure() { return pressureTicks > 0; }
    /** Direct wounds, pack alarms and visible gunfire enter the same threat controller. */
    public void rememberThreat(LivingEntity threat) {
        noticeThreat(threat, ThreatSelectionRules.Signal.DIRECT_HIT);
    }
    public void noticeThreat(LivingEntity threat, ThreatSelectionRules.Signal signal) {
        UndergroundMutantRules.Bounds ugBounds = undergroundBounds();
        if (ugBounds != null && (threat == null
                || !UndergroundMutantRules.allowsThreat(ugBounds, threat.getX(), threat.getY(), threat.getZ()))) {
            return;
        }
        if (!ThreatSelectionRules.replace(CombatPerception.contact(this, rememberedThreat, validThreat(rememberedThreat)),
                CombatPerception.contact(this, threat, validThreat(threat)), threat == rememberedThreat, signal)) return;
        rememberedThreat = threat;
        lastThreatPosition = threat.position();
        threatMemoryTicks = MutantCombatRules.THREAT_MEMORY_TICKS;
        clearInvestigation();
        setTarget(threat);
    }
    /** Called by CombatAwareness when gunshots, impacts, wounds or deaths occur within hearing range. */
    public void hearNoise(LivingEntity threat, Vec3 noise) {
        if (level().isClientSide || !isAlive() || isNoAi() || threat == null || threat == this || noise == null) return;
        long now = level().getGameTime();
        if (now - lastNoiseTick < MutantCombatRules.NOISE_THROTTLE_TICKS) return;
        if (!UndergroundMutantDirector.allowsNoise(this, noise)) return;
        lastNoiseTick = now;
        String kind = MutantContent.kind(getType()).id();
        if (MutantCombatRules.prey(kind)) {
            if (getTarget() == null && validFearSource(threat)
                    && distanceToSqr(noise) <= MutantCombatRules.FEAR_RANGE * MutantCombatRules.FEAR_RANGE) {
                panicFrom(threat);
            }
            return;
        }
        if (!com.raidpack.ai.compat.tacznpcs.NpcFactions.attacks(this, threat)) return;
        if (validThreat(threat) && !inAnomalyZone(threat)
                && distanceToSqr(threat) <= MutantCombatRules.NOISE_VISIBLE_AGGRO_RADIUS
                        * MutantCombatRules.NOISE_VISIBLE_AGGRO_RADIUS
                && CombatPerception.visible(this, threat)) {
            noticeThreat(threat, ThreatSelectionRules.Signal.GUNSHOT);
            return;
        }
        if (getTarget() != null || isEscapingAnomaly() || isFleeing() || ugReturningHome) return;
        double[] spread = AwarenessTiming.personalTarget(noise.x, noise.z, getUUID().getLeastSignificantBits(), 4.5D);
        Vec3 dest = new Vec3(spread[0], noise.y, spread[1]);
        if (level() instanceof ServerLevel server) {
            var ground = com.raidpack.ai.compat.tacznpcs.TaczSimulationAdapter.findWalkableGround(
                    server, this, dest.x, dest.y, dest.z);
            if (ground != null) dest = new Vec3(ground.x(), ground.y(), ground.z());
        }
        if (inAnomalyZone(dest.x, dest.y, dest.z, 0) || !withinTerritory(dest.x, dest.y, dest.z)) return;
        investigatePos = dest;
        investigateTicks = Math.max(investigateTicks,
                MutantCombatRules.investigateTicks(Math.sqrt(distanceToSqr(noise))));
    }
    public boolean isInvestigatingNoise() {
        return investigateTicks > 0 && investigatePos != null && getTarget() == null;
    }
    Vec3 investigatePosition() {
        return isInvestigatingNoise() ? investigatePos : null;
    }
    void clearInvestigation() {
        investigatePos = null;
        investigateTicks = 0;
    }
    /** Drops a hidden remembered threat after arriving at its last known spot and finding nobody there. */
    void expireLostThreat() {
        if (threatVisible) return;
        rememberedThreat = null;
        threatMemoryTicks = 0;
        setTarget(null);
    }
    private boolean enforceUndergroundTerritory() {
        UndergroundMutantRules.Bounds ugBounds = undergroundBounds();
        if (ugBounds == null) return false;
        BlockPos home = undergroundHome();
        if (home == null) return false;
        if (ugBounds.isHardBreach(getX(), getY(), getZ())) {
            ugReturningHome = false;
            rememberedThreat = null;
            threatMemoryTicks = 0;
            threatVisible = false;
            clearInvestigation();
            setTarget(null);
            getNavigation().stop();
            setDeltaMovement(Vec3.ZERO);
            teleportTo(home.getX() + 0.5D, home.getY(), home.getZ() + 0.5D);
            return true;
        }
        if (UndergroundMutantRules.shouldReturnHome(ugBounds, getX(), getY(), getZ())) {
            ugReturningHome = true;
        } else if (ugReturningHome) {
            boolean safeBack = UndergroundMutantRules.safeInsideInterior(ugBounds, getX(), getY(), getZ())
                    || distanceToSqr(home.getX() + 0.5D, home.getY(), home.getZ() + 0.5D) <= 16.0D;
            if (safeBack) {
                ugReturningHome = false;
            }
        }
        if (ugReturningHome) {
            rememberedThreat = null;
            threatMemoryTicks = 0;
            threatVisible = false;
            clearInvestigation();
            setTarget(null);
            if (Math.floorMod(tickCount + getId(), 5) == 0) {
                getNavigation().moveTo(home.getX() + 0.5D, home.getY(), home.getZ() + 0.5D, 1.15D);
            }
            return true;
        }
        return false;
    }
    private boolean validThreat(LivingEntity threat) {
        if (threat == null || !threat.isAlive() || threat.level() != level() || !canAttack(threat)
                || isAlliedTo(threat) || threat.isSpectator()
                || com.raidpack.ai.compat.tacznpcs.NpcFactions.sameDungeonGarrison(this, threat)
                || threat instanceof Player player && player.getAbilities().invulnerable) return false;
        UndergroundMutantRules.Bounds ugBounds = undergroundBounds();
        if (ugBounds != null && !UndergroundMutantRules.allowsThreat(
                ugBounds, threat.getX(), threat.getY(), threat.getZ())) return false;
        if (hazardDisengageTicks > 0 && threat.getUUID().equals(hazardDisengageTarget)
                && inAnomalyZone(threat)) return false;
        if (threat instanceof MutantEntity mutant && MutantCombatRules.related(
                MutantContent.kind(getType()).id(), MutantContent.kind(mutant.getType()).id())) return false;
        return MutantCombatRules.inPursuitRange(distanceToSqr(threat));
    }
    private void tickThreat() {
        LivingEntity target = getTarget();
        // Simulation encounters may supply a target directly.
        if (target != rememberedThreat && validThreat(target)) rememberThreat(target);
        if (!validThreat(rememberedThreat)) {
            rememberedThreat = null;
            threatMemoryTicks = 0;
        }
        threatVisible = rememberedThreat != null && CombatPerception.visible(this, rememberedThreat);
        if (threatVisible) {
            lastThreatPosition = rememberedThreat.position();
        }
        threatMemoryTicks = MutantCombatRules.threatMemory(threatMemoryTicks, threatVisible);
        if (threatMemoryTicks == 0) rememberedThreat = null;
        // Reassess even with a living remembered target: unreachable prey must not
        // suppress point-blank enemies or a pack's response to a new attacker.
        if (Math.floorMod(tickCount + getId(), 4) == 0) {
            boolean closeOnly = rememberedThreat != null && threatVisible;
            double range = closeOnly ? ThreatSelectionRules.CLOSE_RANGE : 40.0D;
            String kind = MutantContent.kind(getType()).id();
            boolean alert = rememberedThreat != null || isInvestigatingNoise() || pressureTicks > 0;
            ServerLevel serverLevel = level() instanceof ServerLevel sl ? sl : null;
            LivingEntity nearest = CombatPerception.nearby(this, range, other -> {
                if (!validThreat(other)
                        || !MutantCombatRules.allowSightTarget(inAnomalyZone(other))
                        || !com.raidpack.ai.compat.tacznpcs.NpcFactions.attacks(this, other)) {
                    return false;
                }
                if (closeOnly) return true;
                double angle = DetectionRules.horizontalAngleDegrees(getYRot(),
                        other.getX() - getX(), other.getZ() - getZ());
                DetectionRules.Posture posture = CombatPerception.postureOf(other);
                double envVis = serverLevel != null
                        ? CombatPerception.environmentAt(serverLevel, other).visibilityFactor() : 1.0D;
                double effective = MutantCombatRules.sightRange(kind, angle,
                        posture == DetectionRules.Posture.CROUCHING,
                        posture == DetectionRules.Posture.PRONE,
                        other.isSprinting(), envVis, alert);
                return distanceToSqr(other) <= effective * effective;
            });
            if (nearest != null) {
                noticeThreat(nearest, ThreatSelectionRules.Signal.SIGHT);
                threatVisible = rememberedThreat == nearest || threatVisible;
            }
        }
        if (getTarget() != rememberedThreat) setTarget(rememberedThreat);
    }
    Vec3 pursuitPosition() {
        return lastThreatPosition == null ? position() : lastThreatPosition;
    }
    /**
     * Prey answer is flight, not a fight: {@code EncounterRules} bars them from
     * attacking a player, so perception alone never gives them a target and a herd
     * used to stand still while a stalker walked right up to it. A visible danger
     * therefore starts a panic, and the herd breaks together.
     */
    private void tickFear() {
        // A prey that already has a target is defending itself; combat owns that.
        if (getTarget() != null) {
            fleeThreat = null;
            fleeTicks = 0;
            return;
        }
        if (fleeThreat != null) {
            boolean dangerValid = validFearSource(fleeThreat);
            int nextTicks = MutantCombatRules.stepFearTicks(
                    fleeTicks, dangerValid,
                    dangerValid ? distanceToSqr(fleeThreat) : Double.POSITIVE_INFINITY,
                    dangerValid && CombatPerception.visible(this, fleeThreat));
            if (nextTicks == 0) {
                fleeThreat = null;
                fleeTicks = 0;
            } else {
                fleeTicks = nextTicks;
                return;
            }
        }
        if (fleeTicks > 0) {
            fleeTicks--;
            return;
        }
        if (Math.floorMod(tickCount + getId(), 4) != 0) return;
        LivingEntity danger = CombatPerception.nearby(this, MutantCombatRules.FEAR_RANGE,
                other -> validFearSource(other)
                        && com.raidpack.ai.compat.tacznpcs.NpcFactions.attacks(other, this));
        if (danger != null) panicFrom(danger);
    }
    private boolean validFearSource(LivingEntity other) {
        if (other == null || other == this || !other.isAlive() || other.level() != level()
                || other.isSpectator()
                || other instanceof com.raidpack.ai.trade.BaseNpcState
                || (other instanceof Player player && player.getAbilities().invulnerable)) {
            return false;
        }
        if (other instanceof MutantEntity mutant && mutant.isBloodsucker()
                && !BloodsuckerRules.npcCanTrackVisually(mutant.serverCloakStrength())) {
            return false;
        }
        return true;
    }
    /** Starts a herd panic; nearby kin break with the stampede they can see. */
    void panicFrom(LivingEntity danger) {
        if (!validFearSource(danger)) return;
        boolean fresh = fleeTicks == 0 || fleeThreat != danger;
        startFlee(danger);
        if (!fresh) return;
        playSound(MutantContent.sound(getType(), "idle"), 1.1F, 1.25F);
        for (MutantEntity kin : nearbyKin(MutantCombatRules.PANIC_RADIUS)) {
            // A stampede travels by sight: cover or a hill keeps a herd calm.
            if (kin == this || !CombatPerception.visible(kin, danger) && !CombatPerception.visible(kin, this)) continue;
            kin.startFlee(danger);
        }
    }
    private void startFlee(LivingEntity danger) {
        fleeThreat = danger;
        fleeTicks = MutantCombatRules.FEAR_TICKS;
    }
    /** Prey running from a threat; the raid adapter must not walk or re-gaze the body. */
    public boolean isFleeing() {
        return fleeTicks > 0 && fleeThreat != null && getTarget() == null;
    }
    /** Active anomaly recoil; overrides combat, patrol and simulation walking. */
    public boolean isEscapingAnomaly() {
        return anomalyRecoilTicks > 0;
    }
    void triggerAnomalyEscape(int ticks) {
        anomalyRecoilTicks = Math.max(anomalyRecoilTicks, ticks);
    }
    void clearAnomalyEscape() {
        anomalyRecoilTicks = 0;
    }
    void disengageHazardTarget() {
        if (rememberedThreat != null) {
            hazardDisengageTarget = rememberedThreat.getUUID();
            hazardDisengageTicks = MutantCombatRules.ANOMALY_DISENGAGE_TICKS;
        }
        rememberedThreat = null;
        threatMemoryTicks = 0;
        threatVisible = false;
        setTarget(null);
    }
    boolean inAnomalyZone(LivingEntity entity) {
        return entity != null && inAnomalyZone(entity.getX(), entity.getY(), entity.getZ(), 0);
    }
    boolean inAnomalyZone(double x, double z, int margin) {
        return inAnomalyZone(x, getY(), z, margin);
    }
    boolean inAnomalyZone(double x, double y, double z, int margin) {
        // Underground facility mutants are adapted to the lab's ambient radiation zone
        // so they patrol and hunt inside instead of fleeing onto the surface.
        if (UndergroundMutantDirector.isUnderground(this)) return false;
        return level() instanceof ServerLevel server
                && AnomalyManager.insideAnomalyZone(server,
                        (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z), margin);
    }
    boolean nearAnomalyZone(int margin) {
        return inAnomalyZone(getX(), getY(), getZ(), margin);
    }
    boolean laneCrossesAnomalyZone(double x0, double z0, double x1, double z1, int margin) {
        if (UndergroundMutantDirector.isUnderground(this)) return false;
        return level() instanceof ServerLevel server
                && AnomalyManager.hazardIndex(server).segmentCrossesZone(
                        x0, getY(), z0, x1, getY(), z1, margin, 1.5D);
    }
    Vec3 findSafeEscapePoint() {
        if (!(level() instanceof ServerLevel server)) return null;
        int[] safe = AnomalyManager.hazardIndex(server).nearestSafePoint(
                getBlockX(), getBlockY(), getBlockZ(), 3, 48, 3, true,
                (x, z) -> server.hasChunk(x >> 4, z >> 4) && server.getWorldBorder().isWithinBounds(x, z));
        if (safe == null) {
            safe = AnomalyManager.hazardIndex(server).nearestSafePoint(
                    getBlockX(), getBlockY(), getBlockZ(), 1, 64, 4, true,
                    (x, z) -> server.hasChunk(x >> 4, z >> 4) && server.getWorldBorder().isWithinBounds(x, z));
        }
        if (safe == null) return null;
        var ground = StandingSurface.find(server, safe[0] + 0.5, getY(), safe[1] + 0.5,
                getBbWidth(), getBbHeight()).position();
        if (ground != null) return new Vec3(ground.x(), ground.y(), ground.z());
        int y = server.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, safe[0], safe[1]);
        if (Math.abs(y - getY()) > 6.0D) return null;
        return new Vec3(safe[0] + 0.5, y, safe[1] + 0.5);
    }
    LivingEntity fleeThreat() {
        return isFleeing() ? fleeThreat : null;
    }
    public boolean isRunning() { return entityData.get(DATA_RUNNING); }
    void setRunning(boolean running) { entityData.set(DATA_RUNNING, running); }

    public boolean isAttacking() { return entityData.get(DATA_ATTACK) != 0; }
    boolean isAttackMovementLocked() { return isAttacking() && attackMovementLocked; }
    void setAttackMovementLocked(boolean locked) {
        attackMovementLocked = locked;
        if (!locked) attackAdvance = Vec3.ZERO;
    }
    public MutantAttack activeAttack() {
        return switch (entityData.get(DATA_ATTACK)) {
            case 1 -> MutantAttack.MELEE;
            case 2 -> MutantAttack.SLAM;
            case 3 -> MutantAttack.MELEE_MOVE;
            default -> null;
        };
    }
    public long attackAge() { return Math.max(0, level().getGameTime() - entityData.get(DATA_ATTACK_START)); }
    /** Monotonic client-side attack clock, immune to server/client gameTime skew. */
    public float clientAttackAge(float partial) {
        if (!clientAttackActive) return 0F;
        return Mth.lerp(partial, prevClientAttackTicks, clientAttackTicks);
    }
    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (level().isClientSide && (DATA_ATTACK.equals(key) || DATA_ATTACK_START.equals(key))) {
            syncClientAttack(false);
        }
    }
    private void syncClientAttack(boolean fromTick) {
        byte type = entityData.get(DATA_ATTACK);
        long startKey = entityData.get(DATA_ATTACK_START);
        if (type == 0) {
            clientAttackActive = false;
            clientAttackType = 0;
            clientAttackJustStarted = false;
            prevClientAttackTicks = 0;
            clientAttackTicks = 0;
            return;
        }
        if (!clientAttackActive || type != clientAttackType || startKey != clientAttackStartKey) {
            clientAttackActive = true;
            clientAttackType = type;
            clientAttackStartKey = startKey;
            prevClientAttackTicks = 0;
            clientAttackTicks = fromTick ? 1 : 0;
            clientAttackJustStarted = !fromTick;
            return;
        }
        if (fromTick) {
            if (clientAttackJustStarted) {
                clientAttackJustStarted = false;
                prevClientAttackTicks = 0;
                clientAttackTicks = 1;
            } else {
                prevClientAttackTicks = clientAttackTicks;
                clientAttackTicks++;
            }
        }
    }
    void startAttack(MutantAttack attack, long now) {
        if (isBloodsucker() && (isCloaked() || isInvisible())) {
            revealBloodsucker(BloodsuckerRules.CLOAK_AMBUSH, BloodsuckerRules.AMBUSH_COOLDOWN_TICKS);
        }
        attackMovementLocked = true;
        entityData.set(DATA_ATTACK_START, now);
        byte code = switch (attack) {
            case MELEE -> 1;
            case SLAM -> 2;
            case MELEE_MOVE -> 3;
        };
        entityData.set(DATA_ATTACK, code);
    }
    void setAttackAdvance(Vec3 advance) { attackAdvance = advance; }
    void finishAttack() {
        attackAdvance = Vec3.ZERO;
        attackMovementLocked = false;
        entityData.set(DATA_ATTACK, (byte) 0);
    }

    @Override public void tick() {
        double beforeX = getX(), beforeY = getY(), beforeZ = getZ();
        super.tick();
        if (level().isClientSide) {
            syncClientAttack(true);
            prevCloakAmount = cloakAmount;
            prevCloakGlitch = cloakGlitch;
            if (isBloodsucker()) {
                byte pulse = entityData.get(DATA_CLOAK_PULSE);
                if (!cloakPulseReady) {
                    lastCloakPulse = pulse;
                    cloakAmount = isCloaked() ? 1.0F : 0.0F;
                    prevCloakAmount = cloakAmount;
                    cloakPulseReady = true;
                } else {
                    if (pulse != lastCloakPulse) {
                        lastCloakPulse = pulse;
                        byte state = cloakState();
                        if (state == BloodsuckerRules.CLOAK_DISRUPTED) {
                            cloakGlitch = 1.0F;
                            pendingWakeCapture = true;
                        } else if (state == BloodsuckerRules.CLOAK_AMBUSH) {
                            cloakGlitch = Math.max(cloakGlitch, 0.40F);
                            pendingWakeCapture = true;
                        } else if (state == BloodsuckerRules.CLOAK_STALKING) {
                            pendingWakeCapture = true;
                        }
                    }
                    cloakAmount = BloodsuckerRules.stepCloak(cloakAmount, cloakState());
                    cloakGlitch = BloodsuckerRules.stepGlitch(cloakGlitch);
                    if (deathTime > 0) {
                        cloakAmount = Math.max(0.0F, cloakAmount - 0.35F);
                    }
                }
            }
            previousTravel = travel;
            previousMotionSpeed = motionSpeed;
            prevMotionYaw = motionYaw;
            double dx = getX() - beforeX, dz = getZ() - beforeZ;
            float distance = (float) Math.sqrt(dx * dx + dz * dz);
            // Ignore teleports; unlike vanilla walkAnimation this does not cap fast strides.
            if (distance < 2) travel += distance;
            float sample = distance < 2 ? distance : motionSpeed;
            motionSpeed += (sample - motionSpeed) * .30F;
            if (deathTime > 0) return;
            if (!motionYawReady) {
                motionYaw = yBodyRot;
                prevMotionYaw = motionYaw;
                motionYawReady = true;
            }
            if (distance >= 2) {
                motionYaw = yBodyRot;
                prevMotionYaw = motionYaw;
                stillTicks = 0;
            } else if (isAttacking() || (isChimera() && chimeraPose() == ChimeraRules.POSE_COIL)) {
                stillTicks = 0;
                motionYaw = MutantLocomotion.steerYaw(motionYaw, getYRot(), 30F, .45F);
            } else if (distance > .008F) {
                stillTicks = 0;
                MutantLocomotion.Gait speciesGait = MutantLocomotion.gait(MutantContent.kind(getType()).id());
                motionYaw = MutantLocomotion.nextMotionYaw(motionYaw, getYRot(), dx, dz, speciesGait);
            } else if (++stillTicks > 4) {
                MutantLocomotion.Gait speciesGait = MutantLocomotion.gait(MutantContent.kind(getType()).id());
                motionYaw = MutantLocomotion.steerYaw(motionYaw, yBodyRot,
                        Math.min(14F, speciesGait.turnDegrees() * 0.75F), .22F);
            }
            if (isChimera() || isSnork()) {
                tickChimeraClientPose(getY() - beforeY);
            }
        }
    }

    private void tickChimeraClientPose(double dy) {
        boolean snork = isSnork();
        chPrevPoseAge = chPoseAge;
        chPrevSpecialWeight = chSpecialWeight;
        chPrevCrossWeight = chCrossWeight;
        chPrevPitch = chPitch;
        chPrevRoll = chRoll;
        double clampedDy = Math.abs(dy) < 2.0D ? dy : 0.0D;
        chClientVy = chClientVy * 0.40D + clampedDy * 0.60D;
        byte synced = chimeraPose();
        if (synced != chClientPose) {
            if (!snork && chClientPose == ChimeraRules.POSE_COIL) {
                chLastSpecialClip = "attack";
                chLastSpecialTime = ChimeraRules.coilClipTime(chPoseAge);
            } else if (chClientPose == ChimeraRules.POSE_LEAP) {
                chLastSpecialClip = snork ? "attack_move" : "attack";
                chLastSpecialTime = snork
                        ? PackMutantRules.snorkLeapClipTime(chPoseAge, chClientVy)
                        : ChimeraRules.leapClipTime(chPoseAge, chClientVy);
            } else if (chClientPose == ChimeraRules.POSE_LAND) {
                chLastSpecialClip = snork ? "attack_move" : "attack";
                chLastSpecialTime = snork
                        ? PackMutantRules.snorkLandClipTime(chPoseAge)
                        : ChimeraRules.landClipTime(chPoseAge);
            }
            chClientPrevPose = chClientPose;
            chClientPose = synced;
            chPrevPoseAge = 0.0F;
            chPoseAge = 0.0F;
            if (!snork && chClientPrevPose == ChimeraRules.POSE_COIL && chClientPose == ChimeraRules.POSE_LEAP) {
                chPrevCrossWeight = 0.0F;
                chCrossWeight = 0.0F;
            } else {
                chPrevCrossWeight = 1.0F;
                chCrossWeight = 1.0F;
            }
        } else if (chClientPose != ChimeraRules.POSE_NONE) {
            chPoseAge += 1.0F;
        }
        if (chClientPose != ChimeraRules.POSE_NONE) {
            chSpecialWeight = Math.min(1.0F, chSpecialWeight + 0.34F);
            chCrossWeight = Math.min(1.0F, chCrossWeight + 0.45F);
            if (!snork && chClientPose == ChimeraRules.POSE_COIL) {
                chLastSpecialClip = "attack";
                chLastSpecialTime = ChimeraRules.coilClipTime(chPoseAge);
            } else if (chClientPose == ChimeraRules.POSE_LEAP) {
                chLastSpecialClip = snork ? "attack_move" : "attack";
                chLastSpecialTime = snork
                        ? PackMutantRules.snorkLeapClipTime(chPoseAge, chClientVy)
                        : ChimeraRules.leapClipTime(chPoseAge, chClientVy);
            } else if (chClientPose == ChimeraRules.POSE_LAND) {
                chLastSpecialClip = snork ? "attack_move" : "attack";
                chLastSpecialTime = snork
                        ? PackMutantRules.snorkLandClipTime(chPoseAge)
                        : ChimeraRules.landClipTime(chPoseAge);
            }
        } else {
            chSpecialWeight = Math.max(0.0F, chSpecialWeight - 0.34F);
        }
        boolean airborneLeap = chClientPose == ChimeraRules.POSE_LEAP && !onGround();
        float targetPitch = snork
                ? PackMutantRules.snorkLeapPitchDegrees(chClientVy, airborneLeap)
                : ChimeraRules.leapPitchDegrees(chClientVy, airborneLeap);
        chPitch += (targetPitch - chPitch) * (airborneLeap ? 0.45F : 0.38F);
        if (Math.abs(chPitch) < 0.08F && !airborneLeap) chPitch = 0.0F;

        float yawDelta = Mth.wrapDegrees(motionYaw - prevMotionYaw);
        float targetRoll = !snork && chClientPose == ChimeraRules.POSE_NONE && onGround() && !isAttacking()
                ? ChimeraRules.turnRollDegrees(yawDelta, motionSpeed) : 0.0F;
        chRoll += (targetRoll - chRoll) * 0.32F;
        if (Math.abs(chRoll) < 0.08F && Math.abs(targetRoll) < 0.08F) chRoll = 0.0F;
    }
    @Override protected float tickHeadTurn(float yRot, float animStep) {
        MutantLocomotion.Gait gait = MutantLocomotion.gait(MutantContent.kind(getType()).id());
        float target = MutantLocomotion.bodyTargetYaw(yRot, getYRot());
        this.yBodyRot = MutantLocomotion.steerYaw(this.yBodyRot, target, gait.turnDegrees(), gait.ease());
        return animStep;
    }
    @Override public void travel(Vec3 input) {
        if (!isEffectiveAi()) {
            super.travel(input);
            return;
        }
        if (isInWater() || isInLava() || isFallFlying()) {
            super.travel(input);
            rememberVanilla();
            return;
        }
        float friction = groundFriction();
        float slip = friction * .91F;
        Vec3 motion = getDeltaMovement();
        if (!onGround() || unexpected(motion, slip)) {
            super.travel(input);
            rememberVanilla();
            return;
        }
        if (inertiaAir) {
            inertiaAir = false;
            if (lungeGraceTicks > 8) {
                // Bleed off landing slide so leaping predators stick the landing instead of skating past.
                inertiaX *= 0.45D;
                inertiaZ *= 0.45D;
            }
        }
        boolean attackDrive = isAttackMovementLocked();
        Vec3 wish = attackDrive ? attackAdvance : wishPlanar(input, friction, slip);
        MutantLocomotion.Gait gait = MutantLocomotion.gait(MutantContent.kind(getType()).id());
        double[] steered = new double[2];
        float accelerate = attackDrive ? MutantCombatRules.ATTACK_ACCELERATION : gait.accelerate();
        float brake = attackDrive ? MutantCombatRules.ATTACK_BRAKING : gait.brake();
        MutantLocomotion.steerPlanar(inertiaX, inertiaZ, wish.x, wish.z, accelerate, brake, steered);
        inertiaX = steered[0];
        inertiaZ = steered[1];
        if (wish.lengthSqr() < 1.0E-8 && inertiaX * inertiaX + inertiaZ * inertiaZ < 1.0E-5) {
            inertiaX = 0;
            inertiaZ = 0;
        }
        setDeltaMovement(inertiaX, motion.y, inertiaZ);
        super.travel(Vec3.ZERO);
        Vec3 after = getDeltaMovement();
        double lostX = after.x - inertiaX * slip;
        double lostZ = after.z - inertiaZ * slip;
        if (horizontalCollision && lostX * lostX + lostZ * lostZ > .0004 && slip > .05F) {
            inertiaX = after.x / slip;
            inertiaZ = after.z / slip;
        }
        inertiaReady = true;
        inertiaAir = false;
    }
    private boolean unexpected(Vec3 motion, float slip) {
        if (!inertiaReady) return false;
        double expectedX = inertiaAir ? inertiaX : inertiaX * slip;
        double expectedZ = inertiaAir ? inertiaZ : inertiaZ * slip;
        double dx = motion.x - expectedX, dz = motion.z - expectedZ;
        return dx * dx + dz * dz > .0064;
    }
    private void rememberVanilla() {
        Vec3 after = getDeltaMovement();
        if (onGround()) {
            float slip = groundFriction() * .91F;
            inertiaX = slip > .05F ? after.x / slip : after.x;
            inertiaZ = slip > .05F ? after.z / slip : after.z;
            inertiaAir = false;
        } else {
            inertiaX = after.x;
            inertiaZ = after.z;
            inertiaAir = true;
        }
        inertiaReady = true;
    }
    private float groundFriction() {
        float friction = level().getBlockState(getBlockPosBelowThatAffectsMyMovement()).getBlock().getFriction();
        return friction > .05F && friction <= 1F ? friction : .6F;
    }
    private Vec3 wishPlanar(Vec3 input, float friction, float slip) {
        float influence = getSpeed() * (.21600002F / (friction * friction * friction));
        double scale = 1D / Math.max(.02D, 1D - slip);
        return relativePlanar(input, influence, getYRot()).scale(scale);
    }
    private static Vec3 relativePlanar(Vec3 relative, float speed, float yaw) {
        double lengthSqr = relative.x * relative.x + relative.z * relative.z;
        if (lengthSqr < 1.0E-7) return Vec3.ZERO;
        double scale = speed / (lengthSqr > 1D ? Math.sqrt(lengthSqr) : 1D);
        float sin = Mth.sin(yaw * ((float) Math.PI / 180F));
        float cos = Mth.cos(yaw * ((float) Math.PI / 180F));
        double x = relative.x * scale, z = relative.z * scale;
        return new Vec3(x * cos - z * sin, 0, z * cos + x * sin);
    }
    @Override public void move(MoverType type, Vec3 movement) {
        boolean narrow = type == MoverType.SELF && slopeFooting();
        if (narrow) {
            double inset = (getBbWidth() - MutantSlopeRules.FOOT_WIDTH) * 0.5D;
            setBoundingBox(getBoundingBox().deflate(inset, 0, inset));
        }
        try {
            super.move(type, movement);
        } finally {
            if (narrow) setBoundingBox(makeBoundingBox());
        }
        if (type == MoverType.SELF) FramedSlopeBody.stick(this);
    }

    private boolean slopeFooting() {
        if (getBbWidth() <= 0.8F) return false;
        AABB box = getBoundingBox();
        int x0 = Mth.floor(box.minX);
        int x1 = Mth.floor(box.maxX);
        int y0 = Mth.floor(box.minY - 0.05D);
        int y1 = Mth.floor(box.minY + 0.2D);
        int z0 = Mth.floor(box.minZ);
        int z1 = Mth.floor(box.maxZ);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        boolean slope = false;
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    BlockState state = level().getBlockState(pos.set(x, y, z));
                    if (state.isAir()) continue;
                    if (FramedGround.standable(level(), pos)) slope = true;
                    else if (state.isCollisionShapeFullBlock(level(), pos)) return false;
                }
            }
        }
        return slope;
    }

    public float travel(float partial) { return previousTravel + (travel - previousTravel) * partial; }
    /** Advances smoothed, playback-rate-clamped locomotion phases once per client tick. */
    public void advanceLocomotion(float walkClipSpeed, float walkDuration,
                                  float runClipSpeed, float runDuration) {
        if (phaseSampleTick == tickCount) return;
        phaseSampleTick = tickCount;
        if (walkDuration > 0 && walkTime >= walkDuration) walkTime %= walkDuration;
        if (runDuration > 0 && runTime >= runDuration) runTime %= runDuration;
        prevWalkTime = walkTime;
        prevRunTime = runTime;
        float turnYawDelta = Mth.wrapDegrees(motionYaw - prevMotionYaw);
        float walkSpeed = MutantLocomotion.effectiveStrideSpeed(
                motionSpeed, turnYawDelta, onGround(), isAttacking());
        float walkBps = walkSpeed * 20F;
        if (walkBps >= .04F) {
            float walkRate = Math.min(1.85F, walkBps / Math.max(.4F, walkClipSpeed));
            walkTime += walkRate * .05F;
        }
        float runBps = motionSpeed * 20F;
        if (runBps >= .05F) {
            float runRate = Math.min(2.45F, runBps / Math.max(.4F, runClipSpeed));
            runTime += runRate * .05F;
        }
    }
    public float walkTime(float partial) { return prevWalkTime + (walkTime - prevWalkTime) * partial; }
    public float runTime(float partial) { return prevRunTime + (runTime - prevRunTime) * partial; }
    public float motionSpeed(float partial) { return previousMotionSpeed + (motionSpeed - previousMotionSpeed) * partial; }
    public float effectiveMotionSpeed(float partial) {
        float base = motionSpeed(partial);
        float turnYawDelta = Mth.wrapDegrees(motionYaw - prevMotionYaw);
        return MutantLocomotion.effectiveStrideSpeed(base, turnYawDelta, onGround(), isAttacking());
    }
    public boolean hasMotionYaw() { return motionYawReady; }
    public float motionYaw(float partial) { return Mth.rotLerp(partial, prevMotionYaw, motionYaw); }
    public boolean strideMoving() { return strideMoving; }
    public boolean strideRunning() { return strideRunning; }
    public void setStride(boolean moving, boolean running) {
        strideMoving = moving;
        strideRunning = running;
    }
    public void noteGait(String next) {
        if (gaitSampleTick == tickCount) return;
        gaitSampleTick = tickCount;
        if (!next.equals(gait)) {
            gaitFrom = gait;
            gait = next;
            prevGaitBlend = 0;
            gaitBlend = 0;
            return;
        }
        prevGaitBlend = gaitBlend;
        if (gaitBlend < GAIT_BLEND_TICKS) gaitBlend++;
    }
    public String gaitFrom() { return gaitFrom; }
    public float gaitBlend(float partial) {
        float to = gaitBlend / (float) GAIT_BLEND_TICKS;
        float from = prevGaitBlend / (float) GAIT_BLEND_TICKS;
        return Mth.lerp(partial, from, to);
    }
    @Override public boolean hurt(net.minecraft.world.damagesource.DamageSource source, float amount) {
        float effectiveAmount = (!level().isClientSide && isPseudogiant())
                ? amount * PseudogiantRules.incomingDamageScale(pgWallStaggered)
                : amount;
        boolean wasPgEnraged = !level().isClientSide && isPseudogiant() && isPseudogiantEnraged();
        boolean hurt = super.hurt(source, effectiveAmount);
        if (hurt && !level().isClientSide && isPseudogiant() && isAlive()) {
            pgBurstDamage += effectiveAmount;
            pgBurstTicks = PseudogiantRules.BURST_WINDOW_TICKS;
            boolean triggerRoar = false;
            if (pgBurstDamage >= PseudogiantRules.BURST_ENRAGE_DAMAGE) {
                pgBurstDamage = 0.0F;
                pgBurstTicks = 0;
                pgEnrageTicks = Math.max(pgEnrageTicks, PseudogiantRules.BURST_ENRAGE_TICKS);
                if (!wasPgEnraged) triggerRoar = true;
            }
            if (!pgWoundedRoarDone && getHealth() / Math.max(1.0F, getMaxHealth()) <= PseudogiantRules.ENRAGE_HEALTH_FRACTION) {
                pgWoundedRoarDone = true;
                triggerRoar = true;
            }
            if (triggerRoar) {
                emitPseudogiantFeedback(PseudogiantFeedbackPacket.KIND_ROAR,
                        getX(), getY(), getZ(), (float) PseudogiantRules.ROAR_SHAKE_RANGE, 0.85F, null);
                playSound(MutantContent.sound(getType(), "attack"), 2.0F, 0.56F);
            }
        }
        if (hurt && !level().isClientSide && isChimera() && isAlive()) {
            if (chimeraPose() == ChimeraRules.POSE_COIL) {
                chCoilDamage += effectiveAmount;
            }
            chBurstDamage += effectiveAmount;
            chBurstTicks = ChimeraRules.CLOSE_BURST_WINDOW_TICKS;
        }
        if (hurt && !level().isClientSide && isBloodsucker()) {
            if (isCloaked() || isInvisible()) {
                // Shattering cloak shifts into EXPOSED without counting the break hit as exposed burst fire.
                recentDamageSum = 0.0F;
                recentDamageTicks = 0;
                revealBloodsucker(BloodsuckerRules.CLOAK_DISRUPTED, BloodsuckerRules.DISRUPT_COOLDOWN_TICKS);
            } else {
                recentDamageSum += amount;
                recentDamageTicks = BloodsuckerRules.BURST_WINDOW_TICKS;
            }
        }
        if (hurt && !level().isClientSide && source instanceof AnomalyImpactDamage && isAlive()
                && inAnomalyZone(getX(), getZ(), 0)) {
            finishAttack();
            triggerAnomalyEscape(MutantCombatRules.ANOMALY_ESCAPE_TICKS);
            if (inAnomalyZone(rememberedThreat)) disengageHazardTarget();
        }
        if (hurt && !level().isClientSide && source.getEntity() instanceof LivingEntity attacker
                && validThreat(attacker)) {
            pressureTicks = 160;
            if (isAlive()) rememberThreat(attacker);
            // Do not throttle wounds with the howl: even the first lethal bullet alerts kin.
            alertPack(attacker, !isAlive(), isAlive() ? 48 : 64);
        }
        return hurt;
    }
    @Override protected net.minecraft.sounds.SoundEvent getAmbientSound() {
        if (isBloodsucker() && isCloaked()) return null;
        return MutantContent.sound(getType(), "idle");
    }
    @Override public int getAmbientSoundInterval() {
        return "cat".equals(MutantContent.kind(getType()).id()) ? 160 : super.getAmbientSoundInterval();
    }
    @Override protected float getSoundVolume() {
        return "cat".equals(MutantContent.kind(getType()).id()) ? 0.68F : super.getSoundVolume();
    }
    @Override protected net.minecraft.sounds.SoundEvent getHurtSound(net.minecraft.world.damagesource.DamageSource source) {
        return MutantContent.sound(getType(), "pain");
    }
    @Override protected net.minecraft.sounds.SoundEvent getDeathSound() {
        return MutantContent.sound(getType(), "death");
    }
    @Override protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(DATA_CORPSE, false);
        entityData.define(DATA_RUNNING, false);
        entityData.define(DATA_ATTACK, (byte) 0);
        entityData.define(DATA_ATTACK_START, 0L);
        entityData.define(DATA_CLOAK_STATE, BloodsuckerRules.CLOAK_VISIBLE);
        entityData.define(DATA_CLOAK_PULSE, (byte) 0);
        entityData.define(DATA_CHIMERA_POSE, ChimeraRules.POSE_NONE);
    }
    /** True once {@code CorpseSpawnEvents} replaced this body with a ragdoll. */
    public boolean hasCorpse() { return entityData.get(DATA_CORPSE); }
    /** Marks the body as replaced; the renderer stops drawing the living model. */
    public void markCorpseSpawned() { entityData.set(DATA_CORPSE, true); }
    @Override public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }
}
