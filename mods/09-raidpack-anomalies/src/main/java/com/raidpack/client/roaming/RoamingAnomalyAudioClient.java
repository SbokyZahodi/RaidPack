package com.raidpack.client.roaming;

import com.raidpack.ExampleMod;
import com.raidpack.anomalies.AnomalySounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;

/**
 * Source-attached moving 3D positional audio loops for roaming predator anomalies.
 * Tracks each anomaly's live position, phase, and intensity every client tick so
 * players hear approaching predators move through space with smooth Doppler-like
 * pitch and volume shifts.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class RoamingAnomalyAudioClient {
    private static final double AUDIBLE_RANGE_SQR = 46.0D * 46.0D;

    private record LoopKey(int anomalyId, boolean secondary) {
    }

    private static final Map<LoopKey, MovingAnomalySound> LOOPS = new HashMap<>();
    private static ClientLevel currentWorld;

    private RoamingAnomalyAudioClient() {
    }

    private static void syncWorld(Minecraft mc) {
        if (mc.level == currentWorld) {
            return;
        }
        stopAll(mc);
        currentWorld = mc.level;
    }

    private static void stopAll(Minecraft mc) {
        for (MovingAnomalySound loop : LOOPS.values()) {
            mc.getSoundManager().stop(loop);
        }
        LOOPS.clear();
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        stopAll(Minecraft.getInstance());
        currentWorld = null;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        syncWorld(mc);
        if (currentWorld == null || mc.player == null || mc.isPaused()) {
            return;
        }

        long now = currentWorld.getGameTime();
        LOOPS.entrySet().removeIf(entry -> {
            MovingAnomalySound loop = entry.getValue();
            if (loop.done || (now - loop.createdTick > 20L && !mc.getSoundManager().isActive(loop))) {
                mc.getSoundManager().stop(loop);
                return true;
            }
            return false;
        });

        Vec3 playerPos = mc.player.position();
        for (RoamingAnomalyClientStore.ClientRoamingState state : RoamingAnomalyClientStore.states()) {
            Vec3 pos = state.lerpPos(1.0F);
            if (pos.distanceToSqr(playerPos) > AUDIBLE_RANGE_SQR) {
                continue;
            }
            RoamingVisualRenderer visual = RoamingAnomalyRenderer.visualFor(state.type());
            if (visual == null) {
                continue;
            }

            String primaryId = state.type().primaryLoopSoundId();
            if (primaryId != null && visual.primaryLoopVolume(state) > 0.02F) {
                ensureLoop(mc, state.id(), false, primaryId);
            }
            String secondaryId = state.type().secondaryLoopSoundId();
            if (secondaryId != null && visual.secondaryLoopVolume(state) > 0.02F) {
                ensureLoop(mc, state.id(), true, secondaryId);
            }
        }
    }

    private static void ensureLoop(Minecraft mc, int anomalyId, boolean secondary, String soundId) {
        LoopKey key = new LoopKey(anomalyId, secondary);
        if (LOOPS.containsKey(key)) {
            return;
        }
        SoundEvent sound = AnomalySounds.get(soundId);
        if (sound == null) {
            return;
        }
        MovingAnomalySound instance = new MovingAnomalySound(sound, currentWorld, anomalyId, secondary);
        LOOPS.put(key, instance);
        mc.getSoundManager().play(instance);
    }

    private static final class MovingAnomalySound extends AbstractTickableSoundInstance {
        private final ClientLevel level;
        private final int anomalyId;
        private final boolean secondary;
        private final long createdTick;
        private boolean done;

        MovingAnomalySound(SoundEvent sound, ClientLevel level, int anomalyId, boolean secondary) {
            super(sound, SoundSource.AMBIENT, SoundInstance.createUnseededRandom());
            this.level = level;
            this.anomalyId = anomalyId;
            this.secondary = secondary;
            this.createdTick = level.getGameTime();
            this.looping = true;
            this.delay = 0;
            this.relative = false;
            this.attenuation = Attenuation.LINEAR;
            this.volume = 0.001F;
            this.pitch = 1.0F;
            updatePosition();
        }

        private void updatePosition() {
            RoamingAnomalyClientStore.ClientRoamingState state = RoamingAnomalyClientStore.get(anomalyId);
            if (state != null) {
                Vec3 pos = state.lerpPos(1.0F);
                this.x = pos.x;
                this.y = pos.y + 0.6D;
                this.z = pos.z;
            }
        }

        @Override
        public void tick() {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != level || mc.player == null) {
                done = true;
                stop();
                return;
            }
            if (mc.isPaused()) {
                return;
            }
            RoamingAnomalyClientStore.ClientRoamingState state = RoamingAnomalyClientStore.get(anomalyId);
            if (state == null) {
                fadeOutAndStop();
                return;
            }
            Vec3 pos = state.lerpPos(1.0F);
            this.x = pos.x;
            this.y = pos.y + 0.6D;
            this.z = pos.z;

            if (pos.distanceToSqr(mc.player.position()) > (AUDIBLE_RANGE_SQR * 1.25D)) {
                fadeOutAndStop();
                return;
            }

            RoamingVisualRenderer visual = RoamingAnomalyRenderer.visualFor(state.type());
            if (visual == null) {
                fadeOutAndStop();
                return;
            }

            float targetVol = secondary ? visual.secondaryLoopVolume(state) : visual.primaryLoopVolume(state);
            float targetPitch = secondary ? visual.secondaryLoopPitch(state) : visual.primaryLoopPitch(state);
            targetVol = Mth.clamp(targetVol, 0.0F, 1.5F);
            targetPitch = Mth.clamp(targetPitch, 0.52F, 1.95F);

            this.volume += (targetVol - this.volume) * 0.18F;
            this.pitch += (targetPitch - this.pitch) * 0.16F;

            if (targetVol <= 0.01F && this.volume < 0.004F && level.getGameTime() - createdTick > 10L) {
                done = true;
                stop();
            }
        }

        private void fadeOutAndStop() {
            this.volume *= 0.72F;
            if (this.volume < 0.004F) {
                done = true;
                stop();
            }
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }
    }
}
