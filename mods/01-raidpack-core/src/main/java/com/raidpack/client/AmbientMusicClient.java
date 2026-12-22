package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.blowout.BlowoutPhase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Global Zone ambience in two layers: the browsed CC0 dark-ambient track pool
 * with long silences between tracks, plus a combat-tension bed that slides in
 * only while the surrounding Zone actually is dangerous. The tension meter
 * feeds on nearby TaCZ gunfire heard on the client and on the player taking
 * hits (pulses pushed from {@code CombatImpactClient}); it decays slowly, so
 * the bed fades out a couple of tens of seconds after the last sign of
 * danger. Both layers sit in the vanilla MUSIC channel, so the player controls
 * them with the standard "Music" slider.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class AmbientMusicClient {
    /** Fixed playback level; the MUSIC slider scales it further. */
    private static final float VOLUME = 0.55F;
    /** Shortest silence between tracks, milliseconds. */
    private static final long MIN_GAP_MS = 120_000L;
    /** Longest silence between tracks, milliseconds. */
    private static final long MAX_GAP_MS = 360_000L;
    /** Tension threshold above which the danger bed starts ramping. */
    private static final float TENSION_THRESHOLD = 0.35F;
    /** Per-tick decay of the tension meter (about half strength in 4.6 min). */
    private static final float TENSION_DECAY = 0.0025F;
    /** Maximum distance of a heard gunshot that still counts as local combat. */
    private static final double GUNSHOT_HEAR_RANGE_SQR = 32.0D * 32.0D;

    private static final RandomSource RANDOM = RandomSource.create();

    /** Milliseconds until the next audition; negative while a track plays. */
    private static long nextTrackMillis;
    private static SoundInstance currentInstance;
    private static int lastIndex = -1;
    private static float tension;
    private static Bed tensionBed;
    private static long lastDangerPulse;

    private AmbientMusicClient() {
    }

    /** Raises the meter (0..1); called from combat clients on real danger signs. */
    public static void pulseDanger(float amount) {
        tension = Mth.clamp(tension + amount, 0.0F, 1.0F);
    }

    /** Current combat-tension level (0..1) so subterranean layers can duck cleanly in gunfights. */
    public static float currentTension() {
        return tension;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.isPaused()) {
            return;
        }
        if (minecraft.player == null || minecraft.level == null
                || !minecraft.level.dimension().equals(Level.OVERWORLD)) {
            stop();
            return;
        }
        tension = Math.max(0.0F, tension - TENSION_DECAY);
        BlowoutClient.Snapshot blowout = BlowoutClient.snapshot();
        boolean blowoutAudible = blowout.active() || blowout.phase() == BlowoutPhase.PRESSURE;
        tickTensionBed(minecraft, blowoutAudible);
        if (blowoutAudible) {
            if (currentInstance != null) {
                minecraft.getSoundManager().stop(currentInstance);
                currentInstance = null;
            }
            // Give the aftermath rain a quiet breather before resuming background music.
            nextTrackMillis = System.currentTimeMillis() + 35_000L;
            return;
        }
        // Underground laboratories and bunkers own their own X-18 dark-ambient soundscape;
        // surface Zone music yields cleanly while down below.
        if (UndergroundAmbienceClient.isSuppressingSurfaceAmbience()) {
            if (currentInstance != null) {
                minecraft.getSoundManager().stop(currentInstance);
                currentInstance = null;
            }
            nextTrackMillis = Math.max(nextTrackMillis, System.currentTimeMillis() + 30_000L);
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
        // The tension bed represents the zone itself breathing: while it runs
        // the browsing layer stays quiet, so the two layers never fight.
        if (tension >= TENSION_THRESHOLD) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now >= nextTrackMillis) {
            playNextTrack(minecraft);
        }
    }

    private static void tickTensionBed(Minecraft minecraft, boolean blowoutAudible) {
        float target = !blowoutAudible && tension >= TENSION_THRESHOLD
                ? Mth.clamp(tension, 0.0F, 1.0F) * 0.60F
                : 0.0F;
        if (tensionBed == null && target > 0.0F) {
            tensionBed = new Bed(ExampleMod.ZONE_COMBAT_TENSION.get());
            minecraft.getSoundManager().play(tensionBed);
        }
        if (tensionBed != null) {
            tensionBed.target = target;
            if (target <= 0.0F && tensionBed.level() <= 0.012F) {
                minecraft.getSoundManager().stop(tensionBed);
                tensionBed = null;
            }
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
        tension = 0.0F;
        if (tensionBed != null) {
            minecraft.getSoundManager().stop(tensionBed);
            tensionBed = null;
        }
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
        // Local combat detection: TaCZ weapon audio heard close to the player
        // (own fire counts, but the meter treats it as tension and decays fast
        // when nothing answers back).
        String namespace = event.getSound().getLocation().getNamespace();
        if (namespace.equals("tacz") && !event.getSound().isRelative()) {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player != null && minecraft.level != null) {
                SoundInstance sound = event.getSound();
                long now = System.currentTimeMillis();
                if (now - lastDangerPulse > 350L) {
                    double dx = sound.getX() - minecraft.player.getX();
                    double dy = sound.getY() - minecraft.player.getY();
                    double dz = sound.getZ() - minecraft.player.getZ();
                    if (dx * dx + dy * dy + dz * dz <= GUNSHOT_HEAR_RANGE_SQR) {
                        lastDangerPulse = now;
                        pulseDanger(0.30F);
                    }
                }
            }
        }
        if (event.getSound().getSource() == SoundSource.MUSIC
                && !event.getSound().getLocation().getNamespace().equals(ExampleMod.MODID)) {
            event.setSound(null);
        }
    }

    private static final class Bed extends AbstractTickableSoundInstance {
        private float target;

        private Bed(SoundEvent sound) {
            super(sound, SoundSource.MUSIC, SoundInstance.createUnseededRandom());
            looping = true;
            delay = 0;
            relative = true;
            attenuation = SoundInstance.Attenuation.NONE;
            volume = 0.01F;
        }

        @Override
        public void tick() {
            volume = Mth.lerp(0.02F, volume, target);
        }

        /** Read-through of the protected mixin field for the fade-out check. */
        float level() {
            return volume;
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }
    }
}
