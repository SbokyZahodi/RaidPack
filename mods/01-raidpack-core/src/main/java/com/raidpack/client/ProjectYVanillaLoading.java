package com.raidpack.client;

import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.GenericDirtMessageScreen;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.ProgressScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.lang.ref.WeakReference;

/**
 * The Project Y take on the screens the game shows while a world is being
 * prepared: the dirt message screen ("Сохранение мира", "Подготовка мира", ...),
 * the progress screen of world save/optimise and the terrain receiving screen of
 * a single-player or multiplayer join, plus the chunk preparation screen.
 *
 * <p>All of them keep their vanilla behaviour - the terrain screen still times
 * itself out and closes on its own - and only lose their rendering: the Project Y
 * layer paints a still, the rotating radiation mark and the current stage
 * instead of the dirt plain and the centred vanilla label.</p>
 */
final class ProjectYVanillaLoading {
    private static final String TERRAIN_DETAIL_KEY = "g1.loading.terrain_detail";

    private static final long ROTOR_PERIOD_MS = 6000L;
    private static final int ROTOR_COLOR = 0xFFFFAF32;
    private static WeakReference<Screen> narratedScreen = new WeakReference<>(null);
    private static long lastChunkNarration;

    private ProjectYVanillaLoading() {
    }

    /** Cheap gate for the render event: unrelated screens never need a disk probe. */
    static boolean handles(Screen screen) {
        if (screen == null) return false;
        Class<?> type = screen.getClass();
        return type == GenericDirtMessageScreen.class || type == ProgressScreen.class
                || type == ReceivingLevelScreen.class || type == LevelLoadingScreen.class;
    }

    /**
     * Paints the Project Y loading layer for the exact vanilla loading screens.
     *
     * @return true when the screen was handled and must not render itself
     */
    static boolean paint(GuiGraphics graphics, Screen screen) {
        if (screen == null) {
            return false;
        }
        Component detail;
        Class<?> type = screen.getClass();
        if (type == GenericDirtMessageScreen.class) {
            detail = screen.getTitle();
        } else if (type == ProgressScreen.class) {
            detail = screen.getTitle();
        } else if (type == ReceivingLevelScreen.class) {
            detail = Component.translatable(TERRAIN_DETAIL_KEY);
        } else if (type == LevelLoadingScreen.class) {
            // Vanilla normally schedules this in render(). Keep its narration,
            // but never queue its percentage glyphs or chunk-map geometry.
            if (narratedScreen.get() != screen) {
                narratedScreen = new WeakReference<>(screen);
                lastChunkNarration = 0;
            }
            long now = Util.getMillis();
            if (now - lastChunkNarration > 2000L) {
                lastChunkNarration = now;
                screen.triggerImmediateNarration(true);
            }
            detail = Component.translatable(TERRAIN_DETAIL_KEY);
        } else {
            return false;
        }

        paintLayer(graphics, screen, detail);
        return true;
    }

    private static void paintLayer(GuiGraphics graphics, Screen screen, Component detail) {
        int width = screen.width;
        int height = screen.height;
        if (width <= 0 || height <= 0) {
            return;
        }

        ProjectYVanillaBackdrop.paint(graphics, width, height, true);

        Font font = Minecraft.getInstance().font;
        int centerX = width / 2;
        int centerY = height / 2;
        drawRotor(graphics, centerX, centerY - 22, 1.0F);
        drawCentered(graphics, font, detail, centerX, centerY + 30,
                ProjectYMenuArt.MUTED, 10);
    }

    /**
     * The same glass disc, moving arc and rotating radiation trefoil used by
     * the Forge early screen. World loading has no reliable percentage.
     * Menu screens reuse it at their own {@code scale} for in-panel waits.
     */
    static void drawRotor(GuiGraphics graphics, int centerX, int centerY, float scale) {
        ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
        long time = Util.getMillis();
        float seconds = (time % ROTOR_PERIOD_MS) / 1000.0F;
        modern.setColor(0xE6101518);
        modern.fillCircle(centerX, centerY, 26 * scale);
        arc(modern, centerX, centerY, 24.5F * scale, 0, Math.PI * 2, 2.5F * scale, 0xFF49504D);
        arc(modern, centerX, centerY, 24.5F * scale, (time / 1000.0 * 1.5) % (Math.PI * 2),
                Math.PI * 2 * 0.24, 2.5F * scale, ROTOR_COLOR);
        double spin = seconds / 6.0 * Math.PI * 2 - Math.PI / 2;
        for (int blade = 0; blade < 3; blade++) {
            double start = spin + blade * Math.PI * 2 / 3;
            for (int step = 0; step < 32; step++) {
                double angle = start + Math.PI / 3 * step / 31.0;
                float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
                FieldHudArt.line(modern, centerX + cos * 6 * scale, centerY + sin * 6 * scale,
                        centerX + cos * 17 * scale, centerY + sin * 17 * scale, 0.7F * scale, ROTOR_COLOR);
            }
        }
        modern.setColor(ROTOR_COLOR);
        modern.fillCircle(centerX, centerY, 3 * scale);
    }

    private static void arc(ExtendedGuiGraphics modern, float x, float y, float radius,
                            double start, double sweep, float thickness, int color) {
        int segments = Math.max(1, (int) Math.ceil(sweep * 16));
        for (int i = 0; i < segments; i++) {
            double a = start + sweep * i / segments - Math.PI / 2;
            double b = start + sweep * (i + 1) / segments - Math.PI / 2;
            FieldHudArt.line(modern, x + (float) Math.cos(a) * radius, y + (float) Math.sin(a) * radius,
                    x + (float) Math.cos(b) * radius, y + (float) Math.sin(b) * radius, thickness, color);
        }
    }

    /** Draws a component centred on {@code centerX} at a Project Y label size. */
    private static void drawCentered(GuiGraphics graphics, Font font, Component text,
                                     int centerX, int top, int color, int size) {
        float scale = size / 9.0F;
        int textWidth = Math.round(font.width(text) * scale);
        graphics.pose().pushPose();
        graphics.pose().translate(centerX - textWidth / 2.0F, top, 0.0F);
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, text, 0, 0, color, false);
        graphics.pose().popPose();
    }
}
