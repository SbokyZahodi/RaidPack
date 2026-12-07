package com.example.examplemod.client;

import icyllis.modernui.mc.ExtendedGuiGraphics;

/** Shared antialiased title/pause navigation symbols on a 24-unit grid. */
final class PauseMenuGlyphs {
    enum Icon { ZONE, PLAY, SETTINGS, NETWORK, MODS, EXIT, CHEVRON }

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
                case ZONE -> {
                    ui.setColor(color);
                    ui.strokeCircle(12, 12, 1.9F);
                    for (int blade = 0; blade < 3; blade++) {
                        drawRadiationBlade(ui, 12, 12, 4.2F, 9.8F,
                                180.0F + blade * 120.0F, 60.0F, color);
                    }
                }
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
                case MODS -> {
                    // A module: three visible faces, with the same thin contour as the gear.
                    line(ui, 12, 2, 22, 7, color);
                    line(ui, 22, 7, 22, 17, color);
                    line(ui, 22, 17, 12, 22, color);
                    line(ui, 12, 22, 2, 17, color);
                    line(ui, 2, 17, 2, 7, color);
                    line(ui, 2, 7, 12, 2, color);
                    line(ui, 2, 7, 12, 12, color);
                    line(ui, 12, 12, 22, 7, color);
                    line(ui, 12, 12, 12, 22, color);
                }
                case EXIT -> {
                    // Door frame on the left and an arrow leaving the doorway.
                    line(ui, 9, 3, 3, 3, color);
                    line(ui, 3, 3, 3, 21, color);
                    line(ui, 3, 21, 9, 21, color);
                    line(ui, 7, 12, 20, 12, color);
                    line(ui, 15, 7, 20, 12, color);
                    line(ui, 20, 12, 15, 17, color);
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

    private static void drawRadiationBlade(ExtendedGuiGraphics ui, float cx, float cy,
                                           float innerRadius, float outerRadius,
                                           float startDeg, float sweepDeg, int color) {
        double startRad = Math.toRadians(startDeg);
        double endRad = Math.toRadians(startDeg + sweepDeg);
        float inStartX = cx + innerRadius * (float) Math.cos(startRad);
        float inStartY = cy + innerRadius * (float) Math.sin(startRad);
        float outStartX = cx + outerRadius * (float) Math.cos(startRad);
        float outStartY = cy + outerRadius * (float) Math.sin(startRad);
        float outEndX = cx + outerRadius * (float) Math.cos(endRad);
        float outEndY = cy + outerRadius * (float) Math.sin(endRad);
        float inEndX = cx + innerRadius * (float) Math.cos(endRad);
        float inEndY = cy + innerRadius * (float) Math.sin(endRad);

        line(ui, inStartX, inStartY, outStartX, outStartY, color);
        arc(ui, cx, cy, outerRadius, startDeg, startDeg + sweepDeg, 12, color);
        line(ui, outEndX, outEndY, inEndX, inEndY, color);
        arc(ui, cx, cy, innerRadius, startDeg + sweepDeg, startDeg, 8, color);
    }

    private static void arc(ExtendedGuiGraphics ui, float cx, float cy, float radius,
                            float startDeg, float endDeg, int steps, int color) {
        double start = Math.toRadians(startDeg);
        double sweep = Math.toRadians(endDeg - startDeg);
        float prevX = cx + radius * (float) Math.cos(start);
        float prevY = cy + radius * (float) Math.sin(start);
        for (int step = 1; step <= steps; step++) {
            double angle = start + sweep * step / steps;
            float x = cx + radius * (float) Math.cos(angle);
            float y = cy + radius * (float) Math.sin(angle);
            line(ui, prevX, prevY, x, y, color);
            prevX = x;
            prevY = y;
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
