package com.example.examplemod.client;

import com.mojang.math.Axis;
import icyllis.modernui.mc.ExtendedGuiGraphics;

/** Monochrome, antialiased field-terminal symbols on a shared 16-unit grid. */
final class PdaGlyphs {
    enum Icon {
        MAP, JOURNAL, CONTACT, HISTORY, ARROW, CHECK, TRASH, INFO,
        COIN, CRATE, TOOL, COMPASS, SCOUT, FOG, ACTIVITY, SIGNAL,
        WEAPON, ARMOR, MEDICAL, FURNITURE
    }

    private PdaGlyphs() {
    }

    static void draw(ExtendedGuiGraphics ui, Icon icon, float x, float y, float size, int color) {
        ui.pose().pushPose();
        ui.pose().translate(x, y, 0);
        ui.pose().scale(size / 16, size / 16, 1);
        ui.setColor(color);
        ui.setStrokeWidth(1.15F);
        try {
            switch (icon) {
                case MAP -> {
                    path(ui, 1, 3, 5, 1, 11, 3, 15, 1, 15, 13, 11, 15, 5, 13, 1, 15, 1, 3);
                    line(ui, 5, 1, 5, 13);
                    line(ui, 11, 3, 11, 15);
                }
                case JOURNAL, HISTORY -> {
                    ui.strokeRoundRect(3, 1, 13, 15, 1.5F);
                    line(ui, 6, 5, 10, 5);
                    line(ui, 6, 8, 10, 8);
                    line(ui, 6, 11, icon == Icon.HISTORY ? 8 : 10, 11);
                    if (icon == Icon.JOURNAL) {
                        line(ui, 1, 4, 4, 4);
                        line(ui, 1, 8, 4, 8);
                        line(ui, 1, 12, 4, 12);
                    }
                }
                case CONTACT -> {
                    ui.strokeCircle(8, 4.5F, 3);
                    path(ui, 2, 15, 2, 12, 5, 9, 11, 9, 14, 12, 14, 15);
                }
                case ARROW -> {
                    line(ui, 1, 8, 15, 8);
                    path(ui, 10, 3, 15, 8, 10, 13);
                }
                case CHECK -> path(ui, 2, 8, 6, 12, 14, 4);
                case TRASH -> {
                    path(ui, 4, 5, 5, 15, 11, 15, 12, 5);
                    line(ui, 2, 3, 14, 3);
                    path(ui, 6, 3, 6, 1, 10, 1, 10, 3);
                    line(ui, 7, 7, 7, 12);
                    line(ui, 9, 7, 9, 12);
                }
                case INFO -> {
                    ui.strokeCircle(8, 8, 6.5F);
                    ui.fillCircle(8, 4.5F, 0.75F);
                    line(ui, 8, 7, 8, 12);
                }
                case COIN -> {
                    ui.strokeCircle(8, 8, 6.5F);
                    path(ui, 6, 12, 6, 4, 9, 4, 11, 6, 9, 8, 6, 8);
                    line(ui, 4, 10, 9, 10);
                }
                case CRATE -> {
                    path(ui, 1, 4, 8, 1, 15, 4, 15, 12, 8, 15, 1, 12, 1, 4, 8, 7, 15, 4);
                    line(ui, 8, 7, 8, 15);
                    path(ui, 5, 2.3F, 12, 5.3F, 12, 8);
                }
                case TOOL -> {
                    path(ui, 10, 1, 10, 5, 13, 5, 15, 3, 15, 7, 12, 9,
                            9, 8, 4, 14, 1, 11, 7, 6, 7, 3, 10, 1);
                }
                case COMPASS -> {
                    ui.strokeCircle(8, 8, 6.5F);
                    path(ui, 5, 11, 7, 6, 11, 5, 9, 10, 5, 11);
                }
                case SCOUT -> {
                    path(ui, 1, 9, 4, 4, 7, 4, 7, 12, 1, 12, 1, 9);
                    path(ui, 9, 4, 12, 4, 15, 9, 15, 12, 9, 12, 9, 4);
                    line(ui, 7, 7, 9, 7);
                }
                case FOG -> {
                    line(ui, 2, 4, 11, 4);
                    line(ui, 5, 8, 15, 8);
                    line(ui, 1, 12, 12, 12);
                }
                case ACTIVITY -> path(ui, 1, 8, 4, 8, 6, 2, 9, 14, 12, 8, 15, 8);
                case SIGNAL -> {
                    line(ui, 2, 12, 2, 14);
                    line(ui, 6, 9, 6, 14);
                    line(ui, 10, 6, 10, 14);
                    line(ui, 14, 2, 14, 14);
                }
                case WEAPON -> {
                    path(ui, 1, 6, 4, 6, 4, 4, 12, 4, 12, 5, 15, 5, 15, 7,
                            10, 7, 9, 12, 6, 12, 7, 7, 4, 7, 1, 9, 1, 6);
                    path(ui, 10, 7, 12, 7, 12, 10, 10, 10);
                }
                case ARMOR -> {
                    path(ui, 5, 1, 6, 3, 10, 3, 11, 1, 14, 3, 12, 7,
                            12, 14, 4, 14, 4, 7, 2, 3, 5, 1);
                    ui.strokeRoundRect(6, 6, 10, 11, 0.8F);
                }
                case MEDICAL -> {
                    ui.strokeRoundRect(2, 4, 14, 14, 1.5F);
                    path(ui, 5, 4, 5, 1, 11, 1, 11, 4);
                    line(ui, 8, 7, 8, 11);
                    line(ui, 6, 9, 10, 9);
                }
                case FURNITURE -> {
                    ui.strokeRoundRect(3, 1, 13, 8, 1);
                    path(ui, 1, 6, 1, 12, 15, 12, 15, 6);
                    line(ui, 3, 9, 13, 9);
                    line(ui, 3, 12, 3, 15);
                    line(ui, 13, 12, 13, 15);
                }
            }
        } finally {
            ui.setStrokeWidth(1.0F);
            ui.pose().popPose();
        }
    }

    private static void path(ExtendedGuiGraphics ui, float... points) {
        for (int i = 2; i < points.length; i += 2) {
            line(ui, points[i - 2], points[i - 1], points[i], points[i + 1]);
        }
    }

    /** Rotated rounded strokes keep diagonals as smooth as circles and outlines. */
    private static void line(ExtendedGuiGraphics ui, float x1, float y1, float x2, float y2) {
        float length = (float) Math.hypot(x2 - x1, y2 - y1);
        ui.pose().pushPose();
        ui.pose().translate(x1, y1, 0);
        ui.pose().mulPose(Axis.ZP.rotation((float) Math.atan2(y2 - y1, x2 - x1)));
        ui.fillRoundRect(-0.575F, -0.575F, length + 0.575F, 0.575F, 0.575F);
        ui.pose().popPose();
    }
}
