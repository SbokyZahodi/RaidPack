package com.raidpack.ai.corpse;

import java.util.ArrayDeque;

/**
 * Wall-clock pose interpolator for server-authoritative ragdolls.
 *
 * <p>Server pose updates arrive asynchronously at ~20 Hz (50 ms) with an arbitrary
 * phase offset relative to the client tick counter. Interpolating by
 * {@code tickCount - poseTick + partial} stalls at {@code alpha = 1} before each
 * packet arrives and teleports forward the instant it lands, making ragdolls look
 * like a low-FPS slideshow. Buffering incoming poses on monotonic nanoseconds keeps
 * every render frame smoothly interpolated at full display refresh rate.</p>
 */
final class CorpsePoseSmoother {
    static final long IDLE_STEP_NANOS = 52_000_000L;
    static final long CATCHUP_ONE_NANOS = 45_000_000L;
    static final long CATCHUP_MANY_NANOS = 34_000_000L;
    private static final long MAX_CATCHUP_GAP_NANOS = 150_000_000L;
    private static final int MAX_PENDING = 4;

    private CorpsePose fromPose;
    private CorpsePose toPose;
    private CorpsePose renderPose;
    private final ArrayDeque<CorpsePose> pending = new ArrayDeque<>(MAX_PENDING + 1);
    private final ArrayDeque<CorpsePose> pool = new ArrayDeque<>(MAX_PENDING + 1);
    private long segmentStartNanos;
    private long segmentDurationNanos = IDLE_STEP_NANOS;
    private boolean segmentActive;

    /** Sets the initial pose immediately (e.g. spawn packet) with no transition jump. */
    void reset(CorpsePose initial, long nowNanos) {
        clearPending();
        int bones = initial.positions.length;
        if (fromPose == null || fromPose.positions.length != bones) {
            fromPose = new CorpsePose(bones);
            toPose = new CorpsePose(bones);
            renderPose = new CorpsePose(bones);
            pool.clear();
        }
        fromPose.copyFrom(initial);
        toPose.copyFrom(initial);
        renderPose.copyFrom(initial);
        segmentStartNanos = nowNanos;
        segmentDurationNanos = IDLE_STEP_NANOS;
        segmentActive = false;
    }

    /** Enqueues a new server pose frame without snapping or skipping the active segment. */
    void push(CorpsePose incoming, long nowNanos) {
        if (fromPose == null || fromPose.positions.length != incoming.positions.length) {
            reset(incoming, nowNanos);
            return;
        }
        advance(nowNanos);
        if (!segmentActive) {
            fromPose.copyFrom(toPose);
            toPose.copyFrom(incoming);
            segmentStartNanos = nowNanos;
            segmentDurationNanos = IDLE_STEP_NANOS;
            segmentActive = true;
            return;
        }
        while (pending.size() >= MAX_PENDING) {
            recycle(pending.pollFirst());
        }
        CorpsePose copy = obtain(incoming.positions.length);
        copy.copyFrom(incoming);
        pending.addLast(copy);
    }

    /** Returns the smoothly interpolated pose for the current render frame, or null before init. */
    CorpsePose sample(long nowNanos) {
        if (fromPose == null) {
            return null;
        }
        advance(nowNanos);
        if (!segmentActive) {
            renderPose.copyFrom(toPose);
            return renderPose;
        }
        long elapsed = Math.max(0L, nowNanos - segmentStartNanos);
        float alpha = (float) elapsed / (float) segmentDurationNanos;
        renderPose.interpolate(fromPose, toPose, alpha);
        return renderPose;
    }

    private void advance(long nowNanos) {
        while (segmentActive && nowNanos >= segmentStartNanos + segmentDurationNanos) {
            if (pending.isEmpty()) {
                segmentActive = false;
                break;
            }
            long endNanos = segmentStartNanos + segmentDurationNanos;
            fromPose.copyFrom(toPose);
            CorpsePose next = pending.pollFirst();
            toPose.copyFrom(next);
            recycle(next);
            segmentStartNanos = (nowNanos - endNanos > MAX_CATCHUP_GAP_NANOS) ? nowNanos : endNanos;
            segmentDurationNanos = durationForQueue(pending.size());
        }
    }

    private static long durationForQueue(int remaining) {
        if (remaining <= 0) return IDLE_STEP_NANOS;
        if (remaining == 1) return CATCHUP_ONE_NANOS;
        return CATCHUP_MANY_NANOS;
    }

    private CorpsePose obtain(int bones) {
        CorpsePose reused = pool.pollFirst();
        if (reused != null && reused.positions.length == bones) {
            return reused;
        }
        return new CorpsePose(bones);
    }

    private void recycle(CorpsePose pose) {
        if (pose != null && pool.size() < MAX_PENDING + 2) {
            pool.addLast(pose);
        }
    }

    private void clearPending() {
        while (!pending.isEmpty()) {
            recycle(pending.pollFirst());
        }
    }
}
