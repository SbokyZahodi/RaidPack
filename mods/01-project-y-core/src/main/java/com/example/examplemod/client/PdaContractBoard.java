package com.example.examplemod.client;

/** Virtual three-column viewport. Geometry and smooth scrolling have no game dependencies. */
final class PdaContractBoard {
    static final int COLUMNS = 3;
    static final int LEFT = 52;
    static final int TOP = 156;
    static final int WIDTH = 278;
    static final int GAP = 12;
    static final int HEIGHT = 274;
    static final int STRIDE = HEIGHT + GAP;
    static final int BOTTOM = 454;
    static final int CARD_BOTTOM = TOP + HEIGHT;
    static final int ACTION_TOP = 394;
    static final int SCROLLBAR_X = 916;
    static final int VIEWPORT = BOTTOM - TOP;

    static int left(int column) { return LEFT + column * (WIDTH + GAP); }
    static int rows(int count) { return count <= 0 ? 0 : (count - 1) / COLUMNS + 1; }
    static double maxScroll(int count) { return Math.max(0, (double) rows(count) * STRIDE - GAP - VIEWPORT); }
    static double clamp(double value, int count) {
        return Double.isFinite(value) ? Math.max(0, Math.min(value, maxScroll(count))) : 0;
    }
    static double top(int index, double scroll) { return TOP + (double) (index / COLUMNS) * STRIDE - scroll; }
    static boolean visible(int index, double scroll) { return top(index, scroll) < BOTTOM && top(index, scroll) + HEIGHT > TOP; }
    static int firstVisible(double scroll, int count) {
        double offset = clamp(scroll, count);
        long row = (long) Math.floor(offset / STRIDE);
        if (offset - row * STRIDE >= HEIGHT) row++;
        return (int) Math.min(count, row * COLUMNS);
    }
    static int visibleEnd(double scroll, int count) {
        long rows = (long) Math.ceil((clamp(scroll, count) + VIEWPORT) / STRIDE);
        return (int) Math.min(count, rows * COLUMNS);
    }
    static int at(double x, double y, double scroll, int count) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || y < TOP || y >= BOTTOM) return -1;
        double contentY = y - TOP + clamp(scroll, count);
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
        double localY = y - (top(index, clamp(scroll, count)) - TOP);
        int left = left(index % COLUMNS);
        return x >= left + 16 && x < left + WIDTH - 16
                && localY >= ACTION_TOP && localY < CARD_BOTTOM - 10;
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
            if (top < TOP) target = clamp(target + top - TOP, count);
            else if (top + HEIGHT > BOTTOM) target = clamp(target + top + HEIGHT - BOTTOM, count);
        }
        void dragThumb(double y, double grab, int count) {
            double travel = VIEWPORT - thumbHeight(count);
            current = target = travel <= 0 ? 0 : clamp((y - grab - TOP) / travel * maxScroll(count), count);
        }
    }

    private PdaContractBoard() { }
}
