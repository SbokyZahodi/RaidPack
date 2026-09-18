package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.anomalies.AnomalyInstance;
import com.example.examplemod.anomalies.AnomalyType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** One pressure pass before the HUD, with a clear central view and no texture tiling. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class AnomalyOverlayRenderer {
    private static final float[] strength = new float[AnomalyType.values().length];
    private static final float[] previous = new float[strength.length];
    private static float flashStrength;
    private static float previousFlash;
    private static int flashRgb = 0xD6ECFF;

    private AnomalyOverlayRenderer() { }

    /** Fullscreen hit flash fired by discharge triggers near the player. */
    public static void flashHit(AnomalyType type) {
        if (type == AnomalyType.ELECTRA) {
            flashRgb = 0xD6ECFF;
            flashStrength = 1.0F;
        } else if (type == AnomalyType.KISSEL) {
            flashRgb = 0x8CFF2E;
            flashStrength = 0.75F;
        } else if (type == AnomalyType.LIGHTER) {
            flashRgb = 0xFF7A1A;
            flashStrength = 0.8F;
        } else if (type == AnomalyType.CAROUSEL) {
            flashRgb = 0xB8AC93;
            flashStrength = 0.7F;
        } else {
            flashRgb = 0xFFFFFF;
            flashStrength = Math.max(flashStrength, 0.6F);
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            java.util.Arrays.fill(strength, 0);
            java.util.Arrays.fill(previous, 0);
            flashStrength = 0.0F;
            previousFlash = 0.0F;
            return;
        }
        if (mc.isPaused()) return;
        boolean[] inside = new boolean[strength.length];
        String dimension = mc.level.dimension().location().toString();
        for (AnomalyInstance field : AnomalyClientStore.getInstances()) {
            if (field.region().contains(dimension, mc.player.blockPosition())) inside[field.type().ordinal()] = true;
        }
        for (AnomalyInstance zone : AnomalyClientStore.getExposureZones()) {
            if (zone.region().containsHorizontal(dimension, mc.player.blockPosition())) {
                inside[zone.type().ordinal()] = true;
            }
        }
        for (int i = 0; i < strength.length; i++) {
            previous[i] = strength[i];
            strength[i] = Mth.clamp(strength[i] + (inside[i] ? 0.08F : -0.06F), 0, 1);
        }
        previousFlash = flashStrength;
        flashStrength = Math.max(0.0F, flashStrength - 0.18F);
    }

    @SubscribeEvent
    public static void render(RenderGuiEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.options.hideGui) return;
        float amount = 0;
        AnomalyType dominant = null;
        for (AnomalyType type : AnomalyType.values()) {
            float value = Mth.lerp(event.getPartialTick(), previous[type.ordinal()], strength[type.ordinal()]);
        if (value > amount) { amount = value; dominant = type; }
        }
        GuiGraphics g = event.getGuiGraphics();
        int w = mc.getWindow().getGuiScaledWidth();
        int h = mc.getWindow().getGuiScaledHeight();
        float flash = Mth.lerp(event.getPartialTick(), previousFlash, flashStrength);
        if (flash > 0.01F) {
            int flashAlpha = (int) (100 * flash * flash);
            g.fill(0, 0, w, h, flashAlpha << 24 | flashRgb);
        }
        if (dominant == null) return;
        int rgb = switch (dominant) {
            case ELECTRA -> 0x709CD9;
            case KISSEL -> 0x7FE81A;
            case LIGHTER -> 0xD96020;
            case STEAM -> 0xB3BBC0;
            case CAROUSEL, TRAMPOLINE, FUNNEL -> 0x8F9DA5;
            case BLACKHOLE -> 0x79618E;
        };
        int edgeX = Math.max(1, w / 9), edgeY = Math.max(1, h / 8);
        float pulse = 0.88F + 0.12F * Mth.sin((mc.level.getGameTime() % 24000 + event.getPartialTick()) * 0.08F);
        int alpha = (int) (42 * amount * pulse);
        g.fillGradient(0, 0, w, edgeY, alpha << 24 | rgb, rgb);
        g.fillGradient(0, h - edgeY, w, h, rgb, alpha << 24 | rgb);
        // Side strips stop before the top/bottom gradients so corner opacity does not stack.
        for (int x = 0; x < edgeX; x++) {
            int a = (int) (alpha * Math.pow(1 - x / (float) edgeX, 2));
            g.fill(x, edgeY, x + 1, h - edgeY, a << 24 | rgb);
            g.fill(w - x - 1, edgeY, w - x, h - edgeY, a << 24 | rgb);
        }
    }
}
