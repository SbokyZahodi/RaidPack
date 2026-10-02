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

    private ProjectYMenuArt() {}

    static void background(GuiGraphics graphics, int width, int height) {
        backgroundStill(graphics, width, height);
    }

    /**
     * Animated cinematic variant for the title screen: slow Ken Burns drift,
     * mouse parallax, drifting fog bands, rising embers, scanlines and a
     * vignette. Pure code, no new assets: everything derives from the shared
     * panorama texture and procedural overlays.
     *
     * @param timeSec seconds since the screen opened, drives every motion
     * @param parallaxX mouse parallax offset in pixels, roughly -12..12
     * @param parallaxY mouse parallax offset in pixels, roughly -8..8
     */
    static void backgroundAnimated(GuiGraphics graphics, int width, int height,
                                   float timeSec, float parallaxX, float parallaxY) {
        graphics.fill(0, 0, width, height, 0xFF080D0E);

        // Slow Ken Burns breathing plus a gentle lateral drift.
        float zoom = 1.05F + 0.025F * (float) Math.sin(timeSec * 0.11F);
        float driftX = 16.0F * (float) Math.sin(timeSec * 0.07F)
                + 8.0F * (float) Math.sin(timeSec * 0.023F + 1.7F);
        float driftY = 9.0F * (float) Math.cos(timeSec * 0.09F + 0.6F);
        float scale = Math.max(width / 1536.0F, height / 1024.0F) * zoom;
        float imageWidth = 1536.0F * scale;
        float imageHeight = 1024.0F * scale;
        float centerX = width * 0.5F + driftX + parallaxX;
        float centerY = height * 0.5F + driftY + parallaxY;
        int left = Math.round(centerX - imageWidth * 0.5F);
        int top = Math.round(centerY - imageHeight * 0.5F);
        graphics.blit(BACKGROUND, left, top, 0, 0, 0,
                Math.round(imageWidth), Math.round(imageHeight), 1536, 1024);

        // Cold wash so the amber horizon keeps glowing through the night.
        graphics.fill(0, 0, width, height, 0x22070D10);

        drawFogBands(graphics, width, height, timeSec);
        drawEmbers(graphics, width, height, timeSec);

        // Stepped legibility shade on the left: a cheap horizontal falloff
        // that keeps navigation readable without per-column fills.
        float shade = Math.min(width, 640.0F);
        int strips = 8;
        for (int index = 0; index < strips; index++) {
            float t = 1.0F - index / (float) strips;
            int alpha = Math.round(200.0F * t * t);
            int stripLeft = Math.round(shade * index / strips);
            int stripRight = Math.round(shade * (index + 1) / strips);
            graphics.fill(stripLeft, 0, stripRight, height, (alpha << 24) | 0x070D10);
        }
        graphics.fillGradient(0, 0, width, height / 4, 0x55070D10, 0x00070D10);
        graphics.fillGradient(0, height / 2, width, height, 0x00070D10, 0xC0070D10);

        // CRT scanlines and a soft vignette for the stalker's-monitor feel.
        for (int y = 0; y < height; y += 4) {
            graphics.fill(0, y, width, y + 1, 0x0A000000);
        }
        int edge = Math.min(width, height) / 7;
        graphics.fillGradient(0, 0, width, edge, 0x66000000, 0x00000000);
        graphics.fillGradient(0, height - edge, width, height, 0x00000000, 0x66000000);
        graphics.fillGradient(0, 0, edge, height, 0x55000000, 0x00000000);
        graphics.fillGradient(width - edge, 0, width, height, 0x00000000, 0x55000000);
    }

    /** Two slow translucent fog bands sliding across the panorama. */
    private static void drawFogBands(GuiGraphics graphics, int width, int height, float timeSec) {
        int bandHeight = Math.max(60, height / 8);
        int firstTop = Math.round(height * 0.42F
                + 14.0F * (float) Math.sin(timeSec * 0.13F + 0.4F));
        graphics.fillGradient(0, firstTop, width, firstTop + bandHeight,
                0x0013181C, 0x2B1A2429);
        graphics.fillGradient(0, firstTop + bandHeight / 2, width, firstTop + bandHeight * 2,
                0x1A1A2429, 0x0013181C);
        int secondTop = Math.round(height * 0.66F
                + 18.0F * (float) Math.sin(timeSec * 0.09F + 2.1F));
        graphics.fillGradient(0, secondTop, width, secondTop + bandHeight,
                0x00101518, 0x241A2429);
    }

    /**
     * Rising Zone embers: fully deterministic from the particle index, so no
     * per-frame allocation and no visible popping when the screen reopens.
     */
    private static void drawEmbers(GuiGraphics graphics, int width, int height, float timeSec) {
        int count = Math.max(40, Math.min(80, width / 16));
        float rise = Math.max(height, 480.0F);
        for (int index = 0; index < count; index++) {
            float seed = hash01(index * 4 + 1);
            float seed2 = hash01(index * 4 + 2);
            float seed3 = hash01(index * 4 + 3);
            float seed4 = hash01(index * 4 + 4);
            float speed = 10.0F + 26.0F * seed2;
            float y = height - ((seed * rise + timeSec * speed) % (rise + 40.0F)) + 20.0F;
            if (y < -4.0F || y > height + 4.0F) {
                continue;
            }
            float x = seed3 * width + 14.0F * (float) Math.sin(timeSec * (0.5F + seed4) + seed * 40.0F);
            float flicker = 0.5F + 0.5F * (float) Math.sin(timeSec * (2.0F + 3.0F * seed4) + seed2 * 20.0F);
            float edgeFade = Math.min(1.0F, Math.min(y + 4.0F, height + 4.0F - y) / 60.0F);
            int alpha = Math.round((34.0F + 150.0F * flicker) * Math.max(0.0F, edgeFade));
            if (alpha < 6) {
                continue;
            }
            int color = seed2 > 0.72F ? 0xF4F0E7 : 0xE7B675;
            int size = seed4 > 0.85F ? 2 : 1;
            int px = Math.round(x);
            int py = Math.round(y);
            graphics.fill(px, py, px + size, py + size, (alpha << 24) | (color & 0xFFFFFF));
        }
    }

    private static float hash01(int n) {
        int h = n * 0x9E3779B1;
        h ^= h >>> 13;
        h *= 0x85EBCA6B;
        h ^= h >>> 16;
        return (h & 0xFFFFFF) / (float) 0x1000000;
    }

    private static void backgroundStill(GuiGraphics graphics, int width, int height) {
        graphics.fill(0, 0, width, height, 0xFF080D0E);
        float scale = Math.max(width / 1536.0F, height / 1024.0F);
        graphics.pose().pushPose();
        graphics.pose().translate(width * 0.5F, height * 0.5F, 0);
        graphics.pose().scale(scale, scale, 1);
        graphics.blit(BACKGROUND, -768, -512, 0, 0, 0, 1536, 1024, 1536, 1024);
        graphics.pose().popPose();
        graphics.fill(0, 0, width, height, 0x30070D10);
        // Smooth falloff keeps navigation legible and the amber horizon open.
        for (int x = 0; x < width; x++) {
            float t = x / (float) Math.max(1, width - 1);
            int alpha = Math.round(220 * (float) Math.pow(1 - t, 2.2));
            graphics.fill(x, 0, x + 1, height, (alpha << 24) | 0x070D10);
        }
        graphics.fillGradient(0, 0, width, height / 4, 0x55070D10, 0x00070D10);
        graphics.fillGradient(0, height / 2, width, height, 0x00070D10, 0xC0070D10);
    }

    static void button(ExtendedGuiGraphics modern, int left, int top, int right, int bottom,
                       boolean primary, boolean active, boolean enabled) {
        // Give every control a visible silhouette over both trees and the sky.
        modern.setColor(!enabled ? 0x80506368 : primary || active ? AMBER : 0xBF718480);
        modern.fillRoundRect(left, top, right, bottom, 3);
        modern.setColor(!enabled ? 0xE61A2428 : primary
                ? active ? 0xFFF0C48B : AMBER
                : active ? 0xF0324448 : 0xEB1A272B);
        modern.fillRoundRect(left + 1, top + 1, right - 1, bottom - 1, 2);
        if (active && enabled && !primary) {
            modern.setColor(AMBER);
            modern.fillRoundRect(left, top + 12, left + 3, bottom - 12, 1);
        }
    }
}
