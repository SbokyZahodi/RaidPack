package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.combat.CombatImpact;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

/**
 * Fullscreen combat vignette plus a directional marker so a shot reads as a
 * hit from a side, not just a red flash.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class CombatOverlay {
    private static final int BULLET_RGB = 0x7A1414;
    private static final int MUTANT_RGB = 0x5A2A16;
    private static final float DECAY = 0.14F;
    private static float trauma;
    private static float previous;

    private CombatOverlay() {
    }

    public static void addHit(float amount) {
        trauma = CombatImpact.clamp(trauma + amount);
    }

    public static void reset() {
        trauma = 0.0F;
        previous = 0.0F;
    }

    public static boolean active() {
        return trauma > 0.02F || previous > 0.02F;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.isPaused()) {
            reset();
            return;
        }
        previous = trauma;
        trauma = Math.max(0.0F, trauma - DECAY);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void render(RenderGuiEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.options.hideGui) {
            return;
        }
        float amount = (float) Mth.lerp(event.getPartialTick(), previous, trauma);
        if (amount <= 0.01F) {
            return;
        }
        GuiGraphics graphics = event.getGuiGraphics();
        int width = mc.getWindow().getGuiScaledWidth();
        int height = mc.getWindow().getGuiScaledHeight();
        int rgb = CombatImpactClient.lastKind() == CombatImpact.Kind.MUTANT ? MUTANT_RGB : BULLET_RGB;
        if (CombatImpactClient.lastArmored() && CombatImpactClient.lastKind() == CombatImpact.Kind.BULLET) {
            rgb = 0x6A3A32;
        }
        drawVignette(graphics, width, height, rgb, amount);
        drawMarker(graphics, width, height, rgb, amount, CombatImpactClient.lastRelativeYaw());
    }

    private static void drawVignette(GuiGraphics graphics, int width, int height, int rgb, float amount) {
        int edgeX = Math.max(2, width / 7);
        int edgeY = Math.max(2, height / 6);
        int alpha = (int) (90 * amount);
        graphics.fillGradient(0, 0, width, edgeY, alpha << 24 | rgb, rgb);
        graphics.fillGradient(0, height - edgeY, width, height, rgb, alpha << 24 | rgb);
        for (int x = 0; x < edgeX; x++) {
            int a = (int) (alpha * Math.pow(1.0F - x / (float) edgeX, 2));
            graphics.fill(x, edgeY, x + 1, height - edgeY, a << 24 | rgb);
            graphics.fill(width - x - 1, edgeY, width - x, height - edgeY, a << 24 | rgb);
        }
        if (amount > 0.45F) {
            int flash = (int) (28 * (amount - 0.45F) / 0.55F);
            graphics.fill(0, 0, width, height, flash << 24 | rgb);
        }
    }

    private static void drawMarker(GuiGraphics graphics, int width, int height, int rgb, float amount, float relativeYaw) {
        int alpha = (int) (210 * Math.min(1.0F, amount * 1.35F));
        if (alpha < 8) {
            return;
        }
        int radius = Math.round(Math.min(width, height) * 0.28F);
        int color = alpha << 24 | rgb;
        int tip = Math.max(12, alpha / 2) << 24 | 0xE8D0C0;
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(width / 2.0F, height / 2.0F, 0.0F);
        pose.mulPose(Axis.ZP.rotationDegrees(relativeYaw));
        graphics.fill(-8, -radius - 4, 8, -radius + 6, color);
        graphics.fill(-4, -radius - 14, 4, -radius - 4, tip);
        pose.popPose();
    }
}
