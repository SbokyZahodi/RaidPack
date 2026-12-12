package com.raidpack.content.watch;

/** Fixed-size lower watch display. Overflow uses pages rather than unreadably small symbols. */
public final class WatchEffectLayout {
    public static final int COLUMNS = 3;
    public static final int ROWS = 2;
    /** Top-left cell of the lower grid is permanently occupied by the blood pH readout. */
    public static final int RESERVED_HEAD_SLOTS = 1;
    public static final int CAPACITY = COLUMNS * ROWS - RESERVED_HEAD_SLOTS;
    public static final int PAGE_TICKS = 80;
    public static final float LEFT = .124F;
    public static final float TOP = -.0605F;
    public static final float CELL_WIDTH = .084F;
    public static final float ROW_HEIGHT = .019F;
    public static final float ICON_SIZE = .015F;
    public static final float TEXT_GAP = .0045F;
    public static final float TEXT_WIDTH = CELL_WIDTH - ICON_SIZE - TEXT_GAP - .004F;
    public static final float TEXT_SCALE = .0016F;
    public static final float PAGE_INDICATOR_Y = -.0965F;
    public static final float DISPLAY_BOTTOM = -.105F;

    private WatchEffectLayout() { }

    public static int pages(int count) {
        return Math.max(1, (Math.max(0, count) + CAPACITY - 1) / CAPACITY);
    }

    public static int first(int count, long elapsedTicks) {
        return (int) (Math.max(0L, elapsedTicks) / PAGE_TICKS % pages(count)) * CAPACITY;
    }

    public static float left(int slot) {
        int cell = slot + RESERVED_HEAD_SLOTS;
        return LEFT - cell % COLUMNS * CELL_WIDTH;
    }

    public static float top(int slot) {
        int cell = slot + RESERVED_HEAD_SLOTS;
        return TOP - cell / COLUMNS * ROW_HEIGHT;
    }
}
