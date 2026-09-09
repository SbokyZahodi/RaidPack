package com.example.examplemod.ai.mutant;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.*;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;

/**
 * Server-authoritative melee creature; source animations are client presentation only.
 *
 * <p>Species mechanics live here on top of the shared melee brain: the snork
 * lunges, the bloodsucker stalks unseen, the pseudogiant's slam knocks
 * everything back and canine packs howl for their kin. All reactions are
 * server-side cooldown loops — no extra goals, so TACZ-facing simulation
 * movement rules keep working.</p>
 */
public final class MutantEntity extends Monster {
    /** Set server-side once a ragdoll corpse took over the body presentation. */
    private static final EntityDataAccessor<Boolean> DATA_CORPSE =
            SynchedEntityData.defineId(MutantEntity.class, EntityDataSerializers.BOOLEAN);
    public int attackAnimationTick = -100;
    /** Ticks until the snork may lunge again. */
    private int lungeCooldown;
    /** Ticks until the pseudogiant may slam again. */
    private int slamCooldown;
    /** Ticks until the bloodsucker may vanish again. */
    private int vanishCooldown;
    /** Ticks the bloodsucker has been invisible in the current stalk. */
    private int hiddenTicks;
    /** Ticks until the canine pack may howl again. */
    private int howlCooldown;

    public MutantEntity(EntityType<? extends Monster> type, Level level) { super(type, level); }
    @Override protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new MeleeAttackGoal(this, 1.2, false));
        goalSelector.addGoal(2, new WaterAvoidingRandomStrollGoal(this, .8));
        goalSelector.addGoal(3, new LookAtPlayerGoal(this, Player.class, 8));
        goalSelector.addGoal(4, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }
    @Override public void aiStep() {
        super.aiStep();
        if (level().isClientSide) return;
        if (lungeCooldown > 0) lungeCooldown--;
        if (slamCooldown > 0) slamCooldown--;
        if (vanishCooldown > 0) vanishCooldown--;
        if (howlCooldown > 0) howlCooldown--;
        switch (MutantContent.kind(getType()).id()) {
            case "snork" -> tickLunge();
            case "krovosos" -> tickVanish();
            case "pseudogigant" -> tickSlam();
            case "dog", "pseudodog" -> tickHowl();
            default -> { }
        }
    }
    /** Snork: a lunging leap that closes the last stretch onto its prey. */
    private void tickLunge() {
        LivingEntity target = getTarget();
        if (target == null || !onGround() || lungeCooldown > 0) return;
        double distance = distanceTo(target);
        if (distance < 3 || distance > 10 || Math.abs(target.getY() - getY()) > 4) return;
        Vec3 leap = target.position().subtract(position()).normalize().scale(0.9);
        setDeltaMovement(leap.x, 0.55, leap.z);
        hasImpulse = true;
        lungeCooldown = 80;
        level().broadcastEntityEvent(this, (byte) 4);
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
    private void tickSlam() {
        LivingEntity target = getTarget();
        if (target == null || slamCooldown > 0 || distanceTo(target) > 7) return;
        slamCooldown = 160;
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
        for (MutantEntity kin : level().getEntitiesOfClass(MutantEntity.class,
                getBoundingBox().inflate(48), kin -> kin != this && kin.isAlive()
                        && kin.getType() == getType() && kin.getTarget() == null)) {
            kin.setTarget(target);
        }
    }
    @Override public boolean doHurtTarget(Entity target) {
        level().broadcastEntityEvent(this, (byte) 4);
        playSound(MutantContent.sound(getType(), "attack"), 1, 1);
        if (isInvisible()) unVanish(100); // Striking ends the stalk.
        return super.doHurtTarget(target);
    }
    @Override public boolean hurt(net.minecraft.world.damagesource.DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && isInvisible()) unVanish(100); // Pain breaks the veil.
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
    @Override public void handleEntityEvent(byte event) {
        if (event == 4) attackAnimationTick = tickCount;
        else super.handleEntityEvent(event);
    }
    @Override protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(DATA_CORPSE, false);
    }
    /** True once {@code CorpseSpawnEvents} replaced this body with a ragdoll. */
    public boolean hasCorpse() { return entityData.get(DATA_CORPSE); }
    /** Marks the body as replaced; the renderer stops drawing the living model. */
    public void markCorpseSpawned() { entityData.set(DATA_CORPSE, true); }
    @Override public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }
}
