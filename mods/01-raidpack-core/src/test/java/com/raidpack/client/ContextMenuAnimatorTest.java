package com.raidpack.client;

/**
 * Pure state-machine checks for {@link ContextMenuAnimator}: verifies smooth
 * opening, staggered row reveal, sliding hover highlight, geometry morphing
 * into the stack-split chooser, and snapshot-backed fade-out on close.
 */
public final class ContextMenuAnimatorTest {
    private static final long FRAME_NS = 16_666_667L; // ~60 FPS
    private static int checks;

    public static void main(String[] args) {
        openSettlesSmoothlyWithRowStagger();
        flippedOpenSlidesFromBottomEdge();
        slidingHoverTracksRowsAndDangerMix();
        morphingToSplitChooserInterpolatesBounds();
        closingMidOpenIsContinuousAndFadesOut();
        resetClearsStateImmediately();
        System.out.println("Context menu animator: " + checks + " checks passed (no Minecraft started).");
    }

    private static void openSettlesSmoothlyWithRowStagger() {
        ContextMenuAnimator<String> anim = new ContextMenuAnimator<>();
        long t = 1_000_000_000L;
        anim.open(t, "actions", 200, 150, 100, 70, false, false, 3);

        var first = anim.update(t, -1, 0, 19, false);
        assertNotNull("first open frame must render immediately", first);
        assertTrue("alpha starts partially transparent", first.alpha() > 0.0F && first.alpha() < 0.75F);
        assertTrue("scale starts below 1", first.scale() >= ContextMenuAnimator.ENTRY_SCALE_MIN && first.scale() < 1.0F);
        assertTrue("non-flipped menu enters from slightly above", first.offsetY() < 0.0F);
        assertTrue("row 0 reveals ahead of row 2", first.rowReveal(0) >= first.rowReveal(2));

        float prevAlpha = first.alpha();
        ContextMenuAnimator.RenderState<String> state = first;
        for (int i = 0; i < 12; i++) {
            t += FRAME_NS;
            state = anim.update(t, -1, 0, 19, false);
            assertNotNull("menu remains visible while open", state);
            assertTrue("alpha increases monotonically", state.alpha() >= prevAlpha - 1e-5F);
            prevAlpha = state.alpha();
        }
        assertTrue("menu reaches settled state", state.settled());
        assertTrue("settled alpha is 1", state.alpha() == 1.0F);
        assertTrue("settled scale is 1", state.scale() == 1.0F);
        assertTrue("settled offsetY is 0", state.offsetY() == 0.0F);
        assertTrue("all rows fully revealed once settled", state.rowReveal(2) >= 0.999F);
    }

    private static void flippedOpenSlidesFromBottomEdge() {
        ContextMenuAnimator<String> anim = new ContextMenuAnimator<>();
        long t = 2_000_000_000L;
        anim.open(t, "actions", 700, 420, 100, 70, true, true, 2);

        var first = anim.update(t, -1, 0, 19, false);
        assertNotNull("flipped menu opens immediately", first);
        assertTrue("flippedX preserved", first.flippedX());
        assertTrue("flippedY preserved", first.flippedY());
        assertTrue("bottom-anchored menu enters from slightly below", first.offsetY() > 0.0F);
        assertTrue("staggered row enters from below when flippedY", first.rowOffsetY(1) > 0.0F);
    }

    private static void slidingHoverTracksRowsAndDangerMix() {
        ContextMenuAnimator<String> anim = new ContextMenuAnimator<>();
        long t = 3_000_000_000L;
        anim.open(t, "actions", 200, 150, 100, 70, false, false, 3);
        for (int i = 0; i < 10; i++) {
            t += FRAME_NS;
            anim.update(t, -1, 0, 19, false);
        }

        // Hover row 0 (safe): snaps Y on cold hover entry and fades in.
        t += FRAME_NS;
        var row0 = anim.update(t, 0, 4.0F, 19.0F, false);
        assertNotNull("state present on hover", row0);
        assertTrue("cold hover snaps directly to row 0 Y", Math.abs(row0.hoverY() - 4.0F) < 0.01F);
        assertTrue("hover fades in", row0.hoverAlpha() > 0.1F);
        assertTrue("safe row danger mix stays 0", row0.hoverDangerMix() < 0.01F);

        for (int i = 0; i < 6; i++) {
            t += FRAME_NS;
            row0 = anim.update(t, 0, 4.0F, 19.0F, false);
        }
        assertTrue("row 0 hover progress approaches 1", row0.rowHoverAt(0) > 0.85F);

        // Move to row 2 (danger, Y=47): highlight glides instead of teleporting.
        t += FRAME_NS;
        var moving = anim.update(t, 2, 47.0F, 19.0F, true);
        assertTrue("hover highlight glides smoothly between rows",
                moving.hoverY() > 4.0F && moving.hoverY() < 47.0F);
        assertTrue("danger tint blends smoothly",
                moving.hoverDangerMix() > 0.0F && moving.hoverDangerMix() < 1.0F);

        for (int i = 0; i < 18; i++) {
            t += FRAME_NS;
            moving = anim.update(t, 2, 47.0F, 19.0F, true);
        }
        assertTrue("hover settles on row 2", Math.abs(moving.hoverY() - 47.0F) < 0.2F);
        assertTrue("danger tint reaches danger", moving.hoverDangerMix() > 0.95F);
        assertTrue("row 0 hover decays back toward 0", moving.rowHoverAt(0) < 0.05F);
        assertTrue("row 2 hover reaches 1", moving.rowHoverAt(2) > 0.95F);
    }

    private static void morphingToSplitChooserInterpolatesBounds() {
        ContextMenuAnimator<String> anim = new ContextMenuAnimator<>();
        long t = 4_000_000_000L;
        anim.open(t, "actions", 200, 150, 98, 70, false, false, 3);
        for (int i = 0; i < 10; i++) {
            t += FRAME_NS;
            anim.update(t, -1, 0, 19, false);
        }

        anim.setTargets("split", 190, 146, 128, 76, true, 0);
        t += FRAME_NS;
        var mid = anim.update(t, -1, 0, 19, false);
        assertNotNull("morph frame renders", mid);
        assertTrue("width morphs gradually toward 128", mid.width() > 98.0F && mid.width() < 128.0F);
        assertTrue("height morphs gradually toward 76", mid.height() > 70.0F && mid.height() < 76.0F);
        assertTrue("modeBlend starts transitioning", mid.modeBlend() > 0.0F && mid.modeBlend() < 1.0F);
        assertTrue("not settled mid-morph", !mid.settled());

        ContextMenuAnimator.RenderState<String> state = mid;
        for (int i = 0; i < 18; i++) {
            t += FRAME_NS;
            state = anim.update(t, -1, 0, 19, false);
        }
        assertTrue("morph settles on split targets", state.settled());
        assertTrue("width settled at 128", Math.abs(state.width() - 128.0F) < 0.01F);
        assertTrue("height settled at 76", Math.abs(state.height() - 76.0F) < 0.01F);
        assertTrue("modeBlend reaches 1", state.modeBlend() >= 0.999F);
    }

    private static void closingMidOpenIsContinuousAndFadesOut() {
        ContextMenuAnimator<String> anim = new ContextMenuAnimator<>();
        long t = 5_000_000_000L;
        anim.open(t, "snap", 200, 150, 100, 70, false, false, 3);
        ContextMenuAnimator.RenderState<String> opening = null;
        for (int i = 0; i < 3; i++) {
            t += FRAME_NS;
            opening = anim.update(t, 0, 4.0F, 19.0F, false);
        }
        assertNotNull("mid-open state exists", opening);
        float alphaBeforeClose = opening.alpha();

        anim.close(t);
        assertTrue("closing keeps visibility alive during fade", anim.isVisible());
        t += FRAME_NS;
        var firstClosing = anim.update(t, -1, 0, 19, false);
        assertNotNull("first closing frame still renders snapshot", firstClosing);
        assertTrue("snapshot preserved while closing", "snap".equals(firstClosing.snapshot()));
        assertTrue("closing alpha decreases without upward jump",
                firstClosing.alpha() <= alphaBeforeClose + 1e-4F);

        ContextMenuAnimator.RenderState<String> state = firstClosing;
        for (int i = 0; i < 12 && state != null; i++) {
            t += FRAME_NS;
            state = anim.update(t, -1, 0, 19, false);
        }
        assertNull("popup disappears completely after close duration", state);
        assertTrue("animator reports not visible after fade", !anim.isVisible());
    }

    private static void resetClearsStateImmediately() {
        ContextMenuAnimator<String> anim = new ContextMenuAnimator<>();
        long t = 6_000_000_000L;
        anim.open(t, "snap", 200, 150, 100, 70, false, false, 2);
        anim.update(t, -1, 0, 19, false);
        anim.reset();
        assertTrue("reset clears visibility", !anim.isVisible());
        assertNull("reset returns null state", anim.update(t + FRAME_NS, -1, 0, 19, false));
    }

    private static void assertTrue(String message, boolean condition) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void assertNotNull(String message, Object value) {
        checks++;
        if (value == null) {
            throw new AssertionError(message);
        }
    }

    private static void assertNull(String message, Object value) {
        checks++;
        if (value != null) {
            throw new AssertionError(message + " (got " + value + ")");
        }
    }
}
