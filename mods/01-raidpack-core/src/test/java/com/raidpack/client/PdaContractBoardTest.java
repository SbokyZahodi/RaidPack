package com.raidpack.client;

/** Offline scroll physics, virtualization and clipped input checks. No screen or game is created. */
public final class PdaContractBoardTest {
    public static void main(String[] args) {
        check(PdaContractBoard.maxScroll(0) == 0, "empty board cannot scroll");
        check(PdaContractBoard.maxScroll(3) == 0, "one row fits without scrolling");
        check(PdaContractBoard.maxScroll(4) > 0, "a partial second row adds real content height");
        check(Double.isFinite(PdaContractBoard.maxScroll(Integer.MAX_VALUE)), "large count does not overflow");
        geometry();
        smoothScroll();
        keyboardAndThumb();
        stableOrder();
        System.out.println("PDA virtual contracts: fractional clipping/hit tests, visible ranges, smooth frame-independent scrolling, boundaries, selection, stable accepted-card order and dragging passed; no game or UI started.");
    }

    private static void geometry() {
        check(PdaContractBoard.top(0, 0) - PdaContractBoard.TOP >= 4,
                "first card outline has space inside the viewport");
        double endScroll = PdaContractBoard.maxScroll(9);
        close(PdaContractBoard.top(8, endScroll) + PdaContractBoard.HEIGHT,
                PdaContractBoard.BOTTOM - PdaContractBoard.VIEWPORT_INSET, .001,
                "last card outline has space inside the viewport");
        for (int count = 0; count <= 23; count++) {
            double max = PdaContractBoard.maxScroll(count);
            for (double scroll : new double[]{0, .37, 60.25, 273.9, 280.5, 286, max / 2, max}) {
                double offset = PdaContractBoard.clamp(scroll, count);
                int first = PdaContractBoard.firstVisible(scroll, count);
                int end = PdaContractBoard.visibleEnd(scroll, count);
                check(end - first <= 9, "only viewport rows need to be drawn");
                for (int index = 0; index < count; index++) {
                    check(!PdaContractBoard.visible(index, offset) || index >= first && index < end,
                            "virtual range includes every partially visible card");
                }
                for (double x : new double[]{51, 52, 68, 170.5, 329.99, 330, 336, 342, 357, 619.99, 620, 632, 909.9, 910, 916}) {
                    for (double y : new double[]{155.99, 156, 180.5, 300.2, 393.5, 420, 441.8, 453.99, 454, 470}) {
                        int expected = -1;
                        boolean action = false;
                        if (y >= PdaContractBoard.TOP && y < PdaContractBoard.BOTTOM) {
                            for (int index = 0; index < count; index++) {
                                int left = PdaContractBoard.left(index % 3);
                                double top = PdaContractBoard.top(index, offset);
                                if (x >= left && x < left + PdaContractBoard.WIDTH
                                        && y >= top && y < top + PdaContractBoard.HEIGHT) {
                                    expected = index;
                                    double actionTop = top + PdaContractBoard.ACTION_TOP - PdaContractBoard.CARD_TOP;
                                    action = x >= left + PdaContractBoard.CARD_PADDING
                                            && x < left + PdaContractBoard.WIDTH - PdaContractBoard.CARD_PADDING
                                            && y >= actionTop && y < top + PdaContractBoard.HEIGHT - 10;
                                    break;
                                }
                            }
                        }
                        check(PdaContractBoard.at(x, y, scroll, count) == expected,
                                "pointer resolves rendered fractional position, gaps and viewport clipping");
                        check(PdaContractBoard.actionAt(x, y, scroll, count) == action,
                                "clipped buttons cannot activate through header or footer");
                        boolean reroll = action && expected >= 0 && x >= PdaContractBoard.left(expected % 3)
                                + PdaContractBoard.WIDTH - PdaContractBoard.CARD_PADDING - PdaContractBoard.REROLL_WIDTH;
                        check(PdaContractBoard.rerollAt(x, y, scroll, count) == reroll,
                                "one-card reroll remains separate from accepting through fractional scrolling");
                    }
                }
            }
        }
        double middle = PdaContractBoard.maxScroll(1_000_000) / 2;
        check(PdaContractBoard.visibleEnd(middle, 1_000_000)
                - PdaContractBoard.firstVisible(middle, 1_000_000) <= 9, "virtual drawing stays bounded for a large board");

        double y = PdaContractBoard.ACTION_TOP + 1;
        int secondary = PdaContractBoard.REROLL_WIDTH;
        int primaryRight = PdaContractBoard.actionRight(0, secondary);
        int secondaryLeft = primaryRight + PdaContractBoard.ACTION_GAP;
        check(PdaContractBoard.primaryActionAt(primaryRight - .01, y, 0, 3, secondary),
                "main action reaches its drawn right edge");
        check(!PdaContractBoard.primaryActionAt(primaryRight, y, 0, 3, secondary)
                        && !PdaContractBoard.primaryActionAt(secondaryLeft - .01, y, 0, 3, secondary),
                "gap between the visible buttons does not activate the main action");
        check(PdaContractBoard.rerollAt(secondaryLeft, y, 0, 3),
                "reroll action begins at its drawn left edge");

        int compactLeft = PdaContractBoard.compactActionLeft(0);
        double compactY = PdaContractBoard.COMPACT_ACTION_TOP + 2;
        check(!PdaContractBoard.compactActionAt(compactLeft - .5, compactY, 0, 3),
                "reward area to the left does not trigger the compact contract action");
        check(PdaContractBoard.compactActionAt(compactLeft, compactY, 0, 3)
                        && PdaContractBoard.compactActionAt(PdaContractBoard.left(0) + PdaContractBoard.WIDTH - PdaContractBoard.CARD_PADDING - .5, compactY, 0, 3),
                "compact contract action matches its drawn right-aligned bounds");
        check(!PdaContractBoard.compactActionAt(compactLeft + 10, PdaContractBoard.COMPACT_ACTION_BOTTOM, 0, 3),
                "bottom margin outside the compact contract action does not trigger");
    }

    private static void smoothScroll() {
        double reference = positionAtRate(60);
        close(positionAtRate(30), reference, .001, "30 and 60 FPS follow the same trajectory");
        close(positionAtRate(144), reference, .001, "144 and 60 FPS follow the same trajectory");
        PdaContractBoard.Scroll scroll = new PdaContractBoard.Scroll();
        scroll.moveBy(180.5, 9);
        check(scroll.current() == 0 && scroll.target() == 180.5, "wheel sets a fractional target without a jump");
        scroll.update(1.0 / 60, 9);
        check(scroll.current() > 0 && scroll.current() < scroll.target(), "first frame moves continuously");
        for (int frame = 0; frame < 120; frame++) {
            double before = scroll.current();
            scroll.update(1.0 / 144, 9);
            check(scroll.current() >= before && scroll.current() <= scroll.target(), "no overshoot while converging");
        }
        scroll.moveBy(-10_000, 9);
        double before = scroll.current();
        scroll.update(.02, 9);
        check(scroll.current() < before && scroll.current() >= 0, "reverse wheel smoothly heads upward");
        scroll.moveBy(10_000, 9);
        scroll.update(.05, 9);
        scroll.clampTo(3);
        check(scroll.current() == 0 && scroll.target() == 0, "shrinking server snapshot clamps both positions");
        scroll.moveBy(Double.NaN, 9);
        scroll.update(Double.NaN, 9);
        check(Double.isFinite(scroll.current()) && Double.isFinite(scroll.target()), "invalid deltas cannot poison animation");
        scroll.moveBy(100, 9);
        scroll.update(.02, 9);
        scroll.reset();
        check(scroll.current() == 0 && scroll.target() == 0, "filter reset cancels pending motion");
    }

    private static double positionAtRate(int fps) {
        PdaContractBoard.Scroll scroll = new PdaContractBoard.Scroll();
        scroll.moveBy(400, 12);
        for (int frame = 0; frame < fps; frame++) scroll.update(.25 / fps, 12);
        return scroll.current();
    }

    private static void keyboardAndThumb() {
        PdaContractBoard.Scroll scroll = new PdaContractBoard.Scroll();
        scroll.reveal(8, 9);
        double top = PdaContractBoard.top(8, scroll.target());
        check(top >= PdaContractBoard.CARD_TOP
                        && top + PdaContractBoard.HEIGHT <= PdaContractBoard.BOTTOM - PdaContractBoard.VIEWPORT_INSET,
                "keyboard reveals the whole selected contract");
        scroll.reveal(0, 9);
        check(scroll.target() == 0, "first contract scrolls back to the top");
        scroll.dragThumb(10_000, 10, 9);
        close(scroll.current(), PdaContractBoard.maxScroll(9), .001, "drag clamps to bottom");
        scroll.dragThumb(-10_000, 10, 9);
        check(scroll.current() == 0 && scroll.target() == 0, "drag clamps to top with no residual animation");
        double expected = PdaContractBoard.maxScroll(9) * .37;
        scroll.dragThumb(PdaContractBoard.thumbTop(expected, 9) + 8, 8, 9);
        close(scroll.current(), expected, .001, "thumb grab position maps back to exact content offset");
        scroll.stop();
        close(scroll.current(), scroll.target(), 0, "opening details cancels remaining animation");
    }

    private static void stableOrder() {
        java.util.List<String> initial = java.util.List.of("a", "b", "c", "d", "e");
        // Accepting "c" moves it from the offer section into active tasks.
        java.util.List<String> accepted = java.util.List.of("c", "a", "b", "d", "e");
        java.util.List<String> order = PdaContractBoard.keepOrder(initial, accepted);
        check(order.equals(java.util.List.of("a", "b", "c", "d", "e")),
                "an accepted offer stays in its board slot");
        // A fresh rotation removes b/e and appends f in the default position.
        order = PdaContractBoard.keepOrder(order, java.util.List.of("f", "c", "a", "d"));
        check(order.equals(java.util.List.of("a", "c", "d", "f")),
                "removed work drops out and new offers append");
        order = PdaContractBoard.keepOrder(order, java.util.List.of());
        check(order.isEmpty(), "an empty board clears the saved order");
        check(PdaContractBoard.keepOrder(null, java.util.List.of("x", "y"))
                        .equals(java.util.List.of("x", "y")),
                "the first sync seeds the order");
    }

    private static void close(double actual, double expected, double tolerance, String message) {
        check(Math.abs(actual - expected) <= tolerance, message);
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
