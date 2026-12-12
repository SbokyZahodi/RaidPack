package com.raidpack.client;

/** Virtual three-column viewport. Geometry and smooth scrolling have no game dependencies. */
final class PdaContractBoard {
    static final int COLUMNS = 3;
    static final int LEFT = 52;
    /** The clip has breathing room so the first and last outlines remain intact. */
    static final int TOP = 136;
    static final int VIEWPORT_INSET = 4;
    static final int CARD_TOP = TOP + VIEWPORT_INSET;
    static final int WIDTH = 278;
    static final int GAP = 12;
    static final int HEIGHT = 218;
    static final int STRIDE = HEIGHT + GAP;
    static final int BOTTOM = 454;
    static final int CARD_BOTTOM = CARD_TOP + HEIGHT;
    static final int CARD_PADDING = 14;
    static final int ACTION_GAP = 6;
    static final int ACTION_TOP = CARD_TOP + 182;
    /** Active contracts place their compact action beside the reward total on the bottom row. */
    static final int COMPACT_ACTION_WIDTH = 132;
    static final int COMPACT_ACTION_TOP = CARD_TOP + 174;
    static final int COMPACT_ACTION_BOTTOM = CARD_BOTTOM - 12;
    static final int REROLL_WIDTH = 96;
    /** Five visual blocks keep the compact progress bar readable at a glance. */
    static final int PROGRESS_SEGMENTS = 5;
    static final int SCROLLBAR_X = 916;
    static final int VIEWPORT = BOTTOM - TOP;

    static int left(int column) { return LEFT + column * (WIDTH + GAP); }
    static int rows(int count) { return count <= 0 ? 0 : (count - 1) / COLUMNS + 1; }
    static double maxScroll(int count) {
        return count <= 0 ? 0 : Math.max(0, (double) rows(count) * STRIDE - GAP + 2 * VIEWPORT_INSET - VIEWPORT);
    }
    static double clamp(double value, int count) {
        return Double.isFinite(value) ? Math.max(0, Math.min(value, maxScroll(count))) : 0;
    }
    static double top(int index, double scroll) { return CARD_TOP + (double) (index / COLUMNS) * STRIDE - scroll; }
    static boolean visible(int index, double scroll) { return top(index, scroll) < BOTTOM && top(index, scroll) + HEIGHT > TOP; }
    static int firstVisible(double scroll, int count) {
        double offset = Math.max(0, clamp(scroll, count) - VIEWPORT_INSET);
        long row = (long) Math.floor(offset / STRIDE);
        if (offset - row * STRIDE >= HEIGHT) row++;
        return (int) Math.min(count, row * COLUMNS);
    }
    static int visibleEnd(double scroll, int count) {
        long rows = (long) Math.ceil((clamp(scroll, count) + VIEWPORT - VIEWPORT_INSET) / STRIDE);
        return (int) Math.min(count, rows * COLUMNS);
    }
    static int at(double x, double y, double scroll, int count) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || y < TOP || y >= BOTTOM) return -1;
        double contentY = y - CARD_TOP + clamp(scroll, count);
        if (contentY < 0) return -1;
        long row = (long) Math.floor(contentY / STRIDE);
        if (contentY - row * STRIDE >= HEIGHT) return -1;
        for (int col = 0; col < COLUMNS; col++) {
            long index = row * COLUMNS + col;
            if (index < count && x >= left(col) && x < left(col) + WIDTH) return (int) index;
        }
        return -1;
    }
    static boolean actionAt(double x, double y, double scroll, int count) {
        int index = at(x, y, scroll, count);
        if (index < 0) return false;
        double localY = y - (top(index, clamp(scroll, count)) - CARD_TOP);
        int left = left(index % COLUMNS);
        return x >= left + CARD_PADDING && x < left + WIDTH - CARD_PADDING
                && localY >= ACTION_TOP && localY < CARD_BOTTOM - 10;
    }

    /** Main action excludes the gap and the separate action at the right. */
    static boolean primaryActionAt(double x, double y, double scroll, int count, int secondaryWidth) {
        int index = at(x, y, scroll, count);
        return index >= 0 && actionAt(x, y, scroll, count)
                && x < actionRight(index % COLUMNS, secondaryWidth);
    }

    static boolean rerollAt(double x, double y, double scroll, int count) {
        int index = at(x, y, scroll, count);
        return index >= 0 && actionAt(x, y, scroll, count)
                && x >= left(index % COLUMNS) + WIDTH - CARD_PADDING - REROLL_WIDTH;
    }

    static int actionRight(int column, int secondaryWidth) {
        int end = left(column) + WIDTH - CARD_PADDING;
        return secondaryWidth > 0 ? end - secondaryWidth - ACTION_GAP : end;
    }

    static int compactActionLeft(int column) {
        return left(column) + WIDTH - CARD_PADDING - COMPACT_ACTION_WIDTH;
    }

    static boolean compactActionAt(double x, double y, double scroll, int count) {
        int index = at(x, y, scroll, count);
        if (index < 0) return false;
        double localY = y - (top(index, clamp(scroll, count)) - CARD_TOP);
        int col = index % COLUMNS;
        return x >= compactActionLeft(col) && x < left(col) + WIDTH - CARD_PADDING
                && localY >= COMPACT_ACTION_TOP && localY < COMPACT_ACTION_BOTTOM;
    }
    static double thumbHeight(int count) {
        return maxScroll(count) == 0 ? VIEWPORT : Math.max(24, (double) VIEWPORT * VIEWPORT / (VIEWPORT + maxScroll(count)));
    }
    static double thumbTop(double scroll, int count) {
        return maxScroll(count) == 0 ? TOP : TOP + (VIEWPORT - thumbHeight(count)) * clamp(scroll, count) / maxScroll(count);
    }

    /**
     * Merges current row ids into the previous visual order. Known ids keep
     * their slots even when the server changes their section (an accepted
     * offer becomes an active task), new ids append in the default order and
     * ids that left the board drop out.
     */
    static java.util.List<String> keepOrder(java.util.List<String> previous,
                                            java.util.List<String> current) {
        java.util.List<String> result = new java.util.ArrayList<>(current.size());
        if (previous != null) {
            for (String id : previous) {
                if (id != null && current.contains(id) && !result.contains(id)) {
                    result.add(id);
                }
            }
        }
        for (String id : current) {
            if (id != null && !result.contains(id)) {
                result.add(id);
            }
        }
        return result;
    }

    static final class Scroll {
        private double current;
        private double target;
        double current() { return current; }
        double target() { return target; }
        void reset() { current = target = 0; }
        void clampTo(int count) { current = clamp(current, count); target = clamp(target, count); }
        void moveBy(double amount, int count) {
            if (Double.isFinite(amount)) target = clamp(target + amount, count);
        }
        void stop() { target = current; }
        void shift(double amount, int count) {
            current = clamp(current + amount, count);
            target = clamp(target + amount, count);
        }
        void update(double seconds, int count) {
            clampTo(count);
            if (!Double.isFinite(seconds) || seconds <= 0) return;
            // Exponential convergence is independent of render rate and has no overshoot.
            current += (target - current) * -Math.expm1(-16 * seconds);
            if (Math.abs(target - current) < .01) current = target;
        }
        void reveal(int index, int count) {
            if (index < 0 || index >= count) return;
            double top = top(index, target);
            if (top < CARD_TOP) target = clamp(target + top - CARD_TOP, count);
            else if (top + HEIGHT > BOTTOM - VIEWPORT_INSET)
                target = clamp(target + top + HEIGHT - (BOTTOM - VIEWPORT_INSET), count);
        }
        void dragThumb(double y, double grab, int count) {
            double travel = VIEWPORT - thumbHeight(count);
            current = target = travel <= 0 ? 0 : clamp((y - grab - TOP) / travel * maxScroll(count), count);
        }
    }

    private PdaContractBoard() { }
}
