package com.raidpack.client;

import java.util.Objects;

/**
 * Framerate-independent animation state machine for {@link GlassHoverCard}.
 *
 * <p>Prevents flicker and flash artifacts during rapid mouse sweeps across item
 * grids through four rules:
 * <ol>
 *   <li><b>Velocity-aware cold debounce:</b> when no card is visible, a fast
 *       cursor sweeping over slots will not spawn transient pop-ups; stopping
 *       or hovering slowly reveals the card almost immediately.</li>
 *   <li><b>Session-level visibility:</b> once a card is visible, switching to
 *       another item never resets opacity or replays the entrance scale.</li>
 *   <li><b>Gap grace window:</b> crossing empty cell gaps keeps the card
 *       steady briefly before starting a calm fade-out.</li>
 *   <li><b>Fast-sweep shield:</b> while a card is already open, whipping the
 *       cursor across intermediate slots holds the active card until the
 *       pointer decelerates or dwells on a target.</li>
 * </ol>
 */
final class HoverCardAnimator<T> {
    static final float MAX_FRAME_DT_SEC = 0.05F;
    static final float RESET_GAP_SEC = 0.25F;

    /** Delay before cold-opening when moving slowly or stopped. */
    static final float COLD_SETTLE_SLOW_SEC = 0.025F;
    /** Maximum dwell needed to cold-open while still moving quickly. */
    static final float COLD_SETTLE_FAST_SEC = 0.090F;
    /** Smoothed cursor speed (design px/s) above which cold entry waits. */
    static final float COLD_SPEED_THRESHOLD = 380.0F;

    /** Smoothed cursor speed (design px/s) above which warm item swaps hold briefly. */
    static final float WARM_SWITCH_SPEED_THRESHOLD = 620.0F;
    /** Dwell required to swap while moving above {@link #WARM_SWITCH_SPEED_THRESHOLD}. */
    static final float WARM_FAST_DWELL_SEC = 0.045F;

    /** Duration of the smooth entrance fade/settle. */
    static final float OPEN_DURATION_SEC = 0.115F;
    /** Time the card stays steady over empty gaps before beginning fade-out. */
    static final float HIDE_GRACE_SEC = 0.065F;
    /** Duration of the smooth fade-out once the grace window elapses. */
    static final float CLOSE_DURATION_SEC = 0.095F;
    /** Duration of inner gauge reveals (protection bars, artefact pips) on new content. */
    static final float DETAIL_DURATION_SEC = 0.145F;

    /** Exponential damping rate for card position gliding (1/s). */
    static final float POS_FOLLOW_RATE = 26.0F;
    static final float POS_SNAP_DISTANCE = 0.25F;

    static final float ENTRY_OFFSET_Y = 5.0F;
    static final float EXIT_OFFSET_Y = 3.0F;
    static final float ENTRY_SCALE_MIN = 0.972F;
    static final float EXIT_SCALE_MIN = 0.985F;

    private static final float SPEED_RISE_RATE = 28.0F;
    private static final float SPEED_FALL_RATE = 55.0F;
    private static final float STOP_INSTANT_SPEED = 120.0F;
    private static final float VISIBLE_EPSILON = 0.004F;

    record RenderState<T>(T payload, float x, float y, float alpha,
                          float scale, float offsetY, float detailProgress,
                          boolean settled) {
    }

    private Object lastScreenToken;
    private long lastUpdateNanos;
    private boolean hasPointer;
    private double lastMouseX;
    private double lastMouseY;
    private float smoothedSpeed;

    private T displayedPayload;
    private Object displayedTargetKey;
    private Object displayedContentKey;
    private float currentX;
    private float currentY;
    private float targetX;
    private float targetY;
    private boolean hasPosition;

    /** 0 = hidden, 1 = fully visible. Shared across warm switches. */
    private float visibility;
    private boolean fadingOut;
    private float idleElapsedSec;
    private float detailProgress = 1.0F;

    private Object pendingCandidateKey;
    private float pendingCandidateDwellSec;

    /** Resets all state immediately (screen closed, context menu opened, etc.). */
    void reset() {
        lastScreenToken = null;
        lastUpdateNanos = 0L;
        hasPointer = false;
        smoothedSpeed = 0.0F;
        clearCard();
    }

    boolean isVisible() {
        return displayedPayload != null && visibility > VISIBLE_EPSILON;
    }

    /**
     * Advances the animator on a frame where an item is hovered.
     *
     * @param nowNanos    monotonic timestamp in nanoseconds
     * @param screenToken current screen instance (resets animator on screen switch)
     * @param mouseX      pointer X in design space
     * @param mouseY      pointer Y in design space
     * @param targetKey   identity of the hovered slot/target (content + optional anchor)
     * @param contentKey  semantic identity of the item content (drives inner gauge reveal)
     * @param payload     immutable render request for the hovered card
     * @param desiredX    desired card left X in design space
     * @param desiredY    desired card top Y in design space
     * @return render state, or {@code null} if the card should not be drawn this frame
     */
    RenderState<T> updateHover(long nowNanos, Object screenToken, double mouseX, double mouseY,
                               Object targetKey, Object contentKey, T payload,
                               float desiredX, float desiredY) {
        float dt = advanceClockAndPointer(nowNanos, screenToken, mouseX, mouseY);
        idleElapsedSec = 0.0F;

        boolean cardCurrentlyVisible = displayedPayload != null && visibility > VISIBLE_EPSILON;
        if (!cardCurrentlyVisible) {
            return updateColdHover(dt, targetKey, contentKey, payload, desiredX, desiredY);
        }

        // Card is already open (or mid-fade-out): keep session alive without flashing.
        if (Objects.equals(targetKey, displayedTargetKey)) {
            // Same target: refresh payload/target smoothly, keep detail animation untouched.
            displayedPayload = payload;
            targetX = desiredX;
            targetY = desiredY;
            pendingCandidateKey = null;
            pendingCandidateDwellSec = 0.0F;
        } else {
            boolean fastSweep = smoothedSpeed > WARM_SWITCH_SPEED_THRESHOLD;
            if (!fastSweep) {
                switchDisplayed(targetKey, contentKey, payload, desiredX, desiredY, false);
            } else {
                trackCandidate(targetKey, dt);
                if (pendingCandidateDwellSec >= WARM_FAST_DWELL_SEC) {
                    switchDisplayed(targetKey, contentKey, payload, desiredX, desiredY, false);
                }
                // Otherwise hold displayedPayload & its position steadily — zero fast-sweep flash.
            }
        }

        if (fadingOut) {
            // Re-map visibility from the fade-out curve onto the fade-in curve so
            // reversing mid-fade never causes a single-frame opacity jump.
            float currentAlpha = currentAlpha();
            fadingOut = false;
            visibility = 1.0F - (float) Math.cbrt(1.0F - currentAlpha);
        }
        visibility = Math.min(1.0F, visibility + dt / OPEN_DURATION_SEC);
        advancePosition(dt);
        advanceDetail(dt);
        return buildRenderState();
    }

    /**
     * Advances the animator on a frame where no item is hovered.
     *
     * <p>Bridges brief cell gaps steadily during {@link #HIDE_GRACE_SEC}, then
     * fades out smoothly in place without chasing the cursor.</p>
     */
    RenderState<T> updateIdle(long nowNanos, Object screenToken, double mouseX, double mouseY) {
        float dt = advanceClockAndPointer(nowNanos, screenToken, mouseX, mouseY);
        pendingCandidateKey = null;
        pendingCandidateDwellSec = 0.0F;

        if (displayedPayload == null || visibility <= VISIBLE_EPSILON) {
            clearCard();
            return null;
        }

        idleElapsedSec += dt;
        if (idleElapsedSec < HIDE_GRACE_SEC) {
            // Stay steady across short gaps between slots so moving across a grid never flickers.
            if (!fadingOut && visibility < 1.0F) {
                visibility = Math.min(1.0F, visibility + dt / OPEN_DURATION_SEC);
            }
            advancePosition(dt);
            advanceDetail(dt);
            return buildRenderState();
        }

        if (!fadingOut) {
            float currentAlpha = currentAlpha();
            fadingOut = true;
            visibility = (float) Math.sqrt(currentAlpha);
        }
        visibility = Math.max(0.0F, visibility - dt / CLOSE_DURATION_SEC);
        if (visibility <= VISIBLE_EPSILON) {
            clearCard();
            return null;
        }
        advancePosition(dt);
        advanceDetail(dt);
        return buildRenderState();
    }

    private RenderState<T> updateColdHover(float dt, Object targetKey, Object contentKey,
                                           T payload, float desiredX, float desiredY) {
        trackCandidate(targetKey, dt);
        float requiredDwell = smoothedSpeed > COLD_SPEED_THRESHOLD
                ? COLD_SETTLE_FAST_SEC
                : COLD_SETTLE_SLOW_SEC;
        if (pendingCandidateDwellSec < requiredDwell) {
            return null;
        }
        switchDisplayed(targetKey, contentKey, payload, desiredX, desiredY, true);
        fadingOut = false;
        // Start with a clean first step above zero so the opening frame enters immediately.
        float firstStep = Math.max(dt, 1.0F / 120.0F);
        visibility = Math.min(1.0F, firstStep / OPEN_DURATION_SEC);
        detailProgress = Math.min(1.0F, firstStep / DETAIL_DURATION_SEC);
        return buildRenderState();
    }

    private void trackCandidate(Object targetKey, float dt) {
        if (Objects.equals(targetKey, pendingCandidateKey)) {
            pendingCandidateDwellSec += dt;
        } else {
            pendingCandidateKey = targetKey;
            pendingCandidateDwellSec = dt;
        }
    }

    private void switchDisplayed(Object targetKey, Object contentKey, T payload,
                                 float desiredX, float desiredY, boolean snapPosition) {
        boolean contentChanged = !Objects.equals(contentKey, displayedContentKey);
        displayedPayload = payload;
        displayedTargetKey = targetKey;
        displayedContentKey = contentKey;
        targetX = desiredX;
        targetY = desiredY;
        if (snapPosition || !hasPosition) {
            currentX = desiredX;
            currentY = desiredY;
            hasPosition = true;
        }
        if (contentChanged) {
            detailProgress = 0.0F;
        }
        pendingCandidateKey = null;
        pendingCandidateDwellSec = 0.0F;
    }

    private float advanceClockAndPointer(long nowNanos, Object screenToken, double mouseX, double mouseY) {
        if (lastScreenToken != screenToken) {
            clearCard();
            lastScreenToken = screenToken;
            lastUpdateNanos = nowNanos;
            lastMouseX = mouseX;
            lastMouseY = mouseY;
            hasPointer = true;
            smoothedSpeed = 0.0F;
            return 0.0F;
        }
        if (lastUpdateNanos == 0L) {
            lastUpdateNanos = nowNanos;
            lastMouseX = mouseX;
            lastMouseY = mouseY;
            hasPointer = true;
            smoothedSpeed = 0.0F;
            return 0.0F;
        }
        float rawDt = (nowNanos - lastUpdateNanos) / 1_000_000_000.0F;
        lastUpdateNanos = nowNanos;
        if (rawDt < 0.0F || rawDt > RESET_GAP_SEC) {
            clearCard();
            lastMouseX = mouseX;
            lastMouseY = mouseY;
            hasPointer = true;
            smoothedSpeed = 0.0F;
            return 0.0F;
        }
        float dt = Math.min(MAX_FRAME_DT_SEC, rawDt);
        if (hasPointer && dt > 1.0e-5F) {
            double dx = mouseX - lastMouseX;
            double dy = mouseY - lastMouseY;
            float instantSpeed = (float) (Math.hypot(dx, dy) / dt);
            if (instantSpeed >= smoothedSpeed) {
                float factor = 1.0F - (float) Math.exp(-dt * SPEED_RISE_RATE);
                smoothedSpeed += (instantSpeed - smoothedSpeed) * factor;
            } else {
                // Fast asymmetric decay so stopping after a whip responds immediately.
                if (instantSpeed < STOP_INSTANT_SPEED) {
                    smoothedSpeed *= 0.35F;
                }
                float factor = 1.0F - (float) Math.exp(-dt * SPEED_FALL_RATE);
                smoothedSpeed += (instantSpeed - smoothedSpeed) * factor;
            }
        }
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        hasPointer = true;
        return dt;
    }

    private void advancePosition(float dt) {
        if (!hasPosition) {
            currentX = targetX;
            currentY = targetY;
            hasPosition = true;
            return;
        }
        float dx = targetX - currentX;
        float dy = targetY - currentY;
        if (Math.abs(dx) <= POS_SNAP_DISTANCE && Math.abs(dy) <= POS_SNAP_DISTANCE) {
            currentX = targetX;
            currentY = targetY;
            return;
        }
        float factor = 1.0F - (float) Math.exp(-dt * POS_FOLLOW_RATE);
        currentX += dx * factor;
        currentY += dy * factor;
        if (Math.abs(targetX - currentX) <= POS_SNAP_DISTANCE) {
            currentX = targetX;
        }
        if (Math.abs(targetY - currentY) <= POS_SNAP_DISTANCE) {
            currentY = targetY;
        }
    }

    private void advanceDetail(float dt) {
        if (detailProgress < 1.0F) {
            detailProgress = Math.min(1.0F, detailProgress + dt / DETAIL_DURATION_SEC);
        }
    }

    private float currentAlpha() {
        float t = clamp01(visibility);
        return fadingOut ? t * t : easeOutCubic(t);
    }

    private RenderState<T> buildRenderState() {
        float t = clamp01(visibility);
        float alpha;
        float scale;
        float offsetY;
        if (fadingOut) {
            float eased = t * t;
            alpha = eased;
            scale = EXIT_SCALE_MIN + (1.0F - EXIT_SCALE_MIN) * eased;
            offsetY = (1.0F - eased) * EXIT_OFFSET_Y;
        } else {
            float eased = easeOutCubic(t);
            alpha = eased;
            scale = ENTRY_SCALE_MIN + (1.0F - ENTRY_SCALE_MIN) * eased;
            offsetY = (1.0F - eased) * ENTRY_OFFSET_Y;
        }
        boolean settled = !fadingOut
                && alpha >= 0.999F
                && Math.abs(currentX - targetX) <= POS_SNAP_DISTANCE
                && Math.abs(currentY - targetY) <= POS_SNAP_DISTANCE;
        return new RenderState<>(
                displayedPayload,
                settled ? targetX : currentX,
                settled ? targetY : currentY,
                settled ? 1.0F : alpha,
                settled ? 1.0F : scale,
                settled ? 0.0F : offsetY,
                easeOutCubic(detailProgress),
                settled
        );
    }

    private void clearCard() {
        displayedPayload = null;
        displayedTargetKey = null;
        displayedContentKey = null;
        hasPosition = false;
        visibility = 0.0F;
        fadingOut = false;
        idleElapsedSec = 0.0F;
        detailProgress = 1.0F;
        pendingCandidateKey = null;
        pendingCandidateDwellSec = 0.0F;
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
