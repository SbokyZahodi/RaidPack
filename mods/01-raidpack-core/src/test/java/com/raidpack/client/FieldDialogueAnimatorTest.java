package com.raidpack.client;

/**
 * Pure state-machine checks for {@link FieldDialogueAnimator}: verifies smooth
 * entrance, zero-jitter progressive text reveal and skip, staggered options,
 * click pulse preserved across page cross-dissolve, status-only danger shake,
 * height morphing, hover interpolation, and smooth close fade-out.
 */
public final class FieldDialogueAnimatorTest {
    private static final long FRAME_NS = 16_666_667L; // ~60 FPS
    private static int checks;

    public static void main(String[] args) {
        openEntranceRevealsTextAndOptionsSmoothly();
        skipRevealFinishesInstantly();
        clickFeedbackSurvivesSpeechTransitionAndMorphsHeight();
        statusOnlyUpdateKeepsBodyAndShakesOnDanger();
        hoverGlidesSmoothlyBetweenOptions();
        closingFadesOutCleanlyAndCanCancelOnNewPage();
        System.out.println("Field dialogue animator: " + checks + " checks passed (no Minecraft started).");
    }

    private static void openEntranceRevealsTextAndOptionsSmoothly() {
        FieldDialogueAnimator<String> anim = new FieldDialogueAnimator<>();
        long t = 1_000_000_000L;
        anim.open(t, "intro", 120, 3, 148.0F, false);

        var first = anim.update(t, -1);
        assertNotNull("first open frame renders", first);
        assertTrue("screen starts partially visible", first.screenAlpha() > 0.0F && first.screenAlpha() < 0.75F);
        assertTrue("screen enters with subtle upward slide", first.screenOffsetY() > 0.0F);
        assertTrue("body text starts revealing progressively", first.isRevealing());
        assertTrue("option 0 starts ahead of option 2", first.optionReveal(0) >= first.optionReveal(2));

        float prevAlpha = first.screenAlpha();
        float prevChars = first.revealedChars();
        FieldDialogueAnimator.RenderState<String> state = first;
        for (int i = 0; i < 65; i++) {
            t += FRAME_NS;
            state = anim.update(t, -1);
            assertNotNull("dialogue stays active", state);
            assertTrue("screen alpha increases monotonically", state.screenAlpha() >= prevAlpha - 1e-5F);
            assertTrue("revealed chars increase monotonically", state.revealedChars() >= prevChars - 1e-4F);
            prevAlpha = state.screenAlpha();
            prevChars = state.revealedChars();
        }
        assertTrue("screen reaches full alpha", state.screenAlpha() >= 0.999F);
        assertTrue("body finishes revealing", !state.isRevealing() && state.revealedChars() == 120.0F);
        assertTrue("all options fully revealed", state.optionReveal(2) >= 0.999F);
        assertTrue("input accepted after settle", state.acceptingInput() && anim.isAcceptingInput());
    }

    private static void skipRevealFinishesInstantly() {
        FieldDialogueAnimator<String> anim = new FieldDialogueAnimator<>();
        long t = 2_000_000_000L;
        anim.open(t, "intro", 200, 3, 150.0F, false);
        t += FRAME_NS * 3;
        var mid = anim.update(t, -1);
        assertTrue("still revealing before skip", mid.isRevealing());
        assertTrue("skipReveal reports change", anim.skipReveal());
        assertTrue("second skipReveal is no-op", !anim.skipReveal());

        t += FRAME_NS;
        var after = anim.update(t, -1);
        assertTrue("body is completely revealed after skip", !after.isRevealing() && after.revealedChars() == 200.0F);
    }

    private static void clickFeedbackSurvivesSpeechTransitionAndMorphsHeight() {
        FieldDialogueAnimator<String> anim = new FieldDialogueAnimator<>();
        long t = 3_000_000_000L;
        anim.open(t, "intro", 100, 3, 160.0F, false);
        for (int i = 0; i < 30; i++) {
            t += FRAME_NS;
            anim.update(t, 1);
        }

        // Click option 1 ("details"), then server replies on the next frame with a shorter page.
        anim.onOptionClicked(t, 1);
        t += FRAME_NS;
        var clicked = anim.update(t, 1);
        assertTrue("clicked option has active pulse", clicked.optionClickPulseAt(1) > 0.5F);
        assertTrue("unselected options gently dim", clicked.optionDimFactor(0) < 0.85F && clicked.optionDimFactor(1) == 1.0F);

        anim.transitionTo(t, "details", 70, 2, 110.0F, true, false, false);
        t += FRAME_NS;
        var midSwap = anim.update(t, -1);
        assertTrue("outgoing snapshot is kept for cross-dissolve", "intro".equals(midSwap.outgoing()));
        assertTrue("outgoing preserves clicked option index", midSwap.outgoingClickedIndex() == 1);
        assertTrue("outgoing preserves click pulse", midSwap.outgoingClickPulse() > 0.2F);
        assertTrue("outgoing drifts slightly upward", midSwap.outgoingOffsetY() < 0.0F);
        assertTrue("incoming waits briefly before fading in", midSwap.incomingAlpha() == 0.0F);
        assertTrue("height morphs smoothly rather than snapping",
                midSwap.displayHeight() < 160.0F && midSwap.displayHeight() > 110.0F);

        // Advance through the cross-dissolve and height settle.
        FieldDialogueAnimator.RenderState<String> afterSwap = midSwap;
        for (int i = 0; i < 40; i++) {
            t += FRAME_NS;
            afterSwap = anim.update(t, -1);
        }
        assertTrue("outgoing clears after dissolve", afterSwap.outgoing() == null);
        assertTrue("incoming page is active and opaque", "details".equals(afterSwap.current()) && afterSwap.incomingAlpha() >= 0.99F);
        assertTrue("height settles on new target", Math.abs(afterSwap.displayHeight() - 110.0F) < 0.5F);
    }

    private static void statusOnlyUpdateKeepsBodyAndShakesOnDanger() {
        FieldDialogueAnimator<String> anim = new FieldDialogueAnimator<>();
        long t = 4_000_000_000L;
        anim.open(t, "pageA", 90, 2, 130.0F, false);
        for (int i = 0; i < 60; i++) {
            t += FRAME_NS;
            anim.update(t, -1);
        }
        assertTrue("body already revealed", !anim.update(t, -1).isRevealing());

        // Same body, but danger status arrives (e.g. backpack full / missing parts).
        anim.transitionTo(t, "pageA_err", 90, 2, 142.0F, false, true, true);
        boolean sawShake = false;
        for (int i = 0; i < 18; i++) {
            t += FRAME_NS;
            var s = anim.update(t, -1);
            assertTrue("body does not re-type on status-only update", !s.isRevealing() && s.outgoing() == null);
            if (Math.abs(s.statusOffsetX()) > 0.2F) {
                sawShake = true;
            }
        }
        assertTrue("danger status plays horizontal attention shake", sawShake);
    }

    private static void hoverGlidesSmoothlyBetweenOptions() {
        FieldDialogueAnimator<String> anim = new FieldDialogueAnimator<>();
        long t = 5_000_000_000L;
        anim.open(t, "intro", 60, 3, 140.0F, false);
        for (int i = 0; i < 20; i++) {
            t += FRAME_NS;
            anim.update(t, -1);
        }
        t += FRAME_NS;
        var h1 = anim.update(t, 0);
        assertTrue("hover rises smoothly without snapping to 1 in one frame",
                h1.optionHoverAt(0) > 0.05F && h1.optionHoverAt(0) < 0.9F);
        for (int i = 0; i < 20; i++) {
            t += FRAME_NS;
            h1 = anim.update(t, 0);
        }
        assertTrue("hover settles near 1", h1.optionHoverAt(0) >= 0.99F);
        t += FRAME_NS;
        var h2 = anim.update(t, 2);
        assertTrue("previous hover decays while new hover rises",
                h2.optionHoverAt(0) < 0.99F && h2.optionHoverAt(2) > 0.05F);
    }

    private static void closingFadesOutCleanlyAndCanCancelOnNewPage() {
        FieldDialogueAnimator<String> anim = new FieldDialogueAnimator<>();
        long t = 6_000_000_000L;
        anim.open(t, "intro", 80, 2, 130.0F, false);
        for (int i = 0; i < 25; i++) {
            t += FRAME_NS;
            anim.update(t, 0);
        }
        anim.onOptionClicked(t, 0);
        anim.beginClose(t);
        t += FRAME_NS * 2;
        var midClose = anim.update(t, -1);
        assertTrue("closing lowers screen alpha", midClose.closing() && midClose.screenAlpha() < 0.95F && !midClose.closeFinished());

        // Mid-close fresh packet should cancel close smoothly.
        anim.transitionTo(t, "followUp", 50, 1, 100.0F, true, false, false);
        assertTrue("transition cancels closing", !anim.isClosing() && !anim.isCloseFinished());

        // Now close all the way to completion.
        anim.beginClose(t);
        FieldDialogueAnimator.RenderState<String> end = null;
        for (int i = 0; i < 20; i++) {
            t += FRAME_NS;
            end = anim.update(t, -1);
            if (end.closeFinished()) {
                break;
            }
        }
        assertNotNull("final close frame present", end);
        assertTrue("closing finishes cleanly", end.closeFinished() && anim.isCloseFinished());
    }

    private static void assertNotNull(String message, Object value) {
        if (value == null) {
            throw new AssertionError(message);
        }
        checks++;
    }

    private static void assertTrue(String message, boolean condition) {
        if (!condition) {
            throw new AssertionError(message);
        }
        checks++;
    }
}
