package com.example.examplemod.client;

import java.util.Locale;

/** Pure placement and countdown rules for the open status-effect column. */
public final class StatusEffectLayout {
    public static final int ICON_SIZE = 12;
    public static final int ROW_STEP = 22;
    public static final int ICON_GAP = 8;
    public static final float TIMER_SCALE = 0.65F;

    public record Grid(int right, int top, int rows, int columnWidth) {
        public int right(int index) {
            return right - index / rows * columnWidth;
        }

        public int top(int index) {
            return top + index % rows * ROW_STEP;
        }
    }

    private StatusEffectLayout() {
    }

    public static Grid grid(int width, int height, int preferredTop, int columnWidth, int effectCount) {
        // Keep clear of the bottom instruments. A map moved to the bottom of
        // the screen must not push the effects off-screen.
        int bottom = height - FieldHudLayout.PROGRESS_BOTTOM;
        int top = Math.max(FieldHudLayout.MARGIN, preferredTop);
        if (top + ICON_SIZE > bottom) {
            top = FieldHudLayout.MARGIN;
        }
        int rows = Math.max(1, 1 + (bottom - top - ICON_SIZE) / ROW_STEP);
        int columns = Math.max(1, (width - 2 * FieldHudLayout.MARGIN) / columnWidth);
        if ((long) rows * columns < effectCount) {
            top = FieldHudLayout.MARGIN;
            rows = Math.max(1, 1 + (bottom - top - ICON_SIZE) / ROW_STEP);
        }
        return new Grid(width - FieldHudLayout.MARGIN, top, rows, columnWidth);
    }

    public static String duration(int ticks, boolean infinite) {
        if (infinite) {
            return "∞";
        }
        // Round up so an active sub-second effect never reads as expired.
        long seconds = (Math.max(0L, ticks) + 19L) / 20L;
        return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }
}
