package com.raidpack.client;

import icyllis.modernui.mc.ExtendedGuiGraphics;
import org.joml.Quaternionf;

/** Small vector symbols and fine instrument rules, rendered entirely through Modern UI. */
public final class FieldHudArt {
    public static final int TEXT = 0xFFF1EEE5;
    public static final int MUTED = 0xFFBAB8AD;
    public static final int DIM = 0xFF85857D;
    public static final int AMBER = 0xFFE6B466;
    public static final int TRACK = 0x80484947;
    public static final int RULE = 0x706E706A;
    public static final int GLASS = 0x880E1112;
    private static final float ICON_STROKE = 1.0F;
    // Used immediately by PoseStack; no quaternion is retained by Modern UI.
    private static final Quaternionf LINE_ROTATION = new Quaternionf();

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
        meterTrack(ui, left, top, width, height);
        meterFill(ui, left, top, width, height, ratio, color);
    }

    public static void meter(ExtendedGuiGraphics ui, float left, float top, float width,
                             float height, float ratio, int color, float alpha) {
        if (alpha >= 0.999F) {
            meter(ui, left, top, width, height, ratio, color);
            return;
        }
        ui.setColor(GlassTheme.withAlpha(TRACK, alpha));
        ui.fillRoundRect(left, top, left + width, top + height, 0.3F);
        meterFill(ui, left, top, width, height, ratio, GlassTheme.withAlpha(color, alpha));
    }

    /** The constant track rect; callers may cache it while the fill stays live. */
    public static void meterTrack(ExtendedGuiGraphics ui, float left, float top, float width, float height) {
        ui.setColor(TRACK);
        ui.fillRoundRect(left, top, left + width, top + height, 0.3F);
    }

    public static void meterFill(ExtendedGuiGraphics ui, float left, float top, float width,
                                 float height, float ratio, int color) {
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

    /** Fork and spoon: a food readout, with rounded, antialiased strokes. */
    public static void hunger(ExtendedGuiGraphics ui, float x, float y, int color) {
        ui.setColor(color);
        line(ui, x + 1, y + 1, x + 1, y + 4.5F, ICON_STROKE, color);
        line(ui, x + 3, y + 1, x + 3, y + 12, ICON_STROKE, color);
        line(ui, x + 5, y + 1, x + 5, y + 4.5F, ICON_STROKE, color);
        line(ui, x + 1, y + 4.5F, x + 5, y + 4.5F, ICON_STROKE, color);
        ui.fillRoundRect(x + 8, y + 0.5F, x + 12, y + 6.5F, 2);
        line(ui, x + 10, y + 6, x + 10, y + 12, ICON_STROKE, color);
    }
}
