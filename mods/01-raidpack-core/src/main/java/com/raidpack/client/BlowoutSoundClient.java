package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.blowout.BlowoutAudioProfile;
import com.raidpack.blowout.BlowoutPhase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Multi-layered stereo blowout soundscape driven by server phase snapshots.
 * One mix per listener (also in multiplayer), with distinct outdoor and
 * sheltered acoustics and full cleanup on logout or dimension change.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class BlowoutSoundClient {
    private static final List<SoundInstance> ONE_SHOTS = new ArrayList<>();
    private static final LoopChannel WIND_CHANNEL = new LoopChannel(ExampleMod.BLOWOUT_WIND);
    private static final LoopChannel RUMBLE_CHANNEL = new LoopChannel(ExampleMod.BLOWOUT_RUMBLE);
    private static final LoopChannel SHELTER_CHANNEL = new LoopChannel(ExampleMod.BLOWOUT_SHELTER);
    private static final LoopChannel STORM_CHANNEL = new LoopChannel(ExampleMod.BLOWOUT_STORM);
    private static final LoopChannel PSY_CHANNEL = new LoopChannel(ExampleMod.BLOWOUT_PSY);

    private static ClientLevel currentLevel;
    private static BlowoutPhase phase = BlowoutPhase.IDLE;
    private static long gustClockTicks;
    private static int sirenDelay = -1;
    private static int nextBoom;
    private static int nextCrack;
    private static boolean nextStrikeWave;

    private BlowoutSoundClient() {
    }

    /** Audio follows the visible phases plus the legacy pressure precursor. */
    private static boolean audible(BlowoutClient.Snapshot state) {
        return state.active() || state.phase() == BlowoutPhase.PRESSURE;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused()) {
            return;
        }
        BlowoutClient.Snapshot state = BlowoutClient.snapshot();
        if (mc.level == null || mc.player == null || !mc.level.dimension().equals(Level.OVERWORLD)
                || !audible(state)) {
            reset();
            return;
        }
        if (currentLevel != mc.level) {
            reset();
            currentLevel = mc.level;
        }

        gustClockTicks++;
        boolean sheltered = state.sheltered();
        float progress = state.progress();
        float undergroundWeight = UndergroundAmbienceClient.currentWeight();
        SoundManager soundManager = mc.getSoundManager();
        ONE_SHOTS.removeIf(sound -> !soundManager.isActive(sound));

        if (phase != state.phase()) {
            onPhaseChanged(mc, phase, state, undergroundWeight);
            phase = state.phase();
        }

        float gust = BlowoutAudioProfile.gustModulation(gustClockTicks);
        BlowoutAudioProfile.Beds beds = phase == BlowoutPhase.FADING
                ? BlowoutAudioProfile.fadingBeds(progress, sheltered, gust)
                : BlowoutAudioProfile.activeBeds(phase, progress, sheltered, gust);
        beds = BlowoutAudioProfile.applyUnderground(beds, undergroundWeight);

        WIND_CHANNEL.update(soundManager, beds.wind());
        RUMBLE_CHANNEL.update(soundManager, beds.rumble());
        SHELTER_CHANNEL.update(soundManager, beds.shelter());
        STORM_CHANNEL.update(soundManager, beds.storm());
        PSY_CHANNEL.update(soundManager, beds.psy());

        tickPhaseEvents(mc, state, sheltered, progress, undergroundWeight);
    }

    private static void onPhaseChanged(
            Minecraft mc,
            BlowoutPhase previous,
            BlowoutClient.Snapshot state,
            float undergroundWeight
    ) {
        BlowoutPhase next = state.phase();
        boolean sheltered = state.sheltered();
        float progress = state.progress();

        // Let the last strike wave/roll finish naturally under the fading outro.
        if (previous != BlowoutPhase.STRIKE || next != BlowoutPhase.FADING) {
            stopOneShots(mc);
        }
        sirenDelay = -1;

        if (next == BlowoutPhase.WARNING) {
            if (progress < 0.15F) {
                play(mc, ExampleMod.BLOWOUT_BEGIN.get(),
                        BlowoutAudioProfile.beginVolume(sheltered) * BlowoutAudioProfile.deepBoomScale(undergroundWeight),
                        1.0F);
                BlowoutOverlay.impulse(sheltered ? 0.36F : 0.56F);
                BlowoutEffectsClient.onShockwave(0.42F, sheltered, false);
                sirenDelay = state.secondsLeft() <= 25 ? 16 : 42;
                nextBoom = BlowoutAudioProfile.initialWarningBoomTicks();
            } else {
                if (progress < 0.45F) {
                    sirenDelay = 12;
                }
                nextBoom = 50;
            }
            nextCrack = 35;
        } else if (next == BlowoutPhase.STRIKE) {
            nextStrikeWave = true;
            if (progress < 0.12F) {
                play(mc, ExampleMod.BLOWOUT_IMPACT.get(),
                        BlowoutAudioProfile.impactVolume(sheltered) * BlowoutAudioProfile.deepImpactScale(undergroundWeight),
                        1.0F);
                BlowoutOverlay.impulse(sheltered ? 0.72F : 1.0F);
                BlowoutEffectsClient.onShockwave(1.0F, sheltered, true);
                nextBoom = 115;
                nextCrack = 55;
            } else {
                nextBoom = 25;
                nextCrack = 40;
            }
        } else if (next == BlowoutPhase.FADING && progress < 0.25F) {
            play(mc, ExampleMod.BLOWOUT_OUTRO.get(),
                    BlowoutAudioProfile.outroVolume(sheltered) * BlowoutAudioProfile.deepBoomScale(undergroundWeight),
                    1.0F);
        }
    }

    private static void tickPhaseEvents(
            Minecraft mc,
            BlowoutClient.Snapshot state,
            boolean sheltered,
            float progress,
            float undergroundWeight
    ) {
        if (phase == BlowoutPhase.WARNING) {
            if (sirenDelay > 0 && --sirenDelay == 0) {
                play(mc, ExampleMod.BLOWOUT_SIREN.get(),
                        BlowoutAudioProfile.sirenVolume(sheltered) * BlowoutAudioProfile.sirenScale(undergroundWeight),
                        1.0F);
                sirenDelay = -1;
            }
            if (--nextBoom <= 0) {
                float pitch = 0.92F + mc.level.random.nextFloat() * 0.12F;
                play(mc, ExampleMod.BLOWOUT_DISTANT.get(),
                        BlowoutAudioProfile.distantVolume(progress, sheltered) * BlowoutAudioProfile.deepBoomScale(undergroundWeight),
                        pitch);
                BlowoutOverlay.impulse((0.28F + 0.34F * progress) * (sheltered ? 0.68F : 1.0F));
                if (progress >= 0.45F) {
                    BlowoutEffectsClient.onShockwave(0.35F + 0.45F * progress, sheltered, false);
                }
                nextBoom = BlowoutAudioProfile.nextWarningBoomTicks(progress, mc.level.random.nextFloat());
            }
            if (progress >= BlowoutAudioProfile.WARNING_CRACK_START && --nextCrack <= 0) {
                float vol = BlowoutAudioProfile.crackVolume(phase, progress, sheltered);
                if (vol > 0.01F) {
                    BlowoutOverlay.impulse(sheltered ? 0.20F : 0.34F);
                    BlowoutEffectsClient.onCrack(sheltered);
                }
                nextCrack = BlowoutAudioProfile.nextCrackTicks(phase, mc.level.random.nextFloat());
            }
        } else if (phase == BlowoutPhase.STRIKE) {
            if (--nextBoom <= 0) {
                SoundEvent sound = nextStrikeWave
                        ? ExampleMod.BLOWOUT_WAVE.get()
                        : ExampleMod.BLOWOUT_STRIKE.get();
                float vol = nextStrikeWave
                        ? BlowoutAudioProfile.waveVolume(sheltered) * BlowoutAudioProfile.surfaceWeatherScale(undergroundWeight)
                        : BlowoutAudioProfile.strikeVolume(sheltered) * BlowoutAudioProfile.deepImpactScale(undergroundWeight);
                float pitch = 0.93F + mc.level.random.nextFloat() * 0.12F;
                play(mc, sound, vol, pitch);
                BlowoutOverlay.impulse((nextStrikeWave ? 0.80F : 0.66F) * (sheltered ? 0.68F : 1.0F));
                // Wave is a roaring wind surge without a sharp thunderclap, so pair its bolt with a crack.
                BlowoutEffectsClient.onShockwave(nextStrikeWave ? 0.85F : 0.72F, sheltered, nextStrikeWave);
                nextStrikeWave = !nextStrikeWave;
                nextBoom = BlowoutAudioProfile.nextStrikeEventTicks(mc.level.random.nextFloat());
            }
            if (--nextCrack <= 0) {
                float vol = BlowoutAudioProfile.crackVolume(phase, progress, sheltered);
                if (vol > 0.01F) {
                    BlowoutOverlay.impulse(sheltered ? 0.26F : 0.42F);
                    BlowoutEffectsClient.onCrack(sheltered);
                }
                nextCrack = BlowoutAudioProfile.nextCrackTicks(phase, mc.level.random.nextFloat());
            }
        }
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    private static void reset() {
        Minecraft mc = Minecraft.getInstance();
        SoundManager manager = mc.getSoundManager();
        stopOneShots(mc);
        WIND_CHANNEL.stop(manager);
        RUMBLE_CHANNEL.stop(manager);
        SHELTER_CHANNEL.stop(manager);
        STORM_CHANNEL.stop(manager);
        PSY_CHANNEL.stop(manager);
        currentLevel = null;
        phase = BlowoutPhase.IDLE;
        gustClockTicks = 0L;
        sirenDelay = -1;
        nextBoom = 0;
        nextCrack = 0;
        nextStrikeWave = false;
    }

    private static void stopOneShots(Minecraft mc) {
        ONE_SHOTS.forEach(mc.getSoundManager()::stop);
        ONE_SHOTS.clear();
    }

    private static void play(Minecraft mc, SoundEvent sound, float volume, float pitch) {
        if (volume <= 0.005F) {
            return;
        }
        SoundInstance instance = new SimpleSoundInstance(sound.getLocation(), SoundSource.WEATHER,
                volume, pitch, SoundInstance.createUnseededRandom(), false, 0,
                SoundInstance.Attenuation.NONE, 0, 0, 0, true);
        ONE_SHOTS.add(instance);
        mc.getSoundManager().play(instance);
    }

    private static final class LoopChannel {
        private final Supplier<SoundEvent> eventSupplier;
        private Bed instance;
        private int startGrace;

        private LoopChannel(Supplier<SoundEvent> eventSupplier) {
            this.eventSupplier = eventSupplier;
        }

        private void update(SoundManager manager, float target) {
            if (instance != null && instance.finished) {
                instance = null;
            }
            if (instance != null && startGrace > 0) {
                startGrace--;
            }
            if (instance != null && startGrace == 0 && !manager.isActive(instance)) {
                instance = null;
            }
            if (target > 0.005F && instance == null) {
                instance = new Bed(eventSupplier.get(), target);
                manager.play(instance);
                startGrace = 20;
            }
            if (instance != null) {
                instance.target = target;
            }
        }

        private void stop(SoundManager manager) {
            if (instance != null) {
                manager.stop(instance);
                instance = null;
            }
            startGrace = 0;
        }
    }

    private static final class Bed extends AbstractTickableSoundInstance {
        private float target;
        private boolean finished;

        private Bed(SoundEvent sound, float initialTarget) {
            super(sound, SoundSource.WEATHER, SoundInstance.createUnseededRandom());
            looping = true;
            delay = 0;
            relative = true;
            attenuation = SoundInstance.Attenuation.NONE;
            volume = 0.01F;
            target = initialTarget;
        }

        @Override
        public void tick() {
            float rate = target > volume ? 0.055F : 0.075F;
            volume = Mth.lerp(rate, volume, target);
            if (target <= 0.001F && volume < 0.003F) {
                finished = true;
                stop();
            }
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }
    }
}
