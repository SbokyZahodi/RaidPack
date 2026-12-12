package com.raidpack.ai.mutant;

import com.raidpack.ai.awareness.CombatPerception;
import com.raidpack.ai.awareness.ThreatSelectionRules;
import com.raidpack.anomalies.AnomalyImpactDamage;
import com.raidpack.anomalies.AnomalyManager;
import com.raidpack.world.StandingSurface;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.level.levelgen.Heightmap;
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
import java.util.List;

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
    private Vec3 attackAdvance = Vec3.ZERO;
    /** Ticks until the snork may lunge again. */
    private int lungeCooldown;
    /** Ticks until the bloodsucker may vanish again. */
    private int vanishCooldown;
    /** Ticks the bloodsucker has been invisible in the current stalk. */
    private int hiddenTicks;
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
        goalSelector.addGoal(3, new WaterAvoidingRandomStrollGoal(this, .50) {
            { setInterval(10); }
            @Override public boolean canUse() {
                if (getTarget() != null || isEscapingAnomaly() || getTags().contains(
                        com.raidpack.ai.compat.tacznpcs.TaczSimulationAdapter.TAG)) return false;
                if (getTags().contains(RaidMutantDirector.QUEST_ENTITY_TAG)) {
                    var data = getPersistentData();
                    if (!data.contains(RaidMutantDirector.HOME_KEY))
                        data.putLong(RaidMutantDirector.HOME_KEY, blockPosition().asLong());
                    restrictTo(BlockPos.of(data.getLong(RaidMutantDirector.HOME_KEY)), 16);
                }
                return super.canUse();
            }
            @Override public boolean canContinueToUse() {
                return getTarget() == null && !isEscapingAnomaly() && super.canContinueToUse();
            }
            @Override protected Vec3 getPosition() {
                for (int attempt = 0; attempt < 6; attempt++) {
                    Vec3 candidate = super.getPosition();
                    if (candidate == null) return null;
                    if (!inAnomalyZone(candidate.x, candidate.z, 1)) return candidate;
                }
                return null;
            }
        });
        goalSelector.addGoal(4, new LookAtPlayerGoal(this, Player.class, 8));
        goalSelector.addGoal(5, new RandomLookAroundGoal(this));
        // Perception and threat memory have one owner (tickThreat). Vanilla target
        // goals used to clear communicated targets when their own range/LOS expired.
    }
    @Override public void aiStep() {
        if (!level().isClientSide && isAlive() && !isNoAi()) {
            tickThreat();
            if (MutantCombatRules.prey(MutantContent.kind(getType()).id())) tickFear();
        }
        super.aiStep();
        if (level().isClientSide || !isAlive() || isNoAi()) return;
        // Saved entities retain their old base attributes. Apply the species balance
        // once to existing mobs too; equipment/effect modifiers remain intact.
        if (!speedInitialized) {
            getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(MutantCombatRules.baseSpeed(MutantContent.kind(getType()).id()));
            getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(40);
            var step = getAttribute(ForgeMod.STEP_HEIGHT_ADDITION.get());
            if (step != null) step.setBaseValue(MutantSlopeRules.STEP_BONUS);
            speedInitialized = true;
        }
        if (lungeCooldown > 0) lungeCooldown--;
        if (vanishCooldown > 0) vanishCooldown--;
        if (howlCooldown > 0) howlCooldown--;
        if (packAlertCooldown > 0) packAlertCooldown--;
        if (pressureTicks > 0) pressureTicks--;
        if (anomalyRecoilTicks > 0) anomalyRecoilTicks--;
        if (hazardDisengageTicks > 0 && --hazardDisengageTicks == 0) hazardDisengageTarget = null;
        if (Math.floorMod(tickCount + getId(), 4) == 0 && inAnomalyZone(getX(), getZ(), 0)) {
            anomalyRecoilTicks = Math.max(anomalyRecoilTicks, 40);
        }
        LivingEntity target = getTarget();
        if (target != null && target.isAlive()) {
            if ((packAlertCooldown == 0 || !target.getUUID().equals(alertedTarget))
                    && threatVisible) {
                alertPack(target, false);
                alertedTarget = target.getUUID();
                packAlertCooldown = 60;
            }
        } else {
            alertedTarget = null;
            if (!isEscapingAnomaly() && !isFleeing()) setRunning(false);
        }
        switch (MutantContent.kind(getType()).id()) {
            case "snork", "chimera", "cat" -> { if (!isAttacking() && !isEscapingAnomaly()) tickLunge(); }
            case "krovosos" -> { if (!isAttacking()) tickVanish(); }
            case "dog", "pseudodog" -> tickHowl();
            default -> { }
        }
    }
    /** Snork: a lunging leap that closes the last stretch onto its prey. */
    private void tickLunge() {
        LivingEntity target = getTarget();
        if (target == null || !onGround() || lungeCooldown > 0 || !getSensing().hasLineOfSight(target)) return;
        String kind = MutantContent.kind(getType()).id();
        double distance = distanceTo(target);
        double maxDistance = "cat".equals(kind) ? 6 : "chimera".equals(kind) ? 12 : 10;
        if (distance < 3 || distance > maxDistance || Math.abs(target.getY() - getY()) > 3) return;
        Vec3 direction = target.position().subtract(position()).multiply(1, 0, 1);
        if (direction.lengthSqr() < 1.0E-6) return;
        Vec3 norm = direction.normalize();
        Vec3 landing = target.position().add(norm.scale(2.0));
        if (!MutantCombatRules.allowSpecialAdvance(inAnomalyZone(target),
                laneCrossesAnomalyZone(getX(), getZ(), landing.x, landing.z, 0))) return;
        Vec3 leap = norm.scale("chimera".equals(kind) ? 1.2 : "cat".equals(kind) ? .75 : .9);
        setDeltaMovement(leap.x, "cat".equals(kind) ? .35 : .55, leap.z);
        hasImpulse = true;
        lungeCooldown = "chimera".equals(kind) ? 100 : "cat".equals(kind) ? 60 : 80;
        playSound(MutantContent.sound(getType(), "attack"), 1, 0.8F);
    }
    /** Bloodsucker: stalks invisible, sheds the veil briefly on every strike or wound. */
    private void tickVanish() {
        LivingEntity target = getTarget();
        if (target == null) {
            if (isInvisible()) unVanish(0);
            return;
        }
        if (isInvisible()) {
            hiddenTicks++;
            if (hiddenTicks > 200) unVanish(100);
            return;
        }
        if (vanishCooldown == 0 && distanceTo(target) > 5) {
            setInvisible(true);
            hiddenTicks = 0;
            if (level() instanceof ServerLevel server) {
                server.sendParticles(ParticleTypes.CLOUD, getX(), getY() + getBbHeight() * 0.5,
                        getZ(), 10, 0.3, 0.4, 0.3, 0.02);
            }
        }
    }
    private void unVanish(int cooldown) {
        setInvisible(false);
        vanishCooldown = cooldown;
        if (level() instanceof ServerLevel server) {
            server.sendParticles(ParticleTypes.CLOUD, getX(), getY() + getBbHeight() * 0.5,
                    getZ(), 10, 0.3, 0.4, 0.3, 0.02);
        }
    }
    /** Pseudogiant: a shockwave slam that hurls every creature around the epicentre. */
    void performSlam() {
        double damage = getAttributeValue(Attributes.ATTACK_DAMAGE) * 1.5;
        for (LivingEntity victim : level().getEntitiesOfClass(LivingEntity.class,
                getBoundingBox().inflate(6), entity -> entity != this && entity.isAlive())) {
            victim.hurt(damageSources().mobAttack(this), (float) damage);
            Vec3 away = victim.position().subtract(position()).normalize();
            victim.setDeltaMovement(victim.getDeltaMovement().add(away.x * 1.2, 0.5, away.z * 1.2));
            victim.hurtMarked = true;
        }
        playSound(MutantContent.sound(getType(), "attack"), 2, 0.7F);
    }
    /** Canine packs: a howl in combat calls nearby packs of the same kind onto the prey. */
    private void tickHowl() {
        LivingEntity target = getTarget();
        if (target == null || howlCooldown > 0) return;
        howlCooldown = 400;
        playSound(MutantContent.sound(getType(), "idle"), 3, 1);
        alertPack(target, false);
    }
    /** Shared hurt alarm includes fatal shots and works for summon/egg packs as well. */
    private void alertPack(LivingEntity threat, boolean casualty) {
        if (!validThreat(threat)) return;
        for (MutantEntity kin : nearbyKin(casualty ? 64 : 48)) {
            if (kin == this) continue;
            kin.noticeThreat(threat, ThreatSelectionRules.Signal.ALLY_HIT);
            if (casualty) kin.pressureTicks = Math.max(kin.pressureTicks, 160);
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
        if (!ThreatSelectionRules.replace(CombatPerception.contact(this, rememberedThreat, validThreat(rememberedThreat)),
                CombatPerception.contact(this, threat, validThreat(threat)), threat == rememberedThreat, signal)) return;
        rememberedThreat = threat;
        lastThreatPosition = threat.position();
        threatMemoryTicks = MutantCombatRules.THREAT_MEMORY_TICKS;
        setTarget(threat);
    }
    private boolean validThreat(LivingEntity threat) {
        if (threat == null || !threat.isAlive() || threat.level() != level() || !canAttack(threat)
                || isAlliedTo(threat) || threat.isSpectator()
                || threat instanceof Player player && player.getAbilities().invulnerable) return false;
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
            double range = rememberedThreat != null && threatVisible ? ThreatSelectionRules.CLOSE_RANGE : 40;
            LivingEntity nearest = CombatPerception.nearby(this, range, other -> validThreat(other)
                    && MutantCombatRules.allowSightTarget(inAnomalyZone(other))
                    && com.raidpack.ai.compat.tacznpcs.NpcFactions.attacks(this, other));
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
        if (fleeTicks > 0) fleeTicks--;
        // A prey that already has a target is defending itself; combat owns that.
        if (getTarget() != null) {
            fleeThreat = null;
            fleeTicks = 0;
            return;
        }
        if (fleeThreat != null && (!fleeThreat.isAlive() || fleeThreat.level() != level()
                || MutantCombatRules.panicEnds(distanceToSqr(fleeThreat), CombatPerception.visible(this, fleeThreat)))) {
            fleeThreat = null;
            fleeTicks = 0;
        }
        if (fleeTicks > 0) return;
        if (Math.floorMod(tickCount + getId(), 4) != 0) return;
        LivingEntity danger = CombatPerception.nearby(this, MutantCombatRules.FEAR_RANGE,
                other -> other != this && com.raidpack.ai.compat.tacznpcs.NpcFactions.attacks(other, this));
        if (danger != null) panicFrom(danger);
    }
    /** Starts a herd panic; nearby kin break with the stampede they can see. */
    void panicFrom(LivingEntity danger) {
        if (danger == null || danger == this || !danger.isAlive()) return;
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
        return entity != null && inAnomalyZone(entity.getX(), entity.getZ(), 0);
    }
    boolean inAnomalyZone(double x, double z, int margin) {
        return level() instanceof ServerLevel server
                && AnomalyManager.insideAnomalyZone(server, (int) Math.floor(x), (int) Math.floor(z), margin);
    }
    boolean nearAnomalyZone(int margin) {
        return inAnomalyZone(getX(), getZ(), margin);
    }
    boolean laneCrossesAnomalyZone(double x0, double z0, double x1, double z1, int margin) {
        return level() instanceof ServerLevel server
                && AnomalyManager.hazardIndex(server).segmentCrossesZone(x0, z0, x1, z1, margin, 1.5D);
    }
    Vec3 findSafeEscapePoint() {
        if (!(level() instanceof ServerLevel server)) return null;
        int[] safe = AnomalyManager.hazardIndex(server).nearestSafePoint(
                getBlockX(), getBlockZ(), 3, 48, 3, true,
                (x, z) -> server.hasChunk(x >> 4, z >> 4) && server.getWorldBorder().isWithinBounds(x, z));
        if (safe == null) {
            safe = AnomalyManager.hazardIndex(server).nearestSafePoint(
                    getBlockX(), getBlockZ(), 1, 64, 4, true,
                    (x, z) -> server.hasChunk(x >> 4, z >> 4) && server.getWorldBorder().isWithinBounds(x, z));
        }
        if (safe == null) return null;
        var ground = StandingSurface.find(server, safe[0] + 0.5, getY(), safe[1] + 0.5,
                getBbWidth(), getBbHeight()).position();
        if (ground != null) return new Vec3(ground.x(), ground.y(), ground.z());
        int y = server.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, safe[0], safe[1]);
        return new Vec3(safe[0] + 0.5, y, safe[1] + 0.5);
    }
    LivingEntity fleeThreat() {
        return isFleeing() ? fleeThreat : null;
    }
    public boolean isRunning() { return entityData.get(DATA_RUNNING); }
    void setRunning(boolean running) { entityData.set(DATA_RUNNING, running); }

    boolean isAttacking() { return entityData.get(DATA_ATTACK) != 0; }
    public MutantAttack activeAttack() {
        return switch (entityData.get(DATA_ATTACK)) {
            case 1 -> MutantAttack.MELEE;
            case 2 -> MutantAttack.SLAM;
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
        if (isInvisible()) unVanish(100);
        entityData.set(DATA_ATTACK_START, now);
        entityData.set(DATA_ATTACK, (byte) (attack == MutantAttack.MELEE ? 1 : 2));
    }
    void setAttackAdvance(Vec3 advance) { attackAdvance = advance; }
    void finishAttack() {
        attackAdvance = Vec3.ZERO;
        entityData.set(DATA_ATTACK, (byte) 0);
    }

    @Override public void tick() {
        double beforeX = getX(), beforeZ = getZ();
        super.tick();
        if (level().isClientSide) {
            syncClientAttack(true);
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
            } else if (isAttacking()) {
                stillTicks = 0;
                motionYaw = MutantLocomotion.steerYaw(motionYaw, getYRot(), 30F, .45F);
            } else if (distance > .02F) {
                stillTicks = 0;
                MutantLocomotion.Gait speciesGait = MutantLocomotion.gait(MutantContent.kind(getType()).id());
                float heading = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90F;
                float maxTurn = Math.max(20F, speciesGait.turnDegrees() * 1.5F);
                motionYaw = MutantLocomotion.steerYaw(motionYaw, heading, maxTurn, .38F);
            } else if (++stillTicks > 4) {
                motionYaw = MutantLocomotion.steerYaw(motionYaw, yBodyRot, 16F, .25F);
            }
        }
    }
    @Override protected float tickHeadTurn(float yRot, float animStep) {
        MutantLocomotion.Gait gait = MutantLocomotion.gait(MutantContent.kind(getType()).id());
        this.yBodyRot = MutantLocomotion.steerYaw(this.yBodyRot, yRot, gait.turnDegrees(), gait.ease());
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
        if (inertiaAir) inertiaAir = false;
        boolean attacking = isAttacking();
        Vec3 wish = attacking ? attackAdvance : wishPlanar(input, friction, slip);
        MutantLocomotion.Gait gait = MutantLocomotion.gait(MutantContent.kind(getType()).id());
        double[] steered = new double[2];
        float accelerate = attacking ? MutantCombatRules.ATTACK_ACCELERATION : gait.accelerate();
        float brake = attacking ? MutantCombatRules.ATTACK_BRAKING : gait.brake();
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
        float blocksPerSec = motionSpeed * 20F;
        if (blocksPerSec < .05F) return;
        float walkRate = Math.min(1.85F, blocksPerSec / Math.max(.4F, walkClipSpeed));
        float runRate = Math.min(2.10F, blocksPerSec / Math.max(.4F, runClipSpeed));
        walkTime += walkRate * .05F;
        runTime += runRate * .05F;
    }
    public float walkTime(float partial) { return prevWalkTime + (walkTime - prevWalkTime) * partial; }
    public float runTime(float partial) { return prevRunTime + (runTime - prevRunTime) * partial; }
    public float motionSpeed(float partial) { return previousMotionSpeed + (motionSpeed - previousMotionSpeed) * partial; }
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
        boolean hurt = super.hurt(source, amount);
        if (hurt && isInvisible()) unVanish(100); // Pain breaks the veil.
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
            alertPack(attacker, !isAlive());
        }
        return hurt;
    }
    @Override protected net.minecraft.sounds.SoundEvent getAmbientSound() {
        return MutantContent.sound(getType(), "idle");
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
    }
    /** True once {@code CorpseSpawnEvents} replaced this body with a ragdoll. */
    public boolean hasCorpse() { return entityData.get(DATA_CORPSE); }
    /** Marks the body as replaced; the renderer stops drawing the living model. */
    public void markCorpseSpawned() { entityData.set(DATA_CORPSE, true); }
    @Override public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }
}
