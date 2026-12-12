package com.raidpack.client;

/**
 * Pure state-machine checks for {@link HoverCardAnimator}: verifies smooth
 * entrance/exit, position gliding, gap bridging, curve continuity on reversal,
 * and zero flash artifacts during rapid mouse sweeps.
 */
public final class HoverCardAnimatorTest {
    private static final long FRAME_NS = 16_666_667L; // ~60 FPS
    private static int checks;

    public static void main(String[] args) {
        coldSlowOpenAndSettle();
        fastColdSweepProducesZeroFlashes();
        warmSwitchKeepsOpacitySteadyAndGlides();
        crossingCellGapDoesNotFlicker();
        fastWarmSweepDoesNotFlashIntermediateItems();
        idleFadeOutHoldsLastPosition();
        reEnteringMidFadeOutIsContinuous();
        screenChangeAndResetClearState();
        System.out.println("Hover card animator: " + checks + " checks passed (no Minecraft started).");
    }

    private static void coldSlowOpenAndSettle() {
        HoverCardAnimator<String> anim = new HoverCardAnimator<>();
        Object screen = new Object();
        long t = 1_000_000_000L;

        // First frame at rest: cold settle hasn't elapsed yet.
        assertNull("cold frame 0 should wait brief settle",
                anim.updateHover(t, screen, 100, 100, "A", "itemA", "A", 160, 100));
        t += FRAME_NS;
        assertNull("cold frame 1 (16.7ms < 25ms) still settles",
                anim.updateHover(t, screen, 101, 100, "A", "itemA", "A", 160, 100));

        // Frame 2 (33.3ms >= 25ms): card opens snapped to target position.
        t += FRAME_NS;
        var opened = anim.updateHover(t, screen, 102, 100, "A", "itemA", "A", 160, 100);
        assertNotNull("card should open after slow settle", opened);
        assertTrue("position snaps on cold open", Math.abs(opened.x() - 160.0F) < 0.01F);
        assertTrue("alpha starts partially transparent", opened.alpha() > 0.0F && opened.alpha() < 0.8F);
        assertTrue("entry scale starts below 1", opened.scale() < 1.0F && opened.scale() >= HoverCardAnimator.ENTRY_SCALE_MIN);
        assertTrue("entry offsetY starts positive", opened.offsetY() > 0.0F);

        float prevAlpha = opened.alpha();
        HoverCardAnimator.RenderState<String> state = opened;
        for (int i = 0; i < 12; i++) {
            t += FRAME_NS;
            state = anim.updateHover(t, screen, 102, 100, "A", "itemA", "A", 160, 100);
            assertNotNull("card stays visible while hovering", state);
            assertTrue("alpha increases monotonically", state.alpha() >= prevAlpha - 1e-5F);
            prevAlpha = state.alpha();
        }
        assertTrue("card reaches fully settled state", state.settled());
        assertTrue("settled alpha is 1", state.alpha() == 1.0F);
        assertTrue("settled scale is 1", state.scale() == 1.0F);
        assertTrue("settled offsetY is 0", state.offsetY() == 0.0F);
    }

    private static void fastColdSweepProducesZeroFlashes() {
        HoverCardAnimator<String> anim = new HoverCardAnimator<>();
        Object screen = new Object();
        long t = 1_000_000_000L;

        // Prime pointer on empty space, then whip across 6 items at ~1800 px/s (30 px per 16.7ms frame).
        anim.updateIdle(t, screen, 50, 100);
        double x = 50;
        for (int slot = 0; slot < 6; slot++) {
            for (int f = 0; f < 2; f++) {
                t += FRAME_NS;
                x += 30.0; // 1800 px/s
                var state = anim.updateHover(t, screen, x, 100, "slot" + slot, "item" + slot,
                        "item" + slot, (float) x + 14, 112);
                assertNull("fast cold sweep must not flash transient card on slot " + slot, state);
            }
        }
        // Moving into empty space afterwards also stays silent.
        t += FRAME_NS;
        assertNull("no stray card after fast cold sweep", anim.updateIdle(t, screen, x + 30, 100));
    }

    private static void warmSwitchKeepsOpacitySteadyAndGlides() {
        HoverCardAnimator<String> anim = new HoverCardAnimator<>();
        Object screen = new Object();
        long t = 1_000_000_000L;

        // Settle card on item A at x=160.
        for (int i = 0; i < 12; i++) {
            t += FRAME_NS;
            anim.updateHover(t, screen, 100, 100, "A", "itemA", "A", 160, 100);
        }

        // Move slowly (~240 px/s = 4px/frame) to item B at x=220.
        t += FRAME_NS;
        var switched = anim.updateHover(t, screen, 104, 100, "B", "itemB", "B", 220, 100);
        assertNotNull("warm switch remains visible", switched);
        assertTrue("warm switch immediately shows B at slow speed", "B".equals(switched.payload()));
        assertTrue("warm switch never dips alpha", switched.alpha() == 1.0F);
        assertTrue("warm switch never replays entry scale", switched.scale() == 1.0F);
        assertTrue("position glides rather than teleporting", switched.x() > 160.0F && switched.x() < 220.0F);
        assertTrue("detail gauge animation restarts cleanly on new content", switched.detailProgress() < 0.5F);

        float prevX = switched.x();
        HoverCardAnimator.RenderState<String> state = switched;
        for (int i = 0; i < 20; i++) {
            t += FRAME_NS;
            state = anim.updateHover(t, screen, 104, 100, "B", "itemB", "B", 220, 100);
            assertTrue("alpha stays 1.0 throughout glide", state.alpha() == 1.0F);
            assertTrue("glide progresses monotonically toward target", state.x() >= prevX - 1e-4F);
            prevX = state.x();
        }
        assertTrue("glide snaps cleanly to target", Math.abs(state.x() - 220.0F) < 0.01F);
        assertTrue("detail gauge settles to 1.0", state.detailProgress() >= 0.999F);
    }

    private static void crossingCellGapDoesNotFlicker() {
        HoverCardAnimator<String> anim = new HoverCardAnimator<>();
        Object screen = new Object();
        long t = 1_000_000_000L;

        for (int i = 0; i < 12; i++) {
            t += FRAME_NS;
            anim.updateHover(t, screen, 100, 100, "A", "itemA", "A", 160, 100);
        }

        // Cross a 6px empty gap over 3 frames (~50ms < 65ms grace).
        for (int f = 0; f < 3; f++) {
            t += FRAME_NS;
            var gap = anim.updateIdle(t, screen, 102 + f * 2, 100);
            assertNotNull("card must not disappear during brief cell gap", gap);
            assertTrue("alpha stays 1.0 during grace window", gap.alpha() == 1.0F);
            assertTrue("gap keeps displaying previous item A", "A".equals(gap.payload()));
        }

        // Land on item B: no fade-in reset!
        t += FRAME_NS;
        var next = anim.updateHover(t, screen, 110, 100, "B", "itemB", "B", 220, 100);
        assertNotNull("card stays visible entering B", next);
        assertTrue("item B appears immediately after crossing gap", "B".equals(next.payload()));
        assertTrue("alpha stayed 1.0 across gap with zero flash", next.alpha() == 1.0F);
    }

    private static void fastWarmSweepDoesNotFlashIntermediateItems() {
        HoverCardAnimator<String> anim = new HoverCardAnimator<>();
        Object screen = new Object();
        long t = 1_000_000_000L;

        // Open and settle on item A.
        for (int i = 0; i < 12; i++) {
            t += FRAME_NS;
            anim.updateHover(t, screen, 100, 100, "A", "itemA", "A", 160, 100);
        }

        // Whip across B, C, D at ~2100 px/s (35 px/frame), 1 frame each.
        double x = 100;
        String[] intermediate = {"B", "C", "D"};
        for (String item : intermediate) {
            t += FRAME_NS;
            x += 35.0;
            var state = anim.updateHover(t, screen, x, 100, item, "content" + item,
                    item, (float) x + 14, 100);
            assertNotNull("card remains steadily visible during warm whip", state);
            assertTrue("intermediate item " + item + " must not flash during fast whip",
                    "A".equals(state.payload()));
            assertTrue("alpha stays 1.0 with zero flash", state.alpha() == 1.0F);
        }

        // Stop suddenly on destination item E (0 px movement): asymmetric speed decay responds immediately.
        HoverCardAnimator.RenderState<String> landed = null;
        for (int f = 0; f < 3; f++) {
            t += FRAME_NS;
            landed = anim.updateHover(t, screen, x, 100, "E", "contentE", "E", 420, 100);
        }
        assertNotNull("card visible on destination E", landed);
        assertTrue("card switches promptly to E once cursor stops", "E".equals(landed.payload()));
        assertTrue("alpha stayed 1.0 without dipping", landed.alpha() == 1.0F);
    }

    private static void idleFadeOutHoldsLastPosition() {
        HoverCardAnimator<String> anim = new HoverCardAnimator<>();
        Object screen = new Object();
        long t = 1_000_000_000L;

        for (int i = 0; i < 12; i++) {
            t += FRAME_NS;
            anim.updateHover(t, screen, 100, 100, "A", "itemA", "A", 160, 100);
        }

        // Move mouse far away into empty space; card should stay at x=160 and fade out cleanly.
        boolean sawFadeFrame = false;
        float prevAlpha = 1.0F;
        HoverCardAnimator.RenderState<String> last = null;
        for (int i = 0; i < 16; i++) {
            t += FRAME_NS;
            last = anim.updateIdle(t, screen, 400 + i * 10, 300);
            if (last != null) {
                assertTrue("fading card stays in place instead of chasing cursor",
                        Math.abs(last.x() - 160.0F) < 0.01F);
                assertTrue("alpha decreases monotonically during fade-out", last.alpha() <= prevAlpha + 1e-5F);
                if (last.alpha() < 0.99F) {
                    sawFadeFrame = true;
                }
                prevAlpha = last.alpha();
            }
        }
        assertTrue("fade-out went through smooth intermediate alphas", sawFadeFrame);
        assertNull("card fully disappears after grace + fade duration", last);
    }

    private static void reEnteringMidFadeOutIsContinuous() {
        HoverCardAnimator<String> anim = new HoverCardAnimator<>();
        Object screen = new Object();
        long t = 1_000_000_000L;

        for (int i = 0; i < 12; i++) {
            t += FRAME_NS;
            anim.updateHover(t, screen, 100, 100, "A", "itemA", "A", 160, 100);
        }

        // Advance past grace (4 frames = 66.7ms) and halfway into the 95ms fade-out (frame 5 -> ~0.42 alpha).
        HoverCardAnimator.RenderState<String> midFade = null;
        for (int i = 0; i < 5; i++) {
            t += FRAME_NS;
            midFade = anim.updateIdle(t, screen, 105, 100);
        }
        assertNotNull("should be mid fade-out", midFade);
        assertTrue("mid fade-out alpha should be partial (got " + midFade.alpha() + ")",
                midFade.alpha() > 0.1F && midFade.alpha() < 0.85F);

        // Re-enter item B: alpha must resume smoothly from midFade.alpha() without jumping.
        t += FRAME_NS;
        var resumed = anim.updateHover(t, screen, 106, 100, "B", "itemB", "B", 220, 100);
        assertNotNull("card resumes smoothly", resumed);
        float jump = resumed.alpha() - midFade.alpha();
        assertTrue("resuming mid-fade must not jump abruptly (jump=" + jump + ")",
                jump >= 0.0F && jump < 0.35F);
    }

    private static void screenChangeAndResetClearState() {
        HoverCardAnimator<String> anim = new HoverCardAnimator<>();
        Object screen1 = new Object();
        Object screen2 = new Object();
        long t = 1_000_000_000L;

        for (int i = 0; i < 12; i++) {
            t += FRAME_NS;
            anim.updateHover(t, screen1, 100, 100, "A", "itemA", "A", 160, 100);
        }
        assertTrue("animator reports visible on screen 1", anim.isVisible());

        // Switching screens clears the old card immediately.
        t += FRAME_NS;
        assertNull("new screen must not show stale card from previous screen",
                anim.updateIdle(t, screen2, 100, 100));
        assertTrue("animator no longer visible after screen switch", !anim.isVisible());

        // Explicit reset clears immediately.
        for (int i = 0; i < 12; i++) {
            t += FRAME_NS;
            anim.updateHover(t, screen2, 100, 100, "A", "itemA", "A", 160, 100);
        }
        anim.reset();
        assertTrue("reset clears visibility immediately", !anim.isVisible());
    }

    private static void assertTrue(String message, boolean condition) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void assertNull(String message, Object value) {
        checks++;
        if (value != null) {
            throw new AssertionError(message + " (got " + value + ")");
        }
    }

    private static void assertNotNull(String message, Object value) {
        checks++;
        if (value == null) {
            throw new AssertionError(message);
        }
    }
}
