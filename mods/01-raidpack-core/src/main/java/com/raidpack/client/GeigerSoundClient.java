package com.raidpack.client;

import com.raidpack.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Diegetic dosimeter audio. While the raid HUD reports radiation or the player
 * approaches a radiation anomaly zone, the detector clicks locally
 * (non-positional, like the device hangs on the stalker's belt).
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class GeigerSoundClient {
    /** Random spread of each gap so the pattern never sounds mechanical. */
    private static final float JITTER = 0.25F;

    private static long nextClickMillis;
    private static long lastClickMillis;
    private static float needleJitter;
    private static final RandomSource RANDOM = RandomSource.create();

    private GeigerSoundClient() {
    }

    /** Milliseconds since the last detector click; used by the HUD needle. */
    public static long clickAge() {
        return lastClickMillis == 0L ? Long.MAX_VALUE : System.currentTimeMillis() - lastClickMillis;
    }

    /** Per-click needle swing in GUI pixels, refreshed on every click. */
    public static float needleJitter() {
        return needleJitter;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.isPaused()) return;
        LocalPlayer player = minecraft.player;
        if (player == null) {
            nextClickMillis = 0L;
            lastClickMillis = 0L;
            needleJitter = 0.0F;
            return;
        }
        int radiation = RaidHudClient.snapshot().radiation();
        float proximity = (minecraft.level != null && player.isAlive()
                && !player.isCreative() && !player.isSpectator())
                ? ContaminationProximity.forLevel(minecraft.level).radiation()
                : 0.0F;
        long baseInterval = ContaminationSoundProfile.geigerIntervalMs(radiation, proximity);
        if (baseInterval <= 0L) {
            // Keep nextClickMillis so stepping back and forth across the warning margin
            // cannot spam clicks; it expires naturally once the player leaves the zone.
            lastClickMillis = 0L;
            needleJitter = 0.0F;
            return;
        }
        long now = System.currentTimeMillis();
        if (nextClickMillis > now + baseInterval) {
            nextClickMillis = now + baseInterval;
        }
        if (now < nextClickMillis) {
            return;
        }
        lastClickMillis = now;
        needleJitter = RANDOM.nextFloat() * 4.0F - 2.0F;
        float volume = ContaminationSoundProfile.geigerVolume(radiation, proximity);
        player.playNotifySound(ExampleMod.GEIGER_CLICK.get(), SoundSource.AMBIENT, volume,
                0.9F + RANDOM.nextFloat() * 0.2F);
        nextClickMillis = now + jitteredInterval(baseInterval);
    }

    /** Gap before the next click, with jitter; shrinks as dose or proximity grows. */
    private static long jitteredInterval(long base) {
        float jitter = 1.0F + (ThreadLocalRandom.current().nextFloat() * 2.0F - 1.0F) * JITTER;
        return Math.max(ContaminationSoundProfile.GEIGER_PANIC_INTERVAL_MS, Math.round(base * jitter));
    }
}
