package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.infection.InfectionLevels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Diegetic dosimeter audio. While the raid HUD reports radiation, the
 * detector clicks locally (non-positional, like the device hangs on the
 * stalker's belt). The click rate follows the contamination level the same
 * way the HUD bar does: rare single pops at trace levels, a continuous
 * rattle at lethal doses.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class GeigerSoundClient {
    /** Interval between clicks at 1% contamination. */
    private static final long CALM_INTERVAL_MS = 1100L;
    /** Interval floor at 100% contamination; below this the clicks blur together. */
    private static final long PANIC_INTERVAL_MS = 70L;
    /** Random spread of each gap so the pattern never sounds mechanical. */
    private static final float JITTER = 0.25F;
    private static final float VOLUME = 0.65F;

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
            return;
        }
        int radiation = RaidHudClient.snapshot().radiation();
        if (radiation <= 0) {
            // A clean dosimeter stays silent; re-arm the clock for the next
            // contamination so the first click comes immediately.
            nextClickMillis = 0L;
            lastClickMillis = 0L;
            needleJitter = 0.0F;
            return;
        }
        long now = System.currentTimeMillis();
        if (now < nextClickMillis) {
            return;
        }
        lastClickMillis = now;
        needleJitter = RANDOM.nextFloat() * 4.0F - 2.0F;
        player.playNotifySound(ExampleMod.GEIGER_CLICK.get(), SoundSource.AMBIENT, VOLUME,
                0.9F + RANDOM.nextFloat() * 0.2F);
        nextClickMillis = now + nextInterval(radiation);
    }

    /** Gap before the next click, with jitter; shrinks as the dose grows. */
    private static long nextInterval(int radiation) {
        float base = Mth.lerp(Mth.clamp(radiation / (float) InfectionLevels.MAX_VALUE, 0.0F, 1.0F),
                CALM_INTERVAL_MS, PANIC_INTERVAL_MS);
        float jitter = 1.0F + (ThreadLocalRandom.current().nextFloat() * 2.0F - 1.0F) * JITTER;
        return Math.max(PANIC_INTERVAL_MS, Math.round(base * jitter));
    }
}
