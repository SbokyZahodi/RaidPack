package com.example.examplemod.client;

import icyllis.modernui.mc.ExtendedGuiGraphics;

/** Small antialiased pause-menu symbols on a 24-unit grid, drawn through Modern UI. */
final class PauseMenuGlyphs {
    enum Icon { PLAY, SETTINGS, NETWORK, EXIT, CHEVRON }

    private static final float[] GEAR_POINTS = {
            9, 1, 15, 1, 15.5F, 4, 18, 5.5F, 21, 5, 23, 10,
            20.5F, 12, 21, 15, 23, 17, 20, 21, 17, 20,
            15, 21, 14, 24, 9, 24, 8, 21, 5.5F, 19.5F,
            2.5F, 20, 0.5F, 15, 3, 13, 2.5F, 10, 0.5F, 8,
            3.5F, 4, 6.5F, 5, 9, 3, 9, 1
    };

    private PauseMenuGlyphs() {}

    static void draw(ExtendedGuiGraphics ui, Icon icon, float x, float y, float size, int color) {
        ui.pose().pushPose();
        float previousStroke = ui.getStrokeWidth();
        try {
            ui.pose().translate(x, y, 0);
            ui.pose().scale(size / 24, size / 24, 1);
            ui.setColor(color);
            ui.setStrokeWidth(1.25F);
            switch (icon) {
                case PLAY -> {
                    // Thin contiguous Modern UI strips make a filled triangle;
                    // no font-dependent play glyph or raster asset is required.
                    for (int row = 0; row < 20; row++) {
                        float top = 2 + row;
                        float edge = 6 + (1 - Math.abs((row + 0.5F) - 10) / 10) * 16;
                        ui.fillRoundRect(6, top, edge, top + 1, 0);
                    }
                }
                case SETTINGS -> {
                    for (int i = 2; i < GEAR_POINTS.length; i += 2) {
                        line(ui, GEAR_POINTS[i - 2], GEAR_POINTS[i - 1],
                                GEAR_POINTS[i], GEAR_POINTS[i + 1], color);
                    }
                    ui.setColor(color);
                    ui.strokeCircle(12, 12, 4.5F);
                }
                case NETWORK -> {
                    person(ui, 12, 4, color);
                    person(ui, 4, 17, color);
                    person(ui, 20, 17, color);
                    line(ui, 8, 12, 6, 14, color);
                    line(ui, 16, 12, 18, 14, color);
                    line(ui, 9, 22, 15, 22, color);
                }
                case EXIT -> {
                    line(ui, 10, 1, 21, 1, color);
                    line(ui, 21, 1, 21, 23, color);
                    line(ui, 21, 23, 10, 23, color);
                    line(ui, 10, 1, 10, 6, color);
                    line(ui, 10, 18, 10, 23, color);
                    line(ui, 1, 12, 16, 12, color);
                    line(ui, 11, 7, 16, 12, color);
                    line(ui, 16, 12, 11, 17, color);
                }
                case CHEVRON -> {
                    line(ui, 9, 4, 17, 12, color);
                    line(ui, 17, 12, 9, 20, color);
                }
            }
        } finally {
            ui.setStrokeWidth(previousStroke);
            ui.pose().popPose();
        }
    }

    private static void person(ExtendedGuiGraphics ui, float x, float y, int color) {
        ui.setColor(color);
        ui.strokeCircle(x, y, 2);
        ui.strokeRoundRect(x - 3, y + 3, x + 3, y + 7, 2);
    }

    private static void line(ExtendedGuiGraphics ui, float x1, float y1,
                             float x2, float y2, int color) {
        FieldHudArt.line(ui, x1, y1, x2, y2, 1.25F, color);
    }
}
