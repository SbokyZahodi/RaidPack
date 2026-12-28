package com.raidpack.client;

import com.mojang.math.Axis;
import icyllis.modernui.mc.ExtendedGuiGraphics;

/** Monochrome, antialiased field-terminal symbols on a shared 16-unit grid. */
public final class PdaGlyphs {
    public enum Icon {
        MAP, JOURNAL, CONTACT, HISTORY, ARROW, CHECK, TRASH, INFO,
        COIN, CRATE, TOOL, COMPASS, SCOUT, FOG, ACTIVITY, SIGNAL,
        WEAPON, ARMOR, MEDICAL, FURNITURE, RANK, ALL_ITEMS, AMMUNITION,
        TARGET, RADIO, CRYSTAL, CLAWS, HOODED, REFRESH, NOTES,
        NAVIGATION, EVACUATION, CALENDAR, CLOCK, GAS_MASK, EAGLE, ATOM,
        PARACHUTE, WAVEFORM, RIFT, RADIATION, PERIMETER, HAZARD,
        LOCK, CHEVRON_RIGHT, CHEVRON_DOWN, CHEVRON_UP, SORT, NO_SIGNAL
    }

    private PdaGlyphs() {
    }

    public static void draw(ExtendedGuiGraphics ui, Icon icon, float x, float y, float size, int color) {
        ui.pose().pushPose();
        ui.pose().translate(x, y, 0);
        ui.pose().scale(size / 16, size / 16, 1);
        ui.setColor(color);
        ui.setStrokeWidth(1.15F);
        try {
            switch (icon) {
                case PARACHUTE -> {
                    arc(ui, 8, 7, 6.5F, 180, 360, 0.575F);
                    path(ui, 1.5F, 7, 14.5F, 7, 10.5F, 11);
                    line(ui, 1.5F, 7, 5.5F, 11);
                    ui.strokeRoundRect(5, 11, 11, 15, 0.7F);
                }
                case WAVEFORM -> {
                    line(ui, 2, 6.5F, 2, 9.5F);
                    line(ui, 5, 4, 5, 12);
                    line(ui, 8, 1, 8, 15);
                    line(ui, 11, 5, 11, 11);
                    line(ui, 14, 6.5F, 14, 9.5F);
                }
                case RIFT -> {
                    arc(ui, 8, 8, 6.5F, 167, 432, 0.575F);
                    arc(ui, 8.5F, 7.5F, 3.8F, -48, 235, 0.575F);
                    ui.fillCircle(8.5F, 7.5F, 1.0F);
                }
                case RADIATION -> {
                    for (int angle = 0; angle < 360; angle += 120) {
                        for (float radius = 4; radius <= 6.5F; radius += 1.25F) {
                            arc(ui, 8, 8, radius, angle - 115, angle - 65, 0.72F);
                        }
                    }
                    ui.fillCircle(8, 8, 1.5F);
                }
                case PERIMETER -> {
                    // Guarded sector emblem: shield silhouette with a warning mark.
                    path(ui, 8, 1.5F, 13.5F, 3.6F, 13.5F, 7.8F, 11.4F, 12.2F, 8, 14.5F,
                            4.6F, 12.2F, 2.5F, 7.8F, 2.5F, 3.6F, 8, 1.5F);
                    line(ui, 8, 5, 8, 8.8F);
                    ui.fillCircle(8, 11.2F, 0.75F);
                }
                case HAZARD -> {
                    path(ui, 8, 1, 15, 8, 8, 15, 1, 8, 8, 1);
                    line(ui, 8, 5, 8, 8.5F);
                    ui.fillCircle(8, 11, 0.7F);
                }
                case GAS_MASK -> {
                    // Smooth full-face shell with two lens ports and a chin filter canister.
                    ui.setStrokeWidth(0.95F);
                    spline(ui, true, 0.475F,
                            8, 0.9F, 11.5F, 1.1F, 13.5F, 2.9F, 14, 5.7F, 13.5F, 8.4F,
                            11.8F, 10.2F, 9.9F, 10.8F, 8, 11, 6.1F, 10.8F, 4.2F, 10.2F,
                            2.5F, 8.4F, 2, 5.7F, 2.5F, 2.9F, 4.5F, 1.1F);
                    ui.strokeCircle(5, 5, 1.8F);
                    ui.strokeCircle(11, 5, 1.8F);
                    ui.strokeCircle(8, 12.1F, 1.5F);
                    ui.strokeCircle(8, 12.1F, 0.62F);
                }
                case EAGLE -> {
                    // Open wings and a hooked beak distinguish the eagle from a chevron.
                    path(ui, 6.5F, 6, 6.5F, 2, 9, 1.5F, 11, 3.5F, 9, 3.5F, 9.5F, 6);
                    path(ui, 6.5F, 6, 1, 3, 2, 8, 5.5F, 10, 6.5F, 12,
                            5, 14.5F, 8, 13.5F, 11, 14.5F, 9.5F, 12,
                            10.5F, 10, 14, 8, 15, 3, 9.5F, 6);
                    path(ui, 2, 6, 5, 8, 6, 8);
                    path(ui, 14, 6, 11, 8, 10, 8);
                }
                case ATOM -> {
                    for (int orbit = 0; orbit < 3; orbit++) {
                        ellipse(ui, 6.8F, 2.6F, orbit * (float) Math.PI / 3);
                    }
                    ui.fillCircle(8, 8, 1.1F);
                }
                case CALENDAR -> {
                    ui.strokeRoundRect(1, 3, 15, 15, 1);
                    line(ui, 1, 6, 15, 6);
                    line(ui, 5, 1, 5, 4);
                    line(ui, 11, 1, 11, 4);
                }
                case CLOCK -> {
                    ui.strokeCircle(8, 8, 6.5F);
                    path(ui, 8, 3, 8, 8, 11, 10);
                }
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
                case REFRESH -> {
                    path(ui, 2, 7, 2, 4, 5, 1, 11, 1, 14, 4);
                    path(ui, 10, 4, 14, 4, 14, 0);
                    path(ui, 14, 9, 14, 12, 11, 15, 5, 15, 2, 12);
                    path(ui, 6, 12, 2, 12, 2, 16);
                }
                case CONTACT -> {
                    ui.strokeCircle(8, 4.5F, 3);
                    path(ui, 2, 15, 2, 12, 5, 9, 11, 9, 14, 12, 14, 15);
                }
                case ARROW -> {
                    line(ui, 1, 8, 15, 8);
                    path(ui, 10, 3, 15, 8, 10, 13);
                }
                case NAVIGATION -> {
                    // North-facing navigation pointer, with a cut-in tail rather than an action arrow.
                    path(ui, 8, 1, 14, 14, 8, 11, 2, 14, 8, 1);
                    line(ui, 8, 4, 8, 8);
                }
                case EVACUATION -> {
                    // Door frame and outgoing arrow stay recognizable at small map scales.
                    path(ui, 9, 4, 9, 1, 2, 1, 2, 15, 9, 15, 9, 12);
                    line(ui, 6, 8, 15, 8);
                    path(ui, 12, 5, 15, 8, 12, 11);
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
                    // Front-view binoculars with round objective lenses, matching the
                    // territory marker on the quest map. Flat barrels read as lungs in
                    // the 18 px HUD slot, so the two round lenses carry the silhouette.
                    ui.setStrokeWidth(0.9F);
                    ui.strokeCircle(4.35F, 10.4F, 3.1F);
                    ui.strokeCircle(11.65F, 10.4F, 3.1F);
                    arc(ui, 6.35F, 5.65F, 1.05F, 180, 360, 0.45F);
                    arc(ui, 9.65F, 5.65F, 1.05F, 180, 360, 0.45F);
                    line(ui, 5.3F, 5.65F, 2.87F, 7.68F, 0.45F);
                    line(ui, 10.7F, 5.65F, 13.13F, 7.68F, 0.45F);
                    line(ui, 7.35F, 5.95F, 8.65F, 5.95F, 0.45F);
                    line(ui, 8.0F, 5.95F, 8.0F, 8.15F, 0.45F);
                    line(ui, 6.7F, 8.15F, 9.3F, 8.15F, 0.45F);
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
                case ALL_ITEMS -> {
                    ui.strokeRoundRect(2, 2, 6.5F, 6.5F, 0.8F);
                    ui.strokeRoundRect(9.5F, 2, 14, 6.5F, 0.8F);
                    ui.strokeRoundRect(2, 9.5F, 6.5F, 14, 0.8F);
                    ui.strokeRoundRect(9.5F, 9.5F, 14, 14, 0.8F);
                }
                case AMMUNITION -> {
                    path(ui, 5, 14, 5, 5, 6, 2.5F, 8, 1, 10, 2.5F, 11, 5, 11, 14, 5, 14);
                    line(ui, 5, 11.5F, 11, 11.5F);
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
                case RANK -> {
                    path(ui, 8, 1, 13, 4, 13, 12, 8, 15, 3, 12, 3, 4, 8, 1);
                    path(ui, 5, 9, 8, 6, 11, 9);
                }
                case TARGET -> {
                    ui.strokeCircle(8, 8, 5.6F);
                    line(ui, 8, 0.9F, 8, 4);
                    line(ui, 8, 12, 8, 15.1F);
                    line(ui, 0.9F, 8, 4, 8);
                    line(ui, 12, 8, 15.1F, 8);
                    ui.fillCircle(8, 8, 1.1F);
                }
                case RADIO -> {
                    ui.strokeRoundRect(4.5F, 5.5F, 11.5F, 14.5F, 1.2F);
                    line(ui, 10.5F, 5.5F, 10.5F, 1.5F);
                    ui.strokeRoundRect(6.5F, 7, 9.5F, 10, 0.5F);
                    line(ui, 6.5F, 11.5F, 9.5F, 11.5F);
                    line(ui, 6.5F, 13, 9.5F, 13);
                }
                case CRYSTAL -> {
                    path(ui, 5.5F, 3, 10.5F, 3, 13.5F, 7, 8, 14.5F, 2.5F, 7, 5.5F, 3);
                    line(ui, 2.5F, 7, 13.5F, 7);
                    line(ui, 5.5F, 3, 5.5F, 7);
                    line(ui, 10.5F, 3, 10.5F, 7);
                }
                case CLAWS -> {
                    path(ui, 8, 2, 6.5F, 7.5F, 5, 13.5F);
                    path(ui, 11.5F, 2, 10, 7.5F, 8.5F, 13.5F);
                    path(ui, 15, 2, 13.5F, 7.5F, 12, 13.5F);
                }
                case HOODED -> {
                    path(ui, 3, 15, 3.5F, 9.5F, 6.5F, 4.5F, 8, 3, 9.5F, 4.5F, 12.5F, 9.5F, 13, 15);
                    ui.strokeCircle(8, 9.5F, 2.8F);
                    ui.fillCircle(8, 9.5F, 0.8F);
                }
                case NOTES -> {
                    path(ui, 3, 1, 10, 1, 10, 4, 13, 4, 13, 15, 3, 15, 3, 1);
                    line(ui, 5.5F, 8, 10.5F, 8);
                    line(ui, 5.5F, 11, 9F, 11);
                }
                case LOCK -> {
                    ui.strokeRoundRect(3.2F, 7.2F, 12.8F, 14.5F, 1.3F);
                    arc(ui, 8, 6.2F, 3.1F, 180, 360, 0.575F);
                    line(ui, 4.9F, 6.2F, 4.9F, 7.2F);
                    line(ui, 11.1F, 6.2F, 11.1F, 7.2F);
                    ui.fillCircle(8, 10.8F, 0.9F);
                }
                case CHEVRON_RIGHT -> path(ui, 5.5F, 3.2F, 10.5F, 8, 5.5F, 12.8F);
                case CHEVRON_DOWN -> path(ui, 3.2F, 5.5F, 8, 10.5F, 12.8F, 5.5F);
                case CHEVRON_UP -> path(ui, 3.2F, 10.5F, 8, 5.5F, 12.8F, 10.5F);
                case SORT -> {
                    line(ui, 2, 4, 14, 4);
                    line(ui, 2, 8, 11, 8);
                    line(ui, 2, 12, 7.5F, 12);
                }
                case NO_SIGNAL -> {
                    // Symmetric signal arcs with exact uniform clearance around the diagonal slash.
                    float hw = 0.46F;
                    float cx = 8.0F, cy = 12.6F;
                    ui.fillCircle(cx, cy, 0.95F);
                    arc(ui, cx, cy, 3.2F, 226.0F, 258.0F, hw);
                    arc(ui, cx, cy, 6.0F, 225.0F, 242.0F, hw);
                    arc(ui, cx, cy, 6.0F, 277.5F, 315.0F, hw);
                    arc(ui, cx, cy, 8.8F, 224.0F, 236.5F, hw);
                    arc(ui, cx, cy, 8.8F, 257.5F, 316.0F, hw);
                    line(ui, 2.2F, 2.2F, 13.8F, 13.8F, hw * 1.05F);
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

    /** Samples a partial circle with the same rounded stroke used by the glyph lines. */
    static void arc(ExtendedGuiGraphics ui, float centerX, float centerY, float radius,
                            float startDegrees, float endDegrees, float halfWidth) {
        int steps = Math.max(4, Math.round(Math.abs(endDegrees - startDegrees) / 8.0F));
        double start = Math.toRadians(startDegrees);
        double sweep = Math.toRadians(endDegrees - startDegrees);
        float previousX = centerX + radius * (float) Math.cos(start);
        float previousY = centerY + radius * (float) Math.sin(start);
        for (int step = 1; step <= steps; step++) {
            double angle = start + sweep * step / steps;
            float x = centerX + radius * (float) Math.cos(angle);
            float y = centerY + radius * (float) Math.sin(angle);
            line(ui, previousX, previousY, x, y, halfWidth);
            previousX = x;
            previousY = y;
        }
    }

    /** Sample each orbit in the same rounded strokes used by the other glyphs. */
    private static void ellipse(ExtendedGuiGraphics ui, float radiusX, float radiusY, float rotation) {
        float cosine = (float) Math.cos(rotation);
        float sine = (float) Math.sin(rotation);
        float previousX = 8 + radiusX * cosine;
        float previousY = 8 + radiusX * sine;
        for (int step = 1; step <= 32; step++) {
            double angle = step * Math.PI * 2 / 32;
            float x = radiusX * (float) Math.cos(angle);
            float y = radiusY * (float) Math.sin(angle);
            float nextX = 8 + x * cosine - y * sine;
            float nextY = 8 + x * sine + y * cosine;
            line(ui, previousX, previousY, nextX, nextY);
            previousX = nextX;
            previousY = nextY;
        }
    }

    /** A closed Catmull-Rom contour sampled into ordinary rounded strokes. */
    private static void spline(ExtendedGuiGraphics ui, boolean closed, float halfWidth,
                               float... points) {
        int count = points.length / 2;
        int segments = closed ? count : count - 1;
        for (int segment = 0; segment < segments; segment++) {
            int previous = closed ? (segment - 1 + count) % count : Math.max(0, segment - 1);
            int next = (segment + 1) % count;
            int following = closed ? (segment + 2) % count : Math.min(count - 1, segment + 2);
            float x0 = points[previous * 2];
            float y0 = points[previous * 2 + 1];
            float x1 = points[segment * 2];
            float y1 = points[segment * 2 + 1];
            float x2 = points[next * 2];
            float y2 = points[next * 2 + 1];
            float x3 = points[following * 2];
            float y3 = points[following * 2 + 1];
            float fromX = x1;
            float fromY = y1;
            for (int step = 1; step <= 5; step++) {
                float t = step / 5.0F;
                float t2 = t * t;
                float t3 = t2 * t;
                float x = 0.5F * (2 * x1 + (-x0 + x2) * t
                        + (2 * x0 - 5 * x1 + 4 * x2 - x3) * t2
                        + (-x0 + 3 * x1 - 3 * x2 + x3) * t3);
                float y = 0.5F * (2 * y1 + (-y0 + y2) * t
                        + (2 * y0 - 5 * y1 + 4 * y2 - y3) * t2
                        + (-y0 + 3 * y1 - 3 * y2 + y3) * t3);
                line(ui, fromX, fromY, x, y, halfWidth);
                fromX = x;
                fromY = y;
            }
        }
    }

    /** Rotated rounded strokes keep diagonals as smooth as circles and outlines. */
    private static void line(ExtendedGuiGraphics ui, float x1, float y1, float x2, float y2) {
        line(ui, x1, y1, x2, y2, 0.575F);
    }

    static void line(ExtendedGuiGraphics ui, float x1, float y1, float x2, float y2,
                             float halfWidth) {
        float length = (float) Math.hypot(x2 - x1, y2 - y1);
        ui.pose().pushPose();
        ui.pose().translate(x1, y1, 0);
        ui.pose().mulPose(Axis.ZP.rotation((float) Math.atan2(y2 - y1, x2 - x1)));
        ui.fillRoundRect(-halfWidth, -halfWidth, length + halfWidth, halfWidth, halfWidth);
        ui.pose().popPose();
    }
}
