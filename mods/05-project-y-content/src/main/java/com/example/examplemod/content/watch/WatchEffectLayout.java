package com.example.examplemod.content.watch;

/** Fixed-size lower watch display. Overflow uses pages rather than unreadably small symbols. */
public final class WatchEffectLayout {
    public static final int COLUMNS = 3;
    public static final int ROWS = 2;
    public static final int CAPACITY = COLUMNS * ROWS;
    public static final int PAGE_TICKS = 80;
    public static final float LEFT = .124F;
    public static final float TOP = -.065F;
    public static final float CELL_WIDTH = .084F;
    public static final float ROW_HEIGHT = .022F;
    public static final float ICON_SIZE = .017F;
    public static final float TEXT_GAP = .005F;
    public static final float TEXT_WIDTH = CELL_WIDTH - ICON_SIZE - TEXT_GAP - .004F;
    public static final float TEXT_SCALE = .0016F;
    public static final float DISPLAY_BOTTOM = -.119F;

    private WatchEffectLayout() { }

    public static int pages(int count) {
        return Math.max(1, (Math.max(0, count) + CAPACITY - 1) / CAPACITY);
    }

    public static int first(int count, long elapsedTicks) {
        return (int) (Math.max(0L, elapsedTicks) / PAGE_TICKS % pages(count)) * CAPACITY;
    }

    public static float left(int slot) {
        return LEFT - slot % COLUMNS * CELL_WIDTH;
    }

    public static float top(int slot) {
        return TOP - slot / COLUMNS * ROW_HEIGHT;
    }
}
