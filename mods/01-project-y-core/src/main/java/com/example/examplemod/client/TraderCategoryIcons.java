package com.example.examplemod.client;

import com.example.examplemod.trade.ProjectYTradeCatalog;
import com.mojang.math.Axis;
import icyllis.modernui.mc.ExtendedGuiGraphics;

/** Category pictograms drawn on a common 24-unit grid. */
final class TraderCategoryIcons {
    private TraderCategoryIcons() { }

    static void draw(ExtendedGuiGraphics ui, ProjectYTradeCatalog.Category category,
                     float x, float y, float size, int color) {
        ui.pose().pushPose();
        ui.pose().translate(x, y, 0);
        ui.pose().scale(size / 24.0F, size / 24.0F, 1);
        ui.setColor(color);
        ui.setStrokeWidth(1.5F);
        try {
            switch (category) {
                case WEAPONS -> {
                    path(ui, 2, 8, 6, 8, 8, 6, 16, 6, 17, 8, 22, 8, 22, 10,
                            16, 10, 15, 12, 13, 12, 12, 18, 9, 18, 10, 12,
                            7, 12, 5, 16, 2, 16, 4, 11, 2, 11, 2, 8);
                    line(ui, 8, 8, 15, 8);
                }
                case ARMOR -> {
                    path(ui, 7, 3, 10, 5, 14, 5, 17, 3, 21, 6, 19, 10,
                            18, 10, 18, 21, 6, 21, 6, 10, 5, 10, 3, 6, 7, 3);
                    path(ui, 9, 9, 15, 9, 15, 16, 12, 18, 9, 16, 9, 9);
                }
                case CONSUMABLES -> {
                    path(ui, 5, 7, 19, 7, 21, 9, 21, 19, 19, 21, 5, 21,
                            3, 19, 3, 9, 5, 7);
                    path(ui, 8, 7, 8, 4, 16, 4, 16, 7);
                    path(ui, 11, 10, 13, 10, 13, 13, 16, 13, 16, 15,
                            13, 15, 13, 18, 11, 18, 11, 15, 8, 15, 8, 13, 11, 13, 11, 10);
                }
                case FURNITURE -> {
                    path(ui, 5, 12, 5, 4, 16, 4, 18, 6, 18, 12);
                    path(ui, 3, 12, 19, 12, 21, 14, 19, 16, 3, 16, 3, 12);
                    line(ui, 5, 16, 5, 21);
                    line(ui, 18, 16, 18, 21);
                }
                case DEVICES -> {
                    path(ui, 7, 4, 17, 4, 19, 6, 19, 19, 17, 21, 7, 21,
                            5, 19, 5, 6, 7, 4);
                    path(ui, 8, 7, 16, 7, 16, 12, 8, 12, 8, 7);
                    line(ui, 8, 16, 11, 16);
                    line(ui, 13, 16, 16, 16);
                    line(ui, 15, 4, 17, 1);
                }
            }
        } finally {
            ui.setStrokeWidth(1.0F);
            ui.pose().popPose();
        }
    }

    static void drawClose(ExtendedGuiGraphics ui, float x, float y, float size, int color) {
        ui.pose().pushPose();
        ui.pose().translate(x, y, 0);
        ui.pose().scale(size / 24.0F, size / 24.0F, 1);
        ui.setColor(color);
        line(ui, 5, 5, 19, 19);
        line(ui, 19, 5, 5, 19);
        ui.pose().popPose();
    }

    private static void path(ExtendedGuiGraphics ui, float... points) {
        for (int i = 2; i < points.length; i += 2) {
            line(ui, points[i - 2], points[i - 1], points[i], points[i + 1]);
        }
    }

    private static void line(ExtendedGuiGraphics ui, float x1, float y1, float x2, float y2) {
        float length = (float) Math.hypot(x2 - x1, y2 - y1);
        ui.pose().pushPose();
        ui.pose().translate(x1, y1, 0);
        ui.pose().mulPose(Axis.ZP.rotation((float) Math.atan2(y2 - y1, x2 - x1)));
        ui.fillRoundRect(-0.75F, -0.75F, length + 0.75F, 0.75F, 0.75F);
        ui.pose().popPose();
    }
}
