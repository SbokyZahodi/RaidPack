package com.raidpack.hideout.client;

import com.raidpack.ExampleMod;
import com.raidpack.hideout.HideoutRadioPacket;
import com.raidpack.hideout.RadioSchedule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.BufferUtils;

import javax.sound.sampled.AudioFormat;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;

/**
 * Autonomous client-side receiver for the shelter radio.
 *
 * <p>Evaluates {@link RadioSchedule} locally against the synchronized Overworld
 * clock and manages 3D streaming audio purely by proximity and dimension.
 * Registering a raid never cuts the audio while the player is still inside the
 * shelter; the stream only fades out once the player actually leaves hearing
 * range (or teleports away), and seamlessly rejoins wherever the broadcast
 * clock stands whenever the player returns.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class HideoutRadioClient {
    /** Receiver music level (attenuation_distance = 32 in sounds.json). */
    private static final float MUSIC_VOLUME = 0.35F;
    /** Soft radio air/static bed during the short interlude between tracks. */
    private static final float INTERLUDE_VOLUME = 0.12F;
    /** Mechanical switch + short tuning burst on manual skip or power on. */
    private static final float TUNE_VOLUME = 0.28F;
    /** Mechanical switch click on power off. */
    private static final float POWER_OFF_VOLUME = 0.32F;

    /**
     * Hysteresis around the 32-block attenuation radius: start buffering early
     * at 42 blocks so background OGG seeking finishes before the sound becomes
     * audible, and release the streaming channel once past 54 blocks.
     */
    private static final double START_RANGE_SQR = 42.0D * 42.0D;
    private static final double STOP_RANGE_SQR = 54.0D * 54.0D;
    /** Don't open and seek a long OGG file if less than 1.5 s remain in the track. */
    private static final long MIN_JOIN_REMAINING_TICKS = 30L;
    /** Allow small client/audio drift without stuttering; resync only on large jumps. */
    private static final long RESYNC_DRIFT_TICKS = 140L;

    private static boolean synced;
    private static boolean owned;
    private static boolean playing;
    private static int radioLevel = 1;
    private static int unlockedMask = RadioSchedule.DEFAULT_UNLOCKED_MASK;
    private static long seed;
    private static long clockOffset;
    private static BlockPos receiverPos = BlockPos.ZERO;
    private static long syncedServerTime;
    private static long ticksSinceSync;

    private static boolean inAudibleZone;
    private static RadioTrackSound activeTrack;
    private static long activeTrackSlotId = Long.MIN_VALUE;
    private static int activeTrackIndex = -1;
    private static long activeTrackStartBroadcastTick = Long.MIN_VALUE;
    private static int activeTrackTicksAlive;

    private static RadioInterludeSound activeInterlude;
    private static long activeInterludeSlotId = Long.MIN_VALUE;

    private HideoutRadioClient() { }

    public static void accept(HideoutRadioPacket packet) {
        synced = true;
        owned = packet.owned();
        playing = packet.playing();
        radioLevel = Math.max(1, packet.radioLevel());
        unlockedMask = RadioSchedule.sanitizeMask(packet.unlockedMask());
        seed = packet.seed();
        clockOffset = packet.clockOffset();
        receiverPos = packet.receiverPos();
        syncedServerTime = packet.serverOverworldTime();
        ticksSinceSync = 0L;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;

        switch (packet.action()) {
            case HideoutRadioPacket.ACTION_POWER_OFF -> {
                if (isNearReceiver(mc, stopRangeSqr())) {
                    playControlSound(mc, ExampleMod.RADIO_POWER_OFF.get(), POWER_OFF_VOLUME);
                }
                fadeOutAll(3);
                inAudibleZone = false;
            }
            case HideoutRadioPacket.ACTION_POWER_ON -> {
                if (isNearReceiver(mc, stopRangeSqr())) {
                    playControlSound(mc, ExampleMod.RADIO_TUNE.get(), TUNE_VOLUME);
                }
                fadeOutAll(3);
                if (owned && playing && isNearReceiver(mc, startRangeSqr())) {
                    inAudibleZone = true;
                    updatePlayback(mc, true);
                }
            }
            case HideoutRadioPacket.ACTION_SKIP -> {
                if (isNearReceiver(mc, stopRangeSqr())) {
                    playControlSound(mc, ExampleMod.RADIO_TUNE.get(), TUNE_VOLUME);
                }
                fadeOutAll(4);
                if (owned && playing && isNearReceiver(mc, startRangeSqr())) {
                    inAudibleZone = true;
                    updatePlayback(mc, true);
                }
            }
            default -> {
                // Routine sync: let client tick keep playing seamlessly without cutting audio.
            }
        }
    }

    private static float musicVolume() {
        return radioLevel >= 3 ? 0.50F : MUSIC_VOLUME;
    }

    private static double startRangeSqr() {
        return radioLevel >= 3 ? 58.0D * 58.0D : START_RANGE_SQR;
    }

    private static double stopRangeSqr() {
        return radioLevel >= 3 ? 72.0D * 72.0D : STOP_RANGE_SQR;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused()) return;
        if (!synced || mc.player == null || mc.level == null) return;

        ticksSinceSync++;

        if (!owned || !playing || !mc.level.dimension().equals(Level.OVERWORLD)) {
            if (inAudibleZone || activeTrack != null || activeInterlude != null) {
                fadeOutAll(4);
                inAudibleZone = false;
            }
            return;
        }

        double distSqr = distanceToReceiverSqr(mc);
        if (!inAudibleZone) {
            if (distSqr <= startRangeSqr()) {
                inAudibleZone = true;
            } else {
                return;
            }
        } else if (distSqr > stopRangeSqr()) {
            fadeOutAll(4);
            inAudibleZone = false;
            return;
        }

        updatePlayback(mc, false);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    @SubscribeEvent
    public static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        reset();
    }

    public static void reset() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getSoundManager() != null) {
            if (activeTrack != null) {
                activeTrack.stopNow();
                mc.getSoundManager().stop(activeTrack);
            }
            if (activeInterlude != null) {
                activeInterlude.stopNow();
                mc.getSoundManager().stop(activeInterlude);
            }
        }
        synced = false;
        owned = false;
        playing = false;
        radioLevel = 1;
        unlockedMask = RadioSchedule.DEFAULT_UNLOCKED_MASK;
        seed = 0L;
        clockOffset = 0L;
        receiverPos = BlockPos.ZERO;
        syncedServerTime = 0L;
        ticksSinceSync = 0L;
        inAudibleZone = false;
        clearActiveTrack();
        clearActiveInterlude();
    }

    private static void updatePlayback(Minecraft mc, boolean immediateAction) {
        long now = currentOverworldTime(mc);
        long broadcastTick = Math.max(0L, now + clockOffset);
        RadioSchedule.BroadcastSample sample = RadioSchedule.sample(seed, broadcastTick, unlockedMask);

        if (sample.phase() == RadioSchedule.Phase.TRACK) {
            if (activeInterlude != null) {
                activeInterlude.fadeOut(6);
                clearActiveInterlude();
            }

            if (activeTrack != null) {
                activeTrackTicksAlive++;
                boolean stillPlaying = !activeTrack.isStopped() && mc.getSoundManager().isActive(activeTrack);
                boolean sameSlot = activeTrackSlotId == sample.slotId() && activeTrackIndex == sample.track();

                if (sameSlot) {
                    if (stillPlaying) {
                        // Check only for large clock jumps; ignore normal minor audio/tick drift.
                        long expectedBroadcastTick = activeTrackStartBroadcastTick + activeTrackTicksAlive;
                        if (Math.abs(expectedBroadcastTick - broadcastTick) <= RESYNC_DRIFT_TICKS) {
                            return;
                        }
                        // Large desync: re-lock cleanly onto the broadcast clock.
                        activeTrack.fadeOut(5);
                        clearActiveTrack();
                    } else {
                        clearActiveTrack();
                        // If the file finished naturally close to the end of its slot, wait for interlude.
                        long remainingInTrack = sample.phaseDurationTicks() - sample.phaseOffsetTicks();
                        if (remainingInTrack < 100L) {
                            return;
                        }
                    }
                } else {
                    activeTrack.fadeOut(6);
                    clearActiveTrack();
                }
            }

            long remainingInTrack = sample.phaseDurationTicks() - sample.phaseOffsetTicks();
            if (immediateAction || remainingInTrack >= MIN_JOIN_REMAINING_TICKS) {
                startTrack(mc, sample, broadcastTick, immediateAction ? 5 : 10);
            }
            return;
        }

        // Phase.INTERLUDE: let a naturally finishing track play its final tail,
        // then breathe soft radio air until the next track begins.
        if (activeTrack != null) {
            activeTrackTicksAlive++;
            boolean stillPlaying = !activeTrack.isStopped() && mc.getSoundManager().isActive(activeTrack);
            boolean previousTrack = activeTrackSlotId == sample.slotId();
            if (!stillPlaying) {
                clearActiveTrack();
            } else if (!previousTrack || sample.phaseOffsetTicks() >= 24L) {
                activeTrack.fadeOut(6);
                clearActiveTrack();
            } else {
                // Still playing the final split second of the finishing song.
                return;
            }
        }

        long remainingInterlude = sample.phaseDurationTicks() - sample.phaseOffsetTicks();
        if (activeInterlude != null) {
            boolean stillPlaying = !activeInterlude.isStopped() && mc.getSoundManager().isActive(activeInterlude);
            if (!stillPlaying || activeInterludeSlotId != sample.slotId()) {
                activeInterlude.fadeOut(4);
                clearActiveInterlude();
            } else {
                return;
            }
        }

        if (remainingInterlude >= 16L) {
            RadioInterludeSound interlude = new RadioInterludeSound(
                    ExampleMod.RADIO_INTERLUDE.get(), receiverPos, INTERLUDE_VOLUME, remainingInterlude);
            activeInterlude = interlude;
            activeInterludeSlotId = sample.slotId();
            mc.getSoundManager().play(interlude);
        }
    }

    private static void startTrack(Minecraft mc, RadioSchedule.BroadcastSample sample,
                                   long broadcastTick, int fadeInTicks) {
        int index = Math.floorMod(sample.track(), ExampleMod.RADIO_MUSIC.size());
        SoundEvent event = ExampleMod.RADIO_MUSIC.get(index).get();
        RadioTrackSound sound = new RadioTrackSound(
                event, receiverPos, sample.phaseOffsetTicks(), musicVolume(), fadeInTicks);
        activeTrack = sound;
        activeTrackSlotId = sample.slotId();
        activeTrackIndex = index;
        activeTrackStartBroadcastTick = broadcastTick;
        activeTrackTicksAlive = 0;
        mc.getSoundManager().play(sound);
    }

    private static void playControlSound(Minecraft mc, SoundEvent event, float volume) {
        mc.getSoundManager().play(new SimpleSoundInstance(
                event.getLocation(),
                SoundSource.RECORDS,
                volume,
                1.0F,
                SoundInstance.createUnseededRandom(),
                false,
                0,
                SoundInstance.Attenuation.LINEAR,
                receiverPos.getX() + 0.5D,
                receiverPos.getY() + 0.5D,
                receiverPos.getZ() + 0.5D,
                false));
    }

    private static void fadeOutAll(int fadeTicks) {
        if (activeTrack != null) {
            activeTrack.fadeOut(fadeTicks);
            clearActiveTrack();
        }
        if (activeInterlude != null) {
            activeInterlude.fadeOut(fadeTicks);
            clearActiveInterlude();
        }
    }

    private static void clearActiveTrack() {
        activeTrack = null;
        activeTrackSlotId = Long.MIN_VALUE;
        activeTrackIndex = -1;
        activeTrackStartBroadcastTick = Long.MIN_VALUE;
        activeTrackTicksAlive = 0;
    }

    private static void clearActiveInterlude() {
        activeInterlude = null;
        activeInterludeSlotId = Long.MIN_VALUE;
    }

    private static long currentOverworldTime(Minecraft mc) {
        long estimated = syncedServerTime + ticksSinceSync;
        if (mc.level != null && mc.level.dimension().equals(Level.OVERWORLD)) {
            long levelTime = mc.level.getGameTime();
            if (levelTime > 0L && Math.abs(levelTime - estimated) <= 40L) {
                return levelTime;
            }
        }
        return estimated;
    }

    private static boolean isNearReceiver(Minecraft mc, double rangeSqr) {
        return mc.player != null && mc.level != null
                && mc.level.dimension().equals(Level.OVERWORLD)
                && distanceToReceiverSqr(mc) <= rangeSqr;
    }

    private static double distanceToReceiverSqr(Minecraft mc) {
        double dx = mc.player.getX() - (receiverPos.getX() + 0.5D);
        double dy = mc.player.getY() - (receiverPos.getY() + 0.5D);
        double dz = mc.player.getZ() - (receiverPos.getZ() + 0.5D);
        return dx * dx + dy * dy + dz * dz;
    }

    /**
     * Streaming 3D radio track with background Vorbis seeking and smooth
     * fade-in/fade-out envelopes.
     */
    private static final class RadioTrackSound extends AbstractTickableSoundInstance {
        private final long offsetTicks;
        private final float targetVolume;
        private final int fadeInTicks;
        private volatile boolean streamReady;
        private int ageTicks;
        private boolean fadingOut;
        private int fadeOutTotal;
        private int fadeOutRemaining;
        private float fadeOutStartVolume;

        private RadioTrackSound(SoundEvent event, BlockPos pos, long offsetTicks,
                                float targetVolume, int fadeInTicks) {
            super(event, SoundSource.RECORDS, RandomSource.create());
            this.x = pos.getX() + 0.5D;
            this.y = pos.getY() + 0.5D;
            this.z = pos.getZ() + 0.5D;
            this.offsetTicks = Math.max(0L, offsetTicks);
            this.targetVolume = targetVolume;
            this.fadeInTicks = Math.max(1, fadeInTicks);
            this.volume = 0.01F;
            this.pitch = 1.0F;
            this.looping = false;
            this.delay = 0;
            this.attenuation = Attenuation.LINEAR;
            this.relative = false;
        }

        void fadeOut(int ticks) {
            if (fadingOut || isStopped()) return;
            fadingOut = true;
            fadeOutTotal = Math.max(1, ticks);
            fadeOutRemaining = fadeOutTotal;
            fadeOutStartVolume = volume;
        }

        void stopNow() {
            stop();
        }

        @Override
        public void tick() {
            if (fadingOut) {
                fadeOutRemaining--;
                if (fadeOutRemaining <= 0) {
                    volume = 0.0F;
                    stop();
                    return;
                }
                volume = fadeOutStartVolume * ((float) fadeOutRemaining / fadeOutTotal);
                return;
            }
            if (!streamReady) {
                volume = 0.01F;
                return;
            }
            ageTicks++;
            float t = Mth.clamp((float) ageTicks / fadeInTicks, 0.0F, 1.0F);
            volume = Math.max(0.01F, targetVolume * t);
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public CompletableFuture<AudioStream> getStream(SoundBufferLibrary buffers, Sound sound, boolean looping) {
            long createdNanos = System.nanoTime();
            return buffers.getStream(sound.getPath(), false).thenApply(base -> {
                if (base == null) return null;
                try {
                    AudioStream stream = new SeekingStream(base, offsetTicks, createdNanos);
                    streamReady = true;
                    return stream;
                } catch (IOException e) {
                    try {
                        base.close();
                    } catch (IOException ignored) { }
                    return null;
                }
            });
        }
    }

    /** Short soft radio-static air between songs, fading cleanly at both edges. */
    private static final class RadioInterludeSound extends AbstractTickableSoundInstance {
        private final float targetVolume;
        private final long maxTicks;
        private int ageTicks;
        private boolean fadingOut;
        private int fadeOutTotal;
        private int fadeOutRemaining;
        private float fadeOutStartVolume;

        private RadioInterludeSound(SoundEvent event, BlockPos pos, float targetVolume, long maxTicks) {
            super(event, SoundSource.RECORDS, RandomSource.create());
            this.x = pos.getX() + 0.5D;
            this.y = pos.getY() + 0.5D;
            this.z = pos.getZ() + 0.5D;
            this.targetVolume = targetVolume;
            this.maxTicks = Math.max(8L, maxTicks);
            this.volume = 0.01F;
            this.pitch = 1.0F;
            this.looping = false;
            this.delay = 0;
            this.attenuation = Attenuation.LINEAR;
            this.relative = false;
        }

        void fadeOut(int ticks) {
            if (fadingOut || isStopped()) return;
            fadingOut = true;
            fadeOutTotal = Math.max(1, ticks);
            fadeOutRemaining = fadeOutTotal;
            fadeOutStartVolume = volume;
        }

        void stopNow() {
            stop();
        }

        @Override
        public void tick() {
            if (fadingOut) {
                fadeOutRemaining--;
                if (fadeOutRemaining <= 0) {
                    volume = 0.0F;
                    stop();
                    return;
                }
                volume = fadeOutStartVolume * ((float) fadeOutRemaining / fadeOutTotal);
                return;
            }
            ageTicks++;
            if (ageTicks >= maxTicks - 6L) {
                fadeOut(6);
                return;
            }
            float t = Mth.clamp(ageTicks / 8.0F, 0.0F, 1.0F);
            volume = Math.max(0.01F, targetVolume * t);
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }
    }

    /**
     * Wraps a streaming OGG {@link AudioStream}, discards already-broadcast PCM
     * frames on the background loader thread (with decode-time compensation),
     * and returns LWJGL-compatible direct {@link ByteBuffer}s aligned to the
     * stream's frame size.
     */
    static final class SeekingStream implements AudioStream {
        private static final int SKIP_CHUNK = 1 << 18;
        private static final int READ_FLOOR = 1 << 16;

        private final AudioStream base;
        private final AudioFormat format;
        private final int frameSize;
        private ByteBuffer pending;
        private boolean eof;

        SeekingStream(AudioStream base, long offsetTicks, long createdNanos) throws IOException {
            this.base = base;
            this.format = base.getFormat();
            this.frameSize = Math.max(1, format.getFrameSize());
            if (offsetTicks > 0L) {
                double bytesPerSecond = frameSize * (double) format.getSampleRate();
                long initialSkip = alignFrame(Math.round((offsetTicks / 20.0D) * bytesPerSecond), frameSize);
                discardBytes(initialSkip);
                if (!eof) {
                    long elapsedNanos = Math.max(0L, System.nanoTime() - createdNanos);
                    long compensation = alignFrame(
                            Math.round((elapsedNanos / 1_000_000_000.0D) * bytesPerSecond), frameSize);
                    long maxCompensation = alignFrame(Math.round(bytesPerSecond * 10.0D), frameSize);
                    if (compensation > 0L && compensation <= maxCompensation) {
                        discardBytes(compensation);
                    }
                }
            }
        }

        private void discardBytes(long bytesToSkip) throws IOException {
            long remaining = bytesToSkip;
            while (remaining > 0L && !eof) {
                if (pending == null || !pending.hasRemaining()) {
                    int ask = (int) Math.min(remaining, SKIP_CHUNK);
                    ByteBuffer chunk = base.read(Math.max(frameSize, ask));
                    if (chunk == null || !chunk.hasRemaining()) {
                        eof = true;
                        pending = null;
                        return;
                    }
                    pending = chunk;
                }
                int skip = (int) Math.min(remaining, pending.remaining());
                pending.position(pending.position() + skip);
                remaining -= skip;
            }
        }

        @Override
        public AudioFormat getFormat() {
            return format;
        }

        @Override
        public ByteBuffer read(int size) throws IOException {
            if (eof && (pending == null || !pending.hasRemaining())) {
                return null;
            }
            int want = (int) alignFrame(Math.max(frameSize, size), frameSize);
            ByteBuffer out = BufferUtils.createByteBuffer(want);
            while (out.hasRemaining()) {
                if (pending == null || !pending.hasRemaining()) {
                    if (eof) break;
                    int ask = Math.max(out.remaining(), READ_FLOOR);
                    ByteBuffer chunk = base.read(ask);
                    if (chunk == null || !chunk.hasRemaining()) {
                        eof = true;
                        pending = null;
                        break;
                    }
                    pending = chunk;
                }
                int take = Math.min(pending.remaining(), out.remaining());
                int oldLimit = pending.limit();
                pending.limit(pending.position() + take);
                out.put(pending);
                pending.limit(oldLimit);
            }
            int valid = out.position() - (out.position() % frameSize);
            if (valid <= 0) {
                return null;
            }
            out.limit(valid);
            out.position(0);
            return out;
        }

        @Override
        public void close() throws IOException {
            base.close();
        }

        private static long alignFrame(long bytes, int frameSize) {
            if (bytes <= 0L) return 0L;
            return bytes - (bytes % frameSize);
        }
    }
}
