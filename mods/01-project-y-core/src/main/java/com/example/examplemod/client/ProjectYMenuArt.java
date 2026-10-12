package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** Shared cinematic treatment for the front end, drawn through Modern UI. */
final class ProjectYMenuArt {
    static final int TEXT = 0xFFF4F0E7;
    static final int MUTED = 0xFFAEB9B5;
    static final int DIM = 0xFF7F9290;
    static final int AMBER = 0xFFE7B675;
    private static final ResourceLocation BACKGROUND = new ResourceLocation(
            ExampleMod.MODID, "textures/gui/project_y_title_background.png");
    // Native dimensions of the panorama; UVs must sample the entire asset.
    private static final int IMAGE_WIDTH = 1672;
    private static final int IMAGE_HEIGHT = 941;

    private ProjectYMenuArt() {}

    static void background(GuiGraphics graphics, int width, int height) {
        backgroundStill(graphics, width, height);
    }

    /** Full panorama with restrained motion. Mouse offsets are normalized to -0.5..0.5. */
    static void backgroundAnimated(GuiGraphics graphics, int width, int height,
                                   float timeSec, float parallaxX, float parallaxY) {
        float zoom = 1.012F + 0.003F * (float) Math.sin(timeSec * 0.08F);
        float scale = Math.max(width / (float) IMAGE_WIDTH, height / (float) IMAGE_HEIGHT) * zoom;
        // Bound movement by the cover margin on each axis, including narrow and ultrawide windows.
        float marginX = Math.max(0, (IMAGE_WIDTH * scale - width) * 0.5F);
        float marginY = Math.max(0, (IMAGE_HEIGHT * scale - height) * 0.5F);
        float budgetX = Math.min(marginX, width * 0.012F);
        float budgetY = Math.min(marginY, height * 0.010F);
        float driftX = budgetX * (0.45F * (float) Math.sin(timeSec * 0.07F)
                + 0.7F * Math.max(-0.5F, Math.min(0.5F, parallaxX)));
        float driftY = budgetY * (0.45F * (float) Math.cos(timeSec * 0.06F)
                + 0.7F * Math.max(-0.5F, Math.min(0.5F, parallaxY)));
        drawPanorama(graphics, width, height, scale, driftX, driftY);
        vignette(graphics, width, height, 0x2A080D10, 0x66060B0D, 0x88060B0D);
    }

    private static void drawPanorama(GuiGraphics graphics, int width, int height,
                                     float scale, float driftX, float driftY) {
        graphics.fill(0, 0, width, height, 0xFF080D0E);
        graphics.pose().pushPose();
        try {
            graphics.pose().translate((width - IMAGE_WIDTH * scale) * 0.5F + driftX,
                    (height - IMAGE_HEIGHT * scale) * 0.5F + driftY, 0);
            graphics.pose().scale(scale, scale, 1);
            // Scale geometry, not the sampled UV rectangle: the latter caused the extreme crop.
            graphics.blit(BACKGROUND, 0, 0, 0, 0, 0, IMAGE_WIDTH, IMAGE_HEIGHT, IMAGE_WIDTH, IMAGE_HEIGHT);
        } finally {
            graphics.pose().popPose();
        }
    }

    private static void backgroundStill(GuiGraphics graphics, int width, int height) {
        float scale = Math.max(width / (float) IMAGE_WIDTH, height / (float) IMAGE_HEIGHT);
        drawPanorama(graphics, width, height, scale, 0, 0);
        vignette(graphics, width, height, 0x4A080D10, 0x88060B0D, 0xB0060B0D);
    }

    private static void vignette(GuiGraphics graphics, int width, int height,
                                 int wash, int topShade, int bottomShade) {
        graphics.fill(0, 0, width, height, wash);
        graphics.fillGradient(0, 0, width, height / 5, topShade, 0x00060B0D);
        graphics.fillGradient(0, height * 3 / 5, width, height, 0x00060B0D, bottomShade);
    }

    static void menuCard(ExtendedGuiGraphics modern, int left, int top, int right, int bottom) {
        modern.setColor(0x66000000);
        modern.fillRoundRect(left + 4, top + 6, right + 4, bottom + 8, 8);
        modern.setColor(0xFF7A6544);
        modern.fillRoundRect(left, top, right, bottom, 7);
        modern.setColor(0xF20E1514);
        modern.fillRoundRect(left + 1, top + 1, right - 1, bottom - 1, 6);
    }

    static void primaryButton(ExtendedGuiGraphics modern, int left, int top, int right, int bottom,
                              boolean active, boolean enabled) {
        if (!enabled) {
            darkButton(modern, left, top, right, bottom, false, false);
            return;
        }
        modern.setColor(active ? 0xFFF3D7A8 : 0xFFE4C48E);
        modern.fillRoundRect(left, top, right, bottom, 4);
    }

    static void darkButton(ExtendedGuiGraphics modern, int left, int top, int right, int bottom,
                           boolean active, boolean enabled) {
        int border = !enabled ? 0xFF2A3330 : active ? AMBER : 0xFF4A5C56;
        int fill = !enabled ? 0xFF121918 : active ? 0xFF2A3834 : 0xFF1A2422;
        modern.setColor(border);
        modern.fillRoundRect(left, top, right, bottom, 4);
        modern.setColor(fill);
        modern.fillRoundRect(left + 1, top + 1, right - 1, bottom - 1, 3);
    }

    static void characterCard(ExtendedGuiGraphics modern, int left, int top, int right, int bottom,
                              boolean selected, boolean hovered) {
        int border = selected ? AMBER : hovered ? 0xFF8D7350 : 0xFF31403C;
        int fill = selected ? 0xF2182220 : hovered ? 0xF0161E1C : 0xE0121918;
        int inset = selected ? 2 : 1;
        modern.setColor(border);
        modern.fillRoundRect(left, top, right, bottom, 5);
        modern.setColor(fill);
        modern.fillRoundRect(left + inset, top + inset, right - inset, bottom - inset, 4);
    }
}
