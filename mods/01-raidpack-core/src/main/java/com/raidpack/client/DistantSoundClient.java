package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.blowout.BlowoutPhase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Rare sound-of-the-world layer: every few minutes the Zone itself is audible
 * — a crow cry carried on the wind or a far-off mutant roar (Audio Expansion
 * distant roars, mixed from predator families). All playback is a quiet,
 * non-positional murmur, deliberately vague: it should read as "somewhere out
 * there", not as an enemy bearing. Yields entirely to the blowout soundscape.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class DistantSoundClient {
    /** Shortest pause between world murmur events, ticks. */
    private static final int MIN_DELAY_TICKS = 150 * 20;
    /** Longest pause between world murmur events, ticks. */
    private static final int MAX_DELAY_TICKS = 420 * 20;
    /** Leave the blowout its own soundtrack. */
    private static final int RESUME_DELAY_TICKS = 60 * 20;

    private static int nextDelayTicks = RESUME_DELAY_TICKS;
    private static int lastRoarSlot = -1;
    private static SoundInstance activeSound;

    private DistantSoundClient() {
    }

    static void stopActive(Minecraft minecraft) {
        if (activeSound != null && minecraft != null) {
            minecraft.getSoundManager().stop(activeSound);
            activeSound = null;
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.isPaused()) {
            return;
        }
        if (minecraft.player == null || minecraft.level == null
                || minecraft.level.dimension() != Level.OVERWORLD) {
            stopActive(minecraft);
            nextDelayTicks = RESUME_DELAY_TICKS;
            return;
        }
        BlowoutClient.Snapshot blowout = BlowoutClient.snapshot();
        if (blowout.active() || blowout.phase() == BlowoutPhase.PRESSURE
                || UndergroundAmbienceClient.isSuppressingOutdoorWorldSounds(minecraft.level, minecraft.player)) {
            stopActive(minecraft);
            nextDelayTicks = RESUME_DELAY_TICKS;
            return;
        }
        if (activeSound != null && !minecraft.getSoundManager().isActive(activeSound)) {
            activeSound = null;
        }
        if (--nextDelayTicks > 0) {
            return;
        }
        nextDelayTicks = MIN_DELAY_TICKS + minecraft.level.random.nextInt(MAX_DELAY_TICKS - MIN_DELAY_TICKS);
        boolean crows = minecraft.level.random.nextFloat() < 0.45F
                && minecraft.level.getRainLevel(1.0F) < 0.6F;
        if (crows) {
            play(minecraft, ExampleMod.BLOWOUT_CROWS.get(), 0.30F, 0.92F + minecraft.level.random.nextFloat() * 0.12F);
        } else {
            play(minecraft, ExampleMod.ZONE_DISTANT_ROAR.get(), 0.32F, 0.90F + minecraft.level.random.nextFloat() * 0.06F);
        }
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        stopActive(Minecraft.getInstance());
        nextDelayTicks = RESUME_DELAY_TICKS;
        lastRoarSlot = -1;
    }

    private static void play(Minecraft minecraft, net.minecraft.sounds.SoundEvent sound, float volume, float pitch) {
        stopActive(minecraft);
        SoundInstance instance = new SimpleSoundInstance(sound.getLocation(), SoundSource.AMBIENT,
                volume, pitch, SoundInstance.createUnseededRandom(), false, 0,
                SoundInstance.Attenuation.NONE, 0.0D, 0.0D, 0.0D, true);
        activeSound = instance;
        minecraft.getSoundManager().play(instance);
    }
}
