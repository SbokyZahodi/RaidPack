package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.client.hudshader.HudShaderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Failing-vitals presentation at critical health: a slowing heartbeat on the
 * belt channel plus a dark pulsing vignette synced to the same clock. The
 * layer is deliberately quiet — it must warn without smothering the world
 * grade the way the combat overlay does for incoming hits.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class LowHealthClient {
    /** HP fraction where the failing-vitals layer starts to engage. */
    private static final float ENGAGE_FRACTION = 0.35F;
    /** Beat period at 35% health, milliseconds. */
    private static final long SLOW_BEAT_MS = 1500L;
    /** Beat period near zero health, milliseconds. */
    private static final long PANIC_BEAT_MS = 640L;
    private static final int FALLBACK_VIGNETTE_RGB = 0x101012;

    private static LocalPlayer ownerPlayer;
    private static float severity;
    private static float previous;
    private static long nextBeat;
    private static long beatStarted = -1L;
    private static long ticks;

    private LowHealthClient() {
    }

    /** Smoothed low-health severity in [0, 1] below 35% HP, interpolated for rendering. */
    public static float severity(float partialTick) {
        return Mth.lerp(Mth.clamp(partialTick, 0.0F, 1.0F), previous, severity);
    }

    /** Heartbeat envelope in [0, 1] synchronized to the audible heartbeat cue. */
    public static float pulse() {
        if (beatStarted < 0L || severity <= 0.015F) return 0.0F;
        long beatAge = Math.max(0L, System.currentTimeMillis() - beatStarted);
        return (float) Math.exp(-beatAge / 240.0D);
    }

    public static float time(float partialTick) {
        return (ticks + Mth.clamp(partialTick, 0.0F, 1.0F)) / 20.0F;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != ownerPlayer) {
            reset();
            ownerPlayer = minecraft.player;
        }
        boolean alive = minecraft.player != null && minecraft.player.isAlive();
        boolean dying = minecraft.player != null && !alive
                && PlayerDeathClient.preserveScreenEffects(minecraft.player);
        if (minecraft.level == null || minecraft.player == null || minecraft.isPaused()
                || (!alive && !dying) || minecraft.player.isCreative()
                || minecraft.player.isSpectator()) {
            if (minecraft.level == null || minecraft.player == null
                    || (!alive && !dying) || minecraft.player.isCreative()
                    || minecraft.player.isSpectator()) {
                reset();
            }
            return;
        }
        ticks++;
        float fraction = minecraft.player.getHealth()
                / Math.max(1.0F, minecraft.player.getMaxHealth());
        float target = fraction < ENGAGE_FRACTION
                ? (ENGAGE_FRACTION - fraction) / ENGAGE_FRACTION : 0.0F;
        previous = severity;
        severity = Mth.lerp(0.08F, severity, target);
        if (dying) {
            // Keep the failing-vitals visual through blackout without doubling death audio.
            return;
        }
        if (severity < 0.02F) {
            if (nextBeat != 0L) {
                reset();
            }
            return;
        }
        long now = System.currentTimeMillis();
        if (now < nextBeat) {
            return;
        }
        beatStarted = now;
        nextBeat = now + (long) Mth.lerp(severity, SLOW_BEAT_MS, PANIC_BEAT_MS);
        // Non-positional, like the dosimeter: the sound hangs on the stalker.
        minecraft.getSoundManager().play(new SimpleSoundInstance(
                ExampleMod.ZONE_HEARTBEAT.get().getLocation(),
                SoundSource.PLAYERS,
                0.30F + 0.22F * severity,
                1.0F,
                SoundInstance.createUnseededRandom(),
                false, 0, SoundInstance.Attenuation.NONE, 0.0D, 0.0D,
                0.0D, true));
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
        ownerPlayer = null;
    }

    @SubscribeEvent
    public static void render(RenderGuiEvent.Pre event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null || minecraft.options.hideGui
                || (!minecraft.player.isAlive() && !PlayerDeathClient.preserveScreenEffects(minecraft.player))
                || minecraft.player.isCreative()
                || minecraft.player.isSpectator() || severity <= 0.015F) {
            return;
        }
        // The fullscreen HUD shader owns desaturation + darkening when enabled.
        if (HudShaderSystem.handlesLowHealth()) {
            return;
        }
        float amount = severity(event.getPartialTick());
        float intensity = Math.min(1.0F, amount * 0.65F + amount * pulse() * 0.35F);
        if (intensity <= 0.01F) {
            return;
        }
        GuiGraphics graphics = event.getGuiGraphics();
        int width = minecraft.getWindow().getGuiScaledWidth();
        int height = minecraft.getWindow().getGuiScaledHeight();
        int edgeX = Math.max(2, width / 4);
        int edgeY = Math.max(2, height / 3);
        int alpha = (int) (135 * intensity);
        graphics.fillGradient(0, 0, width, edgeY, alpha << 24 | FALLBACK_VIGNETTE_RGB, FALLBACK_VIGNETTE_RGB);
        graphics.fillGradient(0, height - edgeY, width, height, FALLBACK_VIGNETTE_RGB, alpha << 24 | FALLBACK_VIGNETTE_RGB);
        for (int x = 0; x < edgeX; x++) {
            int a = (int) (alpha * Math.pow(1.0F - x / (float) edgeX, 2.0F));
            graphics.fill(x, edgeY, x + 1, height - edgeY, a << 24 | FALLBACK_VIGNETTE_RGB);
            graphics.fill(width - x - 1, edgeY, width - x, height - edgeY, a << 24 | FALLBACK_VIGNETTE_RGB);
        }
    }

    private static void reset() {
        severity = 0.0F;
        previous = 0.0F;
        nextBeat = 0L;
        beatStarted = -1L;
        ticks = 0L;
    }
}
