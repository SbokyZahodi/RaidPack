package com.example.examplemod.anomalies;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.AnomalyTriggerPacket;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.region.ZoneRegion;
import com.example.examplemod.region.ZoneRegionStore;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Server-side anomaly simulation. Anomaly fields reuse Core regions with the
 * type {@code anomaly} (optionally {@code anomaly_<id>}); the manager scans
 * levels on a fixed interval, applies type-specific behaviour to entities
 * inside the field and broadcasts hit effects with sounds to nearby players.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class AnomalyManager {
    /** Behaviour scan interval in ticks; motion effects are scaled to it. */
    private static final int SCAN_INTERVAL = 4;
    private static final int TRIGGER_COOLDOWN_TICKS = 40;
    private static final double TRIGGER_BROADCAST_RANGE_SQR = 64.0D * 64.0D;

    private static final Map<String, Long> TRIGGER_COOLDOWNS = new HashMap<>();
    private static long tickCounter;

    private AnomalyManager() {
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.side != LogicalSide.SERVER) {
            return;
        }
        tickCounter++;
        if (tickCounter % SCAN_INTERVAL != 0 || !(event.level instanceof ServerLevel level)) {
            return;
        }
        scanLevel(level);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        TRIGGER_COOLDOWNS.clear();
    }

    private static void scanLevel(ServerLevel level) {
        String dimensionId = level.dimension().location().toString();
        for (ZoneRegion region : ZoneRegionStore.get(level).all()) {
            AnomalyType type = AnomalyType.resolve(region.type(), region.id());
            if (type == null || !region.dimensionId().equals(dimensionId)) {
                continue;
            }
            AnomalyInstance instance = new AnomalyInstance(region, type);
            playAmbientSound(level, instance);
            List<LivingEntity> entities = level.getEntitiesOfClass(
                    LivingEntity.class, instance.bounds().inflate(0.5D),
                    entity -> entity.isAlive() && !entity.isSpectator());
            for (LivingEntity entity : entities) {
                if (region.contains(dimensionId, entity.blockPosition())) {
                    applyBehaviour(level, instance, entity);
                }
            }
        }
        if (tickCounter % 600L == 0) {
            expireCooldowns();
        }
    }

    private static void applyBehaviour(ServerLevel level, AnomalyInstance instance, LivingEntity entity) {
        String key = instance.region().id() + ":" + entity.getUUID();
        AnomalyType type = instance.type();
        switch (type) {
            case ELECTRA -> {
                if (triggerReady(key, TRIGGER_COOLDOWN_TICKS)) {
                    damage(level, entity, type.damage());
                    broadcastTrigger(level, instance, entity.position());
                }
            }
            case KISSEL -> {
                entity.addEffect(new MobEffectInstance(
                        MobEffects.MOVEMENT_SLOWDOWN, 80, 2, true, false));
                if (triggerReady(key, TRIGGER_COOLDOWN_TICKS)) {
                    damage(level, entity, type.damage());
                    broadcastTrigger(level, instance, entity.position());
                }
            }
            case CAROUSEL -> {
                Vec3 toCenter = instance.center().subtract(entity.position());
                Vec3 horizontal = new Vec3(toCenter.z, 0.0D, -toCenter.x);
                if (horizontal.lengthSqr() > 0.001D) {
                    applyMotion(entity, horizontal.normalize().scale(0.35D)
                            .add(0.0D, 0.12D, 0.0D));
                }
                if (triggerReady(key, 60)) {
                    damage(level, entity, type.damage());
                    broadcastTrigger(level, instance, entity.position());
                }
            }
            case TRAMPOLINE -> {
                if (entity.onGround() && triggerReady(key, TRIGGER_COOLDOWN_TICKS)) {
                    entity.fallDistance = 0.0F;
                    applyMotion(entity, new Vec3(0.0D, 1.2D, 0.0D));
                    damage(level, entity, type.damage());
                    broadcastTrigger(level, instance, entity.position());
                }
            }
            case STEAM -> {
                if (triggerReady(key, TRIGGER_COOLDOWN_TICKS)) {
                    damage(level, entity, type.damage());
                    broadcastTrigger(level, instance, entity.position());
                }
            }
            case FUNNEL -> {
                Vec3 pull = instance.center().subtract(entity.position());
                Vec3 horizontalPull = new Vec3(pull.x, 0.0D, pull.z);
                if (horizontalPull.lengthSqr() > 0.25D) {
                    applyMotion(entity, horizontalPull.normalize().scale(0.12D));
                } else if (triggerReady(key, 60)) {
                    applyMotion(entity, new Vec3(0.0D, 0.9D, 0.0D));
                    damage(level, entity, type.damage());
                    broadcastTrigger(level, instance, entity.position());
                }
            }
            case LIGHTER -> {
                entity.setSecondsOnFire(3);
                if (triggerReady(key, TRIGGER_COOLDOWN_TICKS)) {
                    damage(level, entity, type.damage());
                    broadcastTrigger(level, instance, entity.position());
                }
            }
            case BLACKHOLE -> {
                if (triggerReady(key, 100)) {
                    teleportInsideField(level, instance, entity);
                    damage(level, entity, type.damage());
                    broadcastTrigger(level, instance, entity.position());
                }
            }
        }
    }

    private static void teleportInsideField(ServerLevel level, AnomalyInstance instance, LivingEntity entity) {
        ZoneRegion region = instance.region();
        int x = region.min().getX() + level.random.nextInt(Math.max(1, region.sizeX()));
        int z = region.min().getZ() + level.random.nextInt(Math.max(1, region.sizeZ()));
        int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        int y = Math.max(region.min().getY(), Math.min(surfaceY, region.max().getY()));
        entity.teleportTo(x + 0.5D, y, z + 0.5D);
        entity.fallDistance = 0.0F;
    }

    private static void applyMotion(LivingEntity entity, Vec3 motion) {
        Vec3 current = entity.getDeltaMovement();
        entity.setDeltaMovement(current.add(motion));
        entity.hasImpulse = true;
        if (entity instanceof ServerPlayer player) {
            player.connection.send(new ClientboundSetEntityMotionPacket(player));
        }
    }

    private static void damage(ServerLevel level, LivingEntity entity, float amount) {
        entity.hurt(level.damageSources().magic(), amount);
    }

    private static boolean triggerReady(String key, int cooldownTicks) {
        long now = tickCounter;
        Long last = TRIGGER_COOLDOWNS.get(key);
        if (last != null && now - last < cooldownTicks) {
            return false;
        }
        TRIGGER_COOLDOWNS.put(key, now);
        return true;
    }

    private static void expireCooldowns() {
        Iterator<Map.Entry<String, Long>> entries = TRIGGER_COOLDOWNS.entrySet().iterator();
        while (entries.hasNext()) {
            if (tickCounter - entries.next().getValue() > 1200L) {
                entries.remove();
            }
        }
    }

    private static void playAmbientSound(ServerLevel level, AnomalyInstance instance) {
        long phase = Math.abs(instance.region().id().hashCode());
        if ((level.getGameTime() + phase) % instance.type().ambientIntervalTicks() != 0) {
            return;
        }
        SoundEvent sound = sound(instance.type().ambientSoundId());
        if (sound == null) {
            return;
        }
        Vec3 center = instance.center();
        // Volumes above one stretch the default 16-block audible radius.
        float volume = Math.max(0.9F, Math.min(instance.horizontalSize() / 16.0F, 4.0F));
        float pitch = 0.9F + level.random.nextFloat() * 0.2F;
        level.playSound(null, center.x, center.y, center.z,
                sound, SoundSource.AMBIENT, volume, pitch);
    }

    private static void broadcastTrigger(ServerLevel level, AnomalyInstance instance, Vec3 position) {
        SoundEvent hitSound = sound(instance.type().hitSoundId());
        Vec3 center = instance.center();
        for (Player player : level.players()) {
            double distanceSqr = player.distanceToSqr(center.x, center.y, center.z);
            if (distanceSqr > TRIGGER_BROADCAST_RANGE_SQR) {
                continue;
            }
            ModNetworking.sendToPlayer((ServerPlayer) player,
                    new AnomalyTriggerPacket(instance.type().id(), position.x, position.y, position.z));
        }
        if (hitSound != null) {
            level.playSound(null, position.x, position.y, position.z,
                    hitSound, SoundSource.AMBIENT, 1.2F, 1.0F);
        }
        spawnFieldParticles(level, instance, position);
    }

    private static void spawnFieldParticles(ServerLevel level, AnomalyInstance instance, Vec3 position) {
        switch (instance.type()) {
            case ELECTRA -> level.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                    position.x, position.y + 0.5D, position.z, 40, 1.2D, 0.8D, 1.2D, 0.2D);
            case KISSEL -> level.sendParticles(ParticleTypes.FALLING_HONEY,
                    position.x, position.y + 0.4D, position.z, 25, 1.0D, 0.6D, 1.0D, 0.05D);
            case CAROUSEL -> level.sendParticles(ParticleTypes.SWEEP_ATTACK,
                    position.x, position.y + 0.5D, position.z, 3, 0.8D, 0.4D, 0.8D, 0.0D);
            case TRAMPOLINE -> level.sendParticles(ParticleTypes.CLOUD,
                    position.x, position.y + 0.3D, position.z, 20, 1.0D, 0.3D, 1.0D, 0.05D);
            case STEAM -> level.sendParticles(ParticleTypes.CLOUD,
                    position.x, position.y + 0.5D, position.z, 30, 1.0D, 1.0D, 1.0D, 0.04D);
            case FUNNEL -> level.sendParticles(ParticleTypes.REVERSE_PORTAL,
                    position.x, position.y + 0.5D, position.z, 30, 0.8D, 0.8D, 0.8D, 0.1D);
            case LIGHTER -> level.sendParticles(ParticleTypes.FLAME,
                    position.x, position.y + 0.4D, position.z, 25, 1.0D, 0.6D, 1.0D, 0.01D);
            case BLACKHOLE -> level.sendParticles(ParticleTypes.PORTAL,
                    position.x, position.y + 0.5D, position.z, 40, 1.0D, 1.0D, 1.0D, 0.3D);
        }
    }

    private static SoundEvent sound(String name) {
        return AnomalySounds.get(name);
    }
}
