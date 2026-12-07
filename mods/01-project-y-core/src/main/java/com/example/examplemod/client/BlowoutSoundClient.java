package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.blowout.BlowoutPhase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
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

/** Phase audio follows server snapshots; one mix per listener, also in multiplayer. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class BlowoutSoundClient {
    private static final List<SoundInstance> ONE_SHOTS = new ArrayList<>();
    private static ClientLevel currentLevel;
    private static BlowoutPhase phase = BlowoutPhase.IDLE;
    private static Bed wind;
    private static Bed pressure;
    private static Bed storm;
    private static int nextBoom;
    private static boolean nextStrikeWave;

    private BlowoutSoundClient() { }

    /** Audio follows the visible phases plus the subliminal pressure precursor. */
    private static boolean audible(BlowoutClient.Snapshot state) {
        return state.active() || state.phase() == BlowoutPhase.PRESSURE;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused()) return;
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
        float shelter = state.sheltered() ? 0.50F : 1.0F;
        float strikeShelter = state.sheltered() ? 0.62F : 1.0F;
        ONE_SHOTS.removeIf(sound -> !mc.getSoundManager().isActive(sound));
        if (phase != state.phase()) {
            // Let the last wave finish naturally under the release/outro.
            if (phase != BlowoutPhase.STRIKE || state.phase() != BlowoutPhase.FADING) stopOneShots(mc);
            phase = state.phase();
            if (storm != null && phase != BlowoutPhase.STRIKE && phase != BlowoutPhase.FADING) {
                mc.getSoundManager().stop(storm);
                storm = null;
            }
            if (phase == BlowoutPhase.FADING) {
                if (wind != null) wind.beginRelease(shelter);
                if (pressure != null) pressure.beginRelease(strikeShelter);
                if (storm != null) storm.beginRelease(strikeShelter);
            }
            if (phase == BlowoutPhase.PRESSURE) {
                if (state.progress() < 0.35F) play(mc, ExampleMod.BLOWOUT_PSY.get(), 0.26F, 0.94F);
            } else if (phase == BlowoutPhase.WARNING) {
                if (state.progress() < 0.10F) {
                    play(mc, ExampleMod.BLOWOUT_BEGIN.get(), shelter * 0.64F, 1.0F);
                    BlowoutOverlay.impulse(state.sheltered() ? 0.18F : 0.38F);
                }
                nextBoom = 160;
            } else if (phase == BlowoutPhase.STRIKE) {
                nextStrikeWave = true;
                if (state.progress() < 0.10F) {
                    play(mc, ExampleMod.BLOWOUT_IMPACT.get(), strikeShelter * 0.68F, 1.0F);
                    BlowoutOverlay.impulse(state.sheltered() ? 0.40F : 1.0F);
                    nextBoom = 145;
                } else {
                    nextBoom = 30;
                }
            } else if (phase == BlowoutPhase.FADING && state.progress() < 0.20F) {
                play(mc, ExampleMod.BLOWOUT_SIREN.get(), strikeShelter * 0.50F, 1.0F);
                play(mc, ExampleMod.BLOWOUT_OUTRO.get(), strikeShelter * 0.50F, 1.0F);
            }
        }
        if (wind == null && (phase == BlowoutPhase.WARNING || phase == BlowoutPhase.STRIKE)) {
            wind = new Bed(ExampleMod.BLOWOUT_WIND.get());
            mc.getSoundManager().play(wind);
        }
        if (pressure == null && phase != BlowoutPhase.FADING && phase != BlowoutPhase.IDLE) {
            pressure = new Bed(ExampleMod.BLOWOUT_RUMBLE.get());
            mc.getSoundManager().play(pressure);
        }
        if (storm == null && phase == BlowoutPhase.STRIKE) {
            storm = new Bed(ExampleMod.BLOWOUT_STORM.get());
            mc.getSoundManager().play(storm);
        }
        float progress = state.progress();
        float release = (1.0F - progress) * (1.0F - progress);
        if (wind != null) wind.target = phase == BlowoutPhase.FADING
                ? shelter * release * wind.releaseLevel
                : shelter * (phase == BlowoutPhase.STRIKE ? 0.14F : 0.20F + 0.35F * progress);
        if (pressure != null) {
            pressure.target = switch (phase) {
                case PRESSURE -> shelter * (0.05F + 0.10F * progress);
                case WARNING -> shelter * (0.18F + 0.26F * progress);
                case STRIKE -> strikeShelter * 0.10F;
                case FADING -> strikeShelter * release * pressure.releaseLevel;
                default -> 0.0F;
            };
        }
        if (storm != null) storm.target = phase == BlowoutPhase.FADING
                ? strikeShelter * release * storm.releaseLevel
                : strikeShelter * 0.66F;
        if (phase == BlowoutPhase.WARNING && --nextBoom <= 0) {
            play(mc, ExampleMod.BLOWOUT_DISTANT.get(), shelter * (0.42F + 0.30F * progress),
                    0.92F + mc.level.random.nextFloat() * 0.10F);
            BlowoutOverlay.impulse((0.20F + 0.24F * progress) * shelter);
            nextBoom = 260 - Math.round(110 * progress) + mc.level.random.nextInt(61);
        }
        if (phase == BlowoutPhase.STRIKE && --nextBoom <= 0) {
            SoundEvent sound = nextStrikeWave ? ExampleMod.BLOWOUT_WAVE.get() : ExampleMod.BLOWOUT_STRIKE.get();
            play(mc, sound, strikeShelter * (nextStrikeWave ? 0.55F : 0.49F),
                    0.94F + mc.level.random.nextFloat() * 0.10F);
            BlowoutOverlay.impulse((nextStrikeWave ? 0.57F : 0.42F) * strikeShelter);
            nextStrikeWave = !nextStrikeWave;
            nextBoom = 100 + mc.level.random.nextInt(41);
        }
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    private static void reset() {
        Minecraft mc = Minecraft.getInstance();
        stopOneShots(mc);
        if (wind != null) mc.getSoundManager().stop(wind);
        if (pressure != null) mc.getSoundManager().stop(pressure);
        if (storm != null) mc.getSoundManager().stop(storm);
        wind = pressure = storm = null;
        currentLevel = null;
        phase = BlowoutPhase.IDLE;
    }

    private static void stopOneShots(Minecraft mc) {
        ONE_SHOTS.forEach(mc.getSoundManager()::stop);
        ONE_SHOTS.clear();
    }

    private static void play(Minecraft mc, SoundEvent sound, float volume, float pitch) {
        SoundInstance instance = new SimpleSoundInstance(sound.getLocation(), SoundSource.WEATHER,
                volume, pitch, SoundInstance.createUnseededRandom(), false, 0,
                SoundInstance.Attenuation.NONE, 0, 0, 0, true);
        ONE_SHOTS.add(instance);
        mc.getSoundManager().play(instance);
    }

    private static final class Bed extends AbstractTickableSoundInstance {
        private float target;
        private float releaseLevel;

        private void beginRelease(float shelter) {
            // Capture the actual audible level, then keep shelter changes responsive.
            releaseLevel = volume / shelter;
        }

        private Bed(SoundEvent sound) {
            super(sound, SoundSource.WEATHER, SoundInstance.createUnseededRandom());
            looping = true;
            delay = 0;
            relative = true;
            attenuation = SoundInstance.Attenuation.NONE;
            volume = 0.01F;
        }

        @Override
        public void tick() {
            volume = Mth.lerp(0.05F, volume, target);
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }
    }
}
