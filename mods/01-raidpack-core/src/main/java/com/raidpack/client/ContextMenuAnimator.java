package com.raidpack.client;

import java.util.Arrays;

/**
 * Framerate-independent animation state machine for the inventory context popup.
 *
 * <p>Drives smooth entrance from the click origin, staggered row reveals, a
 * sliding hover highlight across action rows, smooth geometry morphing when
 * switching into the stack-split chooser, and a quick fade-out using the last
 * rendered snapshot after the menu closes.</p>
 */
final class ContextMenuAnimator<T> {
    static final float MAX_FRAME_DT_SEC = 0.05F;
    static final float RESET_GAP_SEC = 0.35F;

    static final float OPEN_DURATION_SEC = 0.125F;
    static final float CLOSE_DURATION_SEC = 0.085F;
    static final float ROW_STAGGER_SEC = 0.018F;
    static final float ROW_REVEAL_SEC = 0.105F;
    static final float MODE_BLEND_SEC = 0.115F;

    static final float ENTRY_SCALE_MIN = 0.94F;
    static final float EXIT_SCALE_MIN = 0.965F;
    static final float ENTRY_SLIDE_PX = 4.0F;
    static final float EXIT_SLIDE_PX = 2.5F;
    static final float ROW_STAGGER_SLIDE_PX = 2.5F;

    private static final float MORPH_RATE = 30.0F;
    private static final float HOVER_SLIDE_RATE = 34.0F;
    private static final float HOVER_FADE_IN_RATE = 28.0F;
    private static final float HOVER_FADE_OUT_RATE = 22.0F;
    private static final float HOVER_COLOR_RATE = 24.0F;
    private static final float ROW_HOVER_RATE = 26.0F;
    private static final float SNAP_EPSILON = 0.15F;
    private static final float VISIBLE_EPSILON = 0.004F;

    record RenderState<T>(T snapshot, float x, float y, float width, float height,
                          float alpha, float scale, float offsetY,
                          boolean flippedX, boolean flippedY, boolean closing,
                          float openElapsedSec, float modeBlend,
                          float hoverY, float hoverHeight, float hoverAlpha, float hoverDangerMix,
                          float[] rowHover, boolean settled) {
        float rowReveal(int index) {
            if (closing) {
                return 1.0F;
            }
            float start = Math.max(0, index) * ROW_STAGGER_SEC;
            float t = clamp01((openElapsedSec - start) / ROW_REVEAL_SEC);
            return easeOutCubic(t);
        }

        float rowOffsetY(int index) {
            float reveal = rowReveal(index);
            float dir = flippedY ? 1.0F : -1.0F;
            return dir * (1.0F - reveal) * ROW_STAGGER_SLIDE_PX;
        }

        float rowHoverAt(int index) {
            return index >= 0 && index < rowHover.length ? rowHover[index] : 0.0F;
        }
    }

    private long lastUpdateNanos;
    private T snapshot;
    private boolean open;
    private boolean closing;

    private float visibility;
    private float openElapsedSec;
    private float modeBlend;
    private boolean splitMode;

    private boolean flippedX;
    private boolean flippedY;

    private float currentX;
    private float currentY;
    private float currentWidth;
    private float currentHeight;
    private float targetX;
    private float targetY;
    private float targetWidth;
    private float targetHeight;

    private float hoverY;
    private float hoverHeight;
    private float hoverAlpha;
    private float hoverDangerMix;
    private float[] rowHover = new float[0];

    boolean isVisible() {
        return snapshot != null && visibility > VISIBLE_EPSILON;
    }

    boolean isOpen() {
        return open;
    }

    /** Immediately clears all animation state (screen closed or recreated). */
    void reset() {
        lastUpdateNanos = 0L;
        snapshot = null;
        open = false;
        closing = false;
        visibility = 0.0F;
        openElapsedSec = 0.0F;
        modeBlend = 0.0F;
        splitMode = false;
        flippedX = false;
        flippedY = false;
        hoverY = 0.0F;
        hoverHeight = 0.0F;
        hoverAlpha = 0.0F;
        hoverDangerMix = 0.0F;
        rowHover = new float[0];
    }

    /** Starts a fresh opening animation anchored to the click side. */
    void open(long nowNanos, T initialSnapshot,
              float x, float y, float width, float height,
              boolean flippedX, boolean flippedY, int rowCount) {
        this.lastUpdateNanos = nowNanos;
        this.snapshot = initialSnapshot;
        this.open = true;
        this.closing = false;
        this.visibility = 0.0F;
        this.openElapsedSec = 0.0F;
        this.splitMode = false;
        this.modeBlend = 0.0F;
        this.flippedX = flippedX;
        this.flippedY = flippedY;
        this.currentX = x;
        this.currentY = y;
        this.currentWidth = width;
        this.currentHeight = height;
        this.targetX = x;
        this.targetY = y;
        this.targetWidth = width;
        this.targetHeight = height;
        this.hoverY = 0.0F;
        this.hoverHeight = 0.0F;
        this.hoverAlpha = 0.0F;
        this.hoverDangerMix = 0.0F;
        this.rowHover = new float[Math.max(0, rowCount)];
    }

    /** Transitions the open popup into a smooth fade-out keeping the last snapshot. */
    void close(long nowNanos) {
        if (!open && !closing) {
            return;
        }
        if (snapshot == null || visibility <= VISIBLE_EPSILON) {
            reset();
            return;
        }
        if (!closing) {
            float currentAlpha = easeOutCubic(clamp01(visibility));
            // Map onto the fade-out curve (t^2) so reversing mid-open has zero opacity jump.
            visibility = (float) Math.sqrt(currentAlpha);
            closing = true;
        }
        open = false;
        lastUpdateNanos = nowNanos;
    }

    /** Updates the open menu targets (used for morphing between action list and split chooser). */
    void setTargets(T currentSnapshot, float x, float y, float width, float height,
                    boolean splitMode, int rowCount) {
        if (!open) {
            return;
        }
        this.snapshot = currentSnapshot;
        this.targetX = x;
        this.targetY = y;
        this.targetWidth = width;
        this.targetHeight = height;
        this.splitMode = splitMode;
        if (rowCount != rowHover.length) {
            rowHover = Arrays.copyOf(rowHover, Math.max(0, rowCount));
        }
    }

    /**
     * Advances the animation by one frame and returns the current render state,
     * or {@code null} once completely faded out.
     */
    RenderState<T> update(long nowNanos, int hoveredRow, float hoveredRowY,
                          float hoveredRowHeight, boolean hoveredDanger) {
        if (snapshot == null) {
            return null;
        }
        float dt = advanceClock(nowNanos);
        if (open) {
            // Ensure the very first frame enters above zero so the popup responds immediately.
            float step = visibility == 0.0F ? Math.max(dt, 1.0F / 120.0F) : dt;
            visibility = Math.min(1.0F, visibility + step / OPEN_DURATION_SEC);
            openElapsedSec += step;

            float targetBlend = splitMode ? 1.0F : 0.0F;
            if (modeBlend < targetBlend) {
                modeBlend = Math.min(targetBlend, modeBlend + dt / MODE_BLEND_SEC);
            } else if (modeBlend > targetBlend) {
                modeBlend = Math.max(targetBlend, modeBlend - dt / MODE_BLEND_SEC);
            }

            advanceBounds(dt);
            advanceHover(dt, splitMode ? -1 : hoveredRow, hoveredRowY, hoveredRowHeight, hoveredDanger);
        } else if (closing) {
            float step = Math.max(dt, 1.0F / 240.0F);
            visibility = Math.max(0.0F, visibility - step / CLOSE_DURATION_SEC);
            if (visibility <= VISIBLE_EPSILON) {
                reset();
                return null;
            }
            // Gently let hover decay while closing.
            hoverAlpha = approachExp(hoverAlpha, 0.0F, dt, HOVER_FADE_OUT_RATE);
        } else {
            return null;
        }
        return buildRenderState();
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

    private void advanceBounds(float dt) {
        currentX = approachSnap(currentX, targetX, dt, MORPH_RATE);
        currentY = approachSnap(currentY, targetY, dt, MORPH_RATE);
        currentWidth = approachSnap(currentWidth, targetWidth, dt, MORPH_RATE);
        currentHeight = approachSnap(currentHeight, targetHeight, dt, MORPH_RATE);
    }

    private void advanceHover(float dt, int hoveredRow, float targetRowY,
                              float targetRowHeight, boolean hoveredDanger) {
        if (hoveredRow >= 0 && targetRowHeight > 0.0F) {
            float targetDanger = hoveredDanger ? 1.0F : 0.0F;
            if (hoverAlpha < 0.05F) {
                hoverY = targetRowY;
                hoverHeight = targetRowHeight;
                hoverDangerMix = targetDanger;
            } else {
                hoverY = approachSnap(hoverY, targetRowY, dt, HOVER_SLIDE_RATE);
                hoverHeight = approachSnap(hoverHeight, targetRowHeight, dt, HOVER_SLIDE_RATE);
                hoverDangerMix = approachExp(hoverDangerMix, targetDanger, dt, HOVER_COLOR_RATE);
            }
            hoverAlpha = approachExp(hoverAlpha, 1.0F, dt, HOVER_FADE_IN_RATE);
            if (1.0F - hoverAlpha < 0.005F) {
                hoverAlpha = 1.0F;
            }
        } else {
            hoverAlpha = approachExp(hoverAlpha, 0.0F, dt, HOVER_FADE_OUT_RATE);
            if (hoverAlpha < 0.005F) {
                hoverAlpha = 0.0F;
            }
        }
        for (int i = 0; i < rowHover.length; i++) {
            float target = i == hoveredRow ? 1.0F : 0.0F;
            rowHover[i] = approachExp(rowHover[i], target, dt, ROW_HOVER_RATE);
            if (Math.abs(rowHover[i] - target) < 0.005F) {
                rowHover[i] = target;
            }
        }
    }

    private RenderState<T> buildRenderState() {
        float t = clamp01(visibility);
        float alpha;
        float scale;
        float offsetY;
        float slideDir = flippedY ? 1.0F : -1.0F;
        if (closing) {
            float eased = t * t;
            alpha = eased;
            scale = EXIT_SCALE_MIN + (1.0F - EXIT_SCALE_MIN) * eased;
            offsetY = slideDir * (1.0F - eased) * EXIT_SLIDE_PX;
        } else {
            float eased = easeOutCubic(t);
            alpha = eased;
            scale = ENTRY_SCALE_MIN + (1.0F - ENTRY_SCALE_MIN) * eased;
            offsetY = slideDir * (1.0F - eased) * ENTRY_SLIDE_PX;
        }
        boolean boundsSettled = Math.abs(currentX - targetX) <= SNAP_EPSILON
                && Math.abs(currentY - targetY) <= SNAP_EPSILON
                && Math.abs(currentWidth - targetWidth) <= SNAP_EPSILON
                && Math.abs(currentHeight - targetHeight) <= SNAP_EPSILON;
        boolean settled = open && !closing && alpha >= 0.999F && boundsSettled;
        return new RenderState<>(
                snapshot,
                settled ? targetX : currentX,
                settled ? targetY : currentY,
                settled ? targetWidth : currentWidth,
                settled ? targetHeight : currentHeight,
                settled ? 1.0F : alpha,
                settled ? 1.0F : scale,
                settled ? 0.0F : offsetY,
                flippedX,
                flippedY,
                closing,
                openElapsedSec,
                easeOutCubic(modeBlend),
                hoverY,
                hoverHeight,
                hoverAlpha,
                hoverDangerMix,
                Arrays.copyOf(rowHover, rowHover.length),
                settled
        );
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

    static float clamp01(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }
}
