package com.example.examplemod.client;

import icyllis.modernui.mc.ExtendedGuiGraphics;

/** Signal flare and smoke, drawn with the same antialiased strokes as the field HUD. */
final class ExtractionFlareGlyph {
    private static final float STROKE = 1.5F;

    private ExtractionFlareGlyph() {
    }

    static void draw(ExtendedGuiGraphics ui, float x, float y, float size, int color) {
        ui.pose().pushPose();
        ui.pose().translate(x, y, 0);
        ui.pose().scale(size / 32.0F, size / 32.0F, 1);
        try {
            // The canister, angled toward the smoke rather than resembling a match.
            path(ui, color, 2.5F, 26.5F, 5.3F, 29.3F, 13.4F, 21.2F,
                    10.6F, 18.4F, 2.5F, 26.5F);
            path(ui, color, 4.6F, 24.4F, 7.4F, 27.2F);

            // Flame at the lit end of the canister.
            curve(ui, color, 10.8F, 18.4F, 10.7F, 16.0F, 13.5F, 15.3F, 13.2F, 12.9F);
            curve(ui, color, 13.2F, 12.9F, 15.6F, 14.2F, 16.5F, 15.8F, 15.7F, 17.3F);
            curve(ui, color, 15.7F, 17.3F, 17.0F, 16.8F, 17.5F, 15.7F, 17.8F, 15.1F);
            curve(ui, color, 17.8F, 15.1F, 18.5F, 18.3F, 16.2F, 20.4F, 13.4F, 21.2F);

            // Large lobed smoke plume is the defining silhouette of the chosen icon.
            curve(ui, color, 13.2F, 13.9F, 11.5F, 12.5F, 12.0F, 10.0F, 14.1F, 9.4F);
            curve(ui, color, 14.1F, 9.4F, 13.9F, 6.6F, 16.2F, 5.4F, 18.3F, 6.2F);
            curve(ui, color, 18.3F, 6.2F, 19.0F, 3.6F, 21.3F, 2.7F, 23.3F, 3.7F);
            curve(ui, color, 23.3F, 3.7F, 25.4F, 0.8F, 29.4F, 2.2F, 29.2F, 5.4F);
            curve(ui, color, 29.2F, 5.4F, 31.5F, 6.8F, 30.9F, 9.7F, 28.4F, 10.2F);
            curve(ui, color, 28.4F, 10.2F, 27.5F, 12.4F, 25.0F, 12.8F, 23.3F, 11.8F);
            curve(ui, color, 23.3F, 11.8F, 21.8F, 13.5F, 19.3F, 13.4F, 17.5F, 12.2F);
        } finally {
            ui.pose().popPose();
        }
    }

    private static void path(ExtendedGuiGraphics ui, int color, float... points) {
        for (int i = 2; i < points.length; i += 2) {
            FieldHudArt.line(ui, points[i - 2], points[i - 1], points[i], points[i + 1], STROKE, color);
        }
    }

    /** Short cubic segments retain smooth curves at any HUD scale. */
    private static void curve(ExtendedGuiGraphics ui, int color,
                              float x0, float y0, float x1, float y1,
                              float x2, float y2, float x3, float y3) {
        float previousX = x0;
        float previousY = y0;
        for (int step = 1; step <= 8; step++) {
            float t = step / 8.0F;
            float inverse = 1 - t;
            float x = inverse * inverse * inverse * x0 + 3 * inverse * inverse * t * x1
                    + 3 * inverse * t * t * x2 + t * t * t * x3;
            float y = inverse * inverse * inverse * y0 + 3 * inverse * inverse * t * y1
                    + 3 * inverse * t * t * y2 + t * t * t * y3;
            FieldHudArt.line(ui, previousX, previousY, x, y, STROKE, color);
            previousX = x;
            previousY = y;
        }
    }
}
