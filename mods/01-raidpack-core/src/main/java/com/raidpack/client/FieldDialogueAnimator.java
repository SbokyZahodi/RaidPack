package com.raidpack.client;

import java.util.Arrays;

/**
 * Framerate-independent animation state machine for the windowless
 * {@link FieldDialogueScreen}.
 *
 * <p>Drives smooth entrance and exit of the bottom-third subtitle vignette,
 * cross-dissolve transitions on speech changes, zero-jitter progressive text
 * reveal, staggered option entrances, tactile click confirmation pulses,
 * damped danger-status shakes, and smooth vertical height morphing.</p>
 */
final class FieldDialogueAnimator<P> {
    static final float MAX_FRAME_DT_SEC = 0.05F;
    static final float RESET_GAP_SEC = 0.50F;

    static final float OPEN_DURATION_SEC = 0.24F;
    static final float CLOSE_DURATION_SEC = 0.175F;
    static final float PAGE_OUT_SEC = 0.135F;
    static final float PAGE_IN_DELAY_SEC = 0.080F;
    static final float PAGE_IN_FADE_SEC = 0.19F;

    static final float REVEAL_CHARS_PER_SEC = 150.0F;
    static final float REVEAL_MIN_SEC = 0.10F;
    static final float REVEAL_MAX_SEC = 0.85F;

    static final float STATUS_DELAY_SEC = 0.075F;
    static final float STATUS_FADE_SEC = 0.18F;
    static final float STATUS_SHAKE_SEC = 0.28F;
    static final float STATUS_SHAKE_AMP_PX = 3.5F;

    static final float OPTION_BASE_DELAY_SEC = 0.045F;
    static final float OPTION_STAGGER_SEC = 0.042F;
    static final float OPTION_REVEAL_SEC = 0.185F;
    static final float CLICK_PULSE_SEC = 0.22F;

    static final float ENTRY_SLIDE_PX = 8.0F;
    static final float EXIT_SLIDE_PX = 7.0F;
    static final float PAGE_OUT_SLIDE_PX = -5.0F;
    static final float PAGE_IN_SLIDE_PX = 5.5F;
    static final float OPTION_STAGGER_SLIDE_PX = 4.5F;

    private static final float HEIGHT_FOLLOW_RATE = 15.0F;
    private static final float HOVER_RATE = 22.0F;
    private static final float SNAP_EPSILON = 0.12F;
    private static final float VISIBLE_EPSILON = 0.004F;

    record RenderState<P>(
            P current,
            float screenAlpha,
            float screenOffsetY,
            float displayHeight,
            boolean closing,
            boolean closeFinished,
            P outgoing,
            float outgoingAlpha,
            float outgoingOffsetY,
            int outgoingClickedIndex,
            float outgoingClickPulse,
            float incomingAlpha,
            float incomingOffsetY,
            float revealedChars,
            int totalBodyChars,
            float statusAlpha,
            float statusOffsetX,
            float statusOffsetY,
            float pageElapsedSec,
            int clickedOptionIndex,
            float clickPulse,
            float[] optionHover,
            boolean acceptingInput
    ) {
        boolean isRevealing() {
            return totalBodyChars > 0 && revealedChars < totalBodyChars - 0.01F;
        }

        float optionReveal(int index) {
            if (closing) {
                return 1.0F;
            }
            float start = OPTION_BASE_DELAY_SEC + Math.max(0, index) * OPTION_STAGGER_SEC;
            return easeOutCubic((pageElapsedSec - start) / OPTION_REVEAL_SEC);
        }

        float optionOffsetY(int index) {
            return (1.0F - optionReveal(index)) * OPTION_STAGGER_SLIDE_PX;
        }

        float optionHoverAt(int index) {
            return index >= 0 && index < optionHover.length ? optionHover[index] : 0.0F;
        }

        float optionClickPulseAt(int index) {
            return index == clickedOptionIndex ? clickPulse : 0.0F;
        }

        float optionDimFactor(int index) {
            if (clickedOptionIndex < 0 || index == clickedOptionIndex) {
                return 1.0F;
            }
            float strength = closing ? 1.0F : clickPulse;
            return 1.0F - 0.52F * strength;
        }
    }

    private long lastUpdateNanos;
    private boolean opened;
    private boolean closing;
    private boolean closeFinished;
    private float screenVisibility;

    private P current;
    private int currentBodyChars;
    private int currentOptionCount;
    private float targetHeight;
    private float displayHeight;

    private float pageElapsedSec;
    private boolean revealSkipped;

    private float statusElapsedSec;
    private boolean statusDangerShake;

    private P outgoing;
    private float outgoingElapsedSec;
    private int outgoingClickedIndex = -1;
    private float outgoingClickAgeSec;

    private int clickedOptionIndex = -1;
    private float clickElapsedSec;
    private float[] optionHover = new float[0];

    void open(long nowNanos, P initialPage, int bodyChars, int optionCount,
              float contentHeight, boolean statusDanger) {
        this.lastUpdateNanos = nowNanos;
        this.opened = true;
        this.closing = false;
        this.closeFinished = false;
        this.screenVisibility = 0.0F;
        this.current = initialPage;
        this.currentBodyChars = Math.max(0, bodyChars);
        this.currentOptionCount = Math.max(0, optionCount);
        this.targetHeight = Math.max(1.0F, contentHeight);
        this.displayHeight = this.targetHeight;
        this.pageElapsedSec = 0.0F;
        this.revealSkipped = false;
        this.statusElapsedSec = 0.0F;
        this.statusDangerShake = statusDanger;
        this.outgoing = null;
        this.outgoingElapsedSec = 0.0F;
        this.outgoingClickedIndex = -1;
        this.outgoingClickAgeSec = 0.0F;
        this.clickedOptionIndex = -1;
        this.clickElapsedSec = 0.0F;
        this.optionHover = new float[this.currentOptionCount];
    }

    /**
     * Updates the active page when the server sends a fresh dialogue state for
     * the same speaker. Speech changes cross-dissolve from the outgoing page;
     * status-only changes keep the speech steady and animate the status line.
     */
    void transitionTo(long nowNanos, P nextPage, int bodyChars, int optionCount,
                      float contentHeight, boolean bodyChanged, boolean statusChanged,
                      boolean statusDanger) {
        if (!opened) {
            open(nowNanos, nextPage, bodyChars, optionCount, contentHeight, statusDanger);
            return;
        }
        advanceClock(nowNanos);
        if (closing) {
            float currentAlpha = currentScreenAlpha();
            closing = false;
            closeFinished = false;
            screenVisibility = 1.0F - (float) Math.cbrt(1.0F - currentAlpha);
        }
        this.targetHeight = Math.max(1.0F, contentHeight);

        if (bodyChanged) {
            this.outgoing = this.current;
            this.outgoingElapsedSec = 0.0F;
            this.outgoingClickedIndex = this.clickedOptionIndex;
            this.outgoingClickAgeSec = this.clickedOptionIndex >= 0 ? this.clickElapsedSec : 0.0F;

            this.current = nextPage;
            this.currentBodyChars = Math.max(0, bodyChars);
            this.currentOptionCount = Math.max(0, optionCount);
            this.pageElapsedSec = this.outgoing != null ? -PAGE_IN_DELAY_SEC : 0.0F;
            this.revealSkipped = false;
            this.statusElapsedSec = this.pageElapsedSec;
            this.statusDangerShake = statusDanger;
            this.clickedOptionIndex = -1;
            this.clickElapsedSec = 0.0F;
            this.optionHover = new float[this.currentOptionCount];
        } else {
            this.current = nextPage;
            this.currentBodyChars = Math.max(0, bodyChars);
            this.currentOptionCount = Math.max(0, optionCount);
            if (this.optionHover.length != this.currentOptionCount) {
                this.optionHover = Arrays.copyOf(this.optionHover, this.currentOptionCount);
            }
            if (this.clickedOptionIndex >= this.currentOptionCount) {
                this.clickedOptionIndex = -1;
            }
            if (statusChanged) {
                this.statusElapsedSec = 0.0F;
                this.statusDangerShake = statusDanger;
                // Clear click dim when the server refreshes the same page with a refusal/status.
                this.clickedOptionIndex = -1;
            }
        }
    }

    void updateTargetHeight(float contentHeight) {
        if (!opened) {
            return;
        }
        float clamped = Math.max(1.0F, contentHeight);
        this.targetHeight = clamped;
        if (this.displayHeight <= 0.0F) {
            this.displayHeight = clamped;
        }
    }

    void onOptionClicked(long nowNanos, int optionIndex) {
        if (!opened || closing || optionIndex < 0 || optionIndex >= currentOptionCount) {
            return;
        }
        advanceClock(nowNanos);
        this.clickedOptionIndex = optionIndex;
        this.clickElapsedSec = 0.0F;
        if (optionIndex < optionHover.length) {
            optionHover[optionIndex] = Math.max(optionHover[optionIndex], 0.85F);
        }
    }

    /** Immediately completes the progressive text reveal for the current page. */
    boolean skipReveal() {
        if (!opened || closing || revealSkipped) {
            return false;
        }
        if (computeRevealedChars() < currentBodyChars - 0.01F) {
            revealSkipped = true;
            return true;
        }
        return false;
    }

    /** Triggers a smooth downward fade-out before the screen actually closes. */
    void beginClose(long nowNanos) {
        if (!opened || closing) {
            return;
        }
        advanceClock(nowNanos);
        float currentAlpha = currentScreenAlpha();
        closing = true;
        screenVisibility = (float) Math.sqrt(clamp01(currentAlpha));
        if (screenVisibility <= VISIBLE_EPSILON) {
            screenVisibility = 0.0F;
            closeFinished = true;
        }
    }

    boolean isClosing() {
        return closing;
    }

    boolean isCloseFinished() {
        return closeFinished;
    }

    boolean isAcceptingInput() {
        return opened && !closing && easeOutCubic(pageElapsedSec / PAGE_IN_FADE_SEC) >= 0.35F;
    }

    RenderState<P> update(long nowNanos, int focusedOptionIndex) {
        float dt = advanceClock(nowNanos);
        if (!opened || current == null) {
            return null;
        }

        if (closing) {
            float step = Math.max(dt, 1.0F / 240.0F);
            screenVisibility = Math.max(0.0F, screenVisibility - step / CLOSE_DURATION_SEC);
            if (screenVisibility <= VISIBLE_EPSILON) {
                screenVisibility = 0.0F;
                closeFinished = true;
            }
            if (clickedOptionIndex >= 0) {
                clickElapsedSec += dt;
            }
        } else {
            float step = screenVisibility == 0.0F ? Math.max(dt, 1.0F / 120.0F) : dt;
            screenVisibility = Math.min(1.0F, screenVisibility + step / OPEN_DURATION_SEC);
            pageElapsedSec += step;
            statusElapsedSec += step;
            if (clickedOptionIndex >= 0) {
                clickElapsedSec += dt;
            }
            if (outgoing != null) {
                outgoingElapsedSec += step;
                if (outgoingClickedIndex >= 0) {
                    outgoingClickAgeSec += step;
                }
                if (outgoingElapsedSec >= PAGE_OUT_SEC) {
                    outgoing = null;
                    outgoingClickedIndex = -1;
                }
            }
        }

        displayHeight = approachSnap(displayHeight, targetHeight, dt, HEIGHT_FOLLOW_RATE);

        int hoverTarget = closing ? clickedOptionIndex : focusedOptionIndex;
        for (int i = 0; i < optionHover.length; i++) {
            float target = (i == hoverTarget) ? 1.0F : 0.0F;
            optionHover[i] = approachExp(optionHover[i], target, dt, HOVER_RATE);
            if (Math.abs(optionHover[i] - target) < 0.005F) {
                optionHover[i] = target;
            }
        }

        return buildRenderState();
    }

    private RenderState<P> buildRenderState() {
        float screenAlpha = currentScreenAlpha();
        float screenOffsetY = closing
                ? (1.0F - screenAlpha) * EXIT_SLIDE_PX
                : (1.0F - screenAlpha) * ENTRY_SLIDE_PX;

        float outAlpha = 0.0F;
        float outOffsetY = 0.0F;
        float outClickPulse = 0.0F;
        if (outgoing != null) {
            float outT = clamp01(outgoingElapsedSec / PAGE_OUT_SEC);
            float inv = 1.0F - outT;
            outAlpha = inv * inv;
            outOffsetY = easeOutQuad(outT) * PAGE_OUT_SLIDE_PX;
            outClickPulse = outgoingClickedIndex >= 0 ? clickPulseAt(outgoingClickAgeSec) : 0.0F;
        }

        float inAlpha = closing ? 1.0F : easeOutCubic(pageElapsedSec / PAGE_IN_FADE_SEC);
        float inOffsetY = closing ? 0.0F : (1.0F - inAlpha) * PAGE_IN_SLIDE_PX;

        float revealed = computeRevealedChars();

        float statusFade = closing
                ? 1.0F
                : easeOutCubic((statusElapsedSec - STATUS_DELAY_SEC) / STATUS_FADE_SEC);
        float statusOffsetY = closing ? 0.0F : (1.0F - statusFade) * 3.0F;
        float statusOffsetX = 0.0F;
        if (!closing && statusDangerShake && statusElapsedSec >= 0.0F && statusElapsedSec < STATUS_SHAKE_SEC) {
            float st = clamp01(statusElapsedSec / STATUS_SHAKE_SEC);
            float decay = (1.0F - st) * (1.0F - st);
            statusOffsetX = (float) Math.sin(st * Math.PI * 5.0D) * decay * STATUS_SHAKE_AMP_PX;
        }

        float activeClickPulse = clickedOptionIndex >= 0 ? clickPulseAt(clickElapsedSec) : 0.0F;
        boolean acceptingInput = !closing && inAlpha >= 0.35F;

        return new RenderState<>(
                current,
                screenAlpha,
                screenOffsetY,
                displayHeight,
                closing,
                closeFinished,
                outgoing,
                outAlpha,
                outOffsetY,
                outgoingClickedIndex,
                outClickPulse,
                inAlpha,
                inOffsetY,
                revealed,
                currentBodyChars,
                statusFade,
                statusOffsetX,
                statusOffsetY,
                pageElapsedSec,
                clickedOptionIndex,
                activeClickPulse,
                Arrays.copyOf(optionHover, optionHover.length),
                acceptingInput
        );
    }

    private float computeRevealedChars() {
        if (currentBodyChars <= 0) {
            return 0.0F;
        }
        if (revealSkipped || closing) {
            return currentBodyChars;
        }
        if (pageElapsedSec <= 0.0F) {
            return 0.0F;
        }
        float duration = Math.max(REVEAL_MIN_SEC,
                Math.min(REVEAL_MAX_SEC, currentBodyChars / REVEAL_CHARS_PER_SEC));
        float progress = clamp01(pageElapsedSec / duration);
        // Gentle deceleration near the very end so long sentences settle naturally.
        float eased = progress + 0.18F * progress * (1.0F - progress);
        return Math.min(currentBodyChars, eased * currentBodyChars);
    }

    private float currentScreenAlpha() {
        float t = clamp01(screenVisibility);
        return closing ? t * t : easeOutCubic(t);
    }

    private float advanceClock(long nowNanos) {
        if (lastUpdateNanos == 0L) {
            lastUpdateNanos = nowNanos;
            return 0.0F;
        }
        float rawDt = (nowNanos - lastUpdateNanos) / 1_000_000_000.0F;
        lastUpdateNanos = nowNanos;
        if (rawDt < 0.0F) {
            return 0.0F;
        }
        if (rawDt > RESET_GAP_SEC) {
            return MAX_FRAME_DT_SEC;
        }
        return Math.min(MAX_FRAME_DT_SEC, rawDt);
    }

    static float clickPulseAt(float elapsedSec) {
        if (elapsedSec < 0.0F || elapsedSec >= CLICK_PULSE_SEC) {
            return 0.0F;
        }
        float t = clamp01(elapsedSec / CLICK_PULSE_SEC);
        // Instant attack (~25 ms) followed by smooth ease-out decay.
        if (t < 0.12F) {
            return easeOutQuad(t / 0.12F);
        }
        float tail = (t - 0.12F) / 0.88F;
        float inv = 1.0F - tail;
        return inv * inv;
    }

    private static float approachSnap(float current, float target, float dt, float rate) {
        float delta = target - current;
        if (Math.abs(delta) <= SNAP_EPSILON) {
            return target;
        }
        float next = current + delta * (1.0F - (float) Math.exp(-dt * rate));
        return Math.abs(target - next) <= SNAP_EPSILON ? target : next;
    }

    private static float approachExp(float current, float target, float dt, float rate) {
        return current + (target - current) * (1.0F - (float) Math.exp(-dt * rate));
    }

    static float easeOutCubic(float t) {
        float inv = 1.0F - clamp01(t);
        return 1.0F - inv * inv * inv;
    }

    static float easeOutQuad(float t) {
        float inv = 1.0F - clamp01(t);
        return 1.0F - inv * inv;
    }

    static float clamp01(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }
}
