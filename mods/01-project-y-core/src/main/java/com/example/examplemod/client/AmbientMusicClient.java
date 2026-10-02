package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Global Zone ambience: browses the CC0 dark-ambient track pool and plays one
 * track at a time with long silences between, in the spirit of the Stalker
 * soundtrack. Everything goes into the vanilla MUSIC channel, so the player
 * can control the layer with the standard "Music" volume slider.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class AmbientMusicClient {
    /** Fixed playback level; the MUSIC slider scales it further. */
    private static final float VOLUME = 0.55F;
    /** Shortest silence between tracks, milliseconds. */
    private static final long MIN_GAP_MS = 120_000L;
    /** Longest silence between tracks, milliseconds. */
    private static final long MAX_GAP_MS = 360_000L;

    private static final RandomSource RANDOM = RandomSource.create();

    /** Milliseconds until the next audition; negative while a track plays. */
    private static long nextTrackMillis;
    private static SoundInstance currentInstance;
    private static int lastIndex = -1;

    private AmbientMusicClient() {
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            stop();
            return;
        }
        if (currentInstance != null) {
            if (minecraft.getSoundManager().isActive(currentInstance)) {
                // Our track is still going — wait for it to finish.
                return;
            }
            currentInstance = null;
            nextTrackMillis = System.currentTimeMillis() + nextGap();
            return;
        }
        long now = System.currentTimeMillis();
        if (now >= nextTrackMillis) {
            playNextTrack(minecraft);
        }
    }

    private static void stop() {
        Minecraft minecraft = Minecraft.getInstance();
        if (currentInstance != null && minecraft.player != null) {
            minecraft.getSoundManager().stop(currentInstance);
        }
        currentInstance = null;
        nextTrackMillis = 0L;
        lastIndex = -1;
    }

    private static void playNextTrack(Minecraft minecraft) {
        nextTrackMillis = -1L;

        // No immediate repeats — the pool is small, so consecutive duplicates
        // would be noticeable.
        int tracks = ExampleMod.AMBIENT_MUSIC.size();
        int index;
        do {
            index = RANDOM.nextInt(tracks);
        } while (index == lastIndex && tracks > 1);
        lastIndex = index;
        SoundInstance instance = new SimpleSoundInstance(
                ExampleMod.AMBIENT_MUSIC.get(index).get().getLocation(),
                SoundSource.MUSIC,
                VOLUME,
                1.0F,
                RANDOM,
                false,
                0,
                SoundInstance.Attenuation.NONE,
                0.0D,
                0.0D,
                0.0D,
                true);
        currentInstance = instance;
        minecraft.getSoundManager().play(instance);
    }

    private static long nextGap() {
        return MIN_GAP_MS + (long) (RANDOM.nextFloat() * (MAX_GAP_MS - MIN_GAP_MS));
    }

    @SubscribeEvent
    public static void onPlaySound(PlaySoundEvent event) {
        if (event.getSound() == null) {
            return;
        }
        if (event.getSound().getSource() == SoundSource.MUSIC
                && !event.getSound().getLocation().getNamespace().equals(ExampleMod.MODID)) {
            event.setSound(null);
        }
    }
}
