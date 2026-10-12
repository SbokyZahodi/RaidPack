package com.example.examplemod.client;

import icyllis.modernui.mc.ExtendedGuiGraphics;
import org.joml.Quaternionf;

/** Small vector symbols and fine instrument rules, rendered entirely through Modern UI. */
public final class FieldHudArt {
    public static final int TEXT = 0xFFF1EEE5;
    public static final int MUTED = 0xFFBAB8AD;
    public static final int DIM = 0xFF85857D;
    public static final int AMBER = 0xFFE6B466;
    public static final int ARMOR = 0xFF8EA8B0;
    public static final int TRACK = 0x80484947;
    public static final int RULE = 0x706E706A;
    public static final int GLASS = 0x880E1112;
    private static final float ICON_STROKE = 1.0F;
    // Used immediately by PoseStack; no quaternion is retained by Modern UI.
    private static final Quaternionf LINE_ROTATION = new Quaternionf();
    private static final float[][] VEST_POINTS = {{1, 0}, {3, 0}, {3, 3}, {7, 3}, {7, 0}, {9, 0},
            {9, 4}, {10, 6}, {9, 8}, {9, 12}, {1, 12}, {1, 8}, {0, 6}, {1, 4}, {1, 0}};

    private FieldHudArt() {
    }

    public static void line(ExtendedGuiGraphics ui, float x1, float y1, float x2, float y2,
                            float thickness, int color) {
        ui.setColor(color);
        float half = thickness / 2;
        if (y1 == y2) {
            ui.fillRoundRect(Math.min(x1, x2) - half, y1 - half,
                    Math.max(x1, x2) + half, y1 + half, half);
            return;
        }
        if (x1 == x2) {
            ui.fillRoundRect(x1 - half, Math.min(y1, y2) - half,
                    x1 + half, Math.max(y1, y2) + half, half);
            return;
        }
        ui.pose().pushPose();
        try {
            ui.pose().translate(x1, y1, 0);
            ui.pose().mulPose(LINE_ROTATION.rotationZ((float) Math.atan2(y2 - y1, x2 - x1)));
            ui.fillRoundRect(-half, -half, (float) Math.hypot(x2 - x1, y2 - y1) + half, half, half);
        } finally {
            ui.pose().popPose();
        }
    }

    public static void meter(ExtendedGuiGraphics ui, float left, float top, float width,
                             float height, float ratio, int color) {
        ui.setColor(TRACK);
        ui.fillRoundRect(left, top, left + width, top + height, 0.3F);
        float fill = width * Math.max(0, Math.min(1, ratio));
        if (fill > 0) {
            ui.setColor(color);
            ui.fillRoundRect(left, top, left + fill, top + height, 0.3F);
        }
    }

    public static void medicalCross(ExtendedGuiGraphics ui, float x, float y, int color) {
        ui.setColor(color);
        ui.fillRoundRect(x + 4, y, x + 8, y + 12, 0.3F);
        ui.fillRoundRect(x, y + 4, x + 12, y + 8, 0.3F);
    }

    public static void runner(ExtendedGuiGraphics ui, float x, float y, int color) {
        ui.setColor(color);
        ui.fillCircle(x + 8.5F, y + 1.5F, 1.5F);
        // Forward lean, bent elbows and a long rear stride keep the small
        // silhouette readable as a runner instead of a cluster of short spokes.
        line(ui, x + 7, y + 4, x + 5, y + 8.5F, ICON_STROKE, color);
        line(ui, x + 7, y + 4, x + 10, y + 6.5F, ICON_STROKE, color);
        line(ui, x + 10, y + 6.5F, x + 12.5F, y + 5.5F, ICON_STROKE, color);
        line(ui, x + 7, y + 4, x + 4, y + 5, ICON_STROKE, color);
        line(ui, x + 4, y + 5, x + 2, y + 8, ICON_STROKE, color);
        line(ui, x + 5, y + 8.5F, x + 8.5F, y + 10, ICON_STROKE, color);
        line(ui, x + 8.5F, y + 10, x + 7.5F, y + 13, ICON_STROKE, color);
        line(ui, x + 5, y + 8.5F, x + 3, y + 11.5F, ICON_STROKE, color);
        line(ui, x + 3, y + 11.5F, x, y + 11.5F, ICON_STROKE, color);
    }

    public static void vest(ExtendedGuiGraphics ui, float x, float y, int color) {
        for (int i = 1; i < VEST_POINTS.length; i++) {
            line(ui, x + VEST_POINTS[i - 1][0], y + VEST_POINTS[i - 1][1],
                    x + VEST_POINTS[i][0], y + VEST_POINTS[i][1], ICON_STROKE, color);
        }
        // Chest plate and waist seam distinguish body armor from a shirt.
        ui.setColor(color);
        ui.setStrokeWidth(0.7F);
        ui.strokeRoundRect(x + 3, y + 5, x + 7, y + 8.5F, 0.5F);
        ui.setStrokeWidth(1);
        line(ui, x + 2, y + 10, x + 8, y + 10, 0.7F, color);
    }
}
