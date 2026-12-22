package com.raidpack.client;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;

/**
 * Shared frame-rate-independent UI animation primitives for Project Y.
 *
 * <p>All helpers use bounded frame deltas, exponential smoothing or cubic
 * ease-out curves without elastic overshoot, and never block user input.</p>
 */
public final class UiAnim {
    public static final float MAX_DT_SEC = 0.05F;
    public static final float RESET_GAP_SEC = 0.35F;
    private static final float DEFAULT_SNAP_EPS = 0.002F;

    private UiAnim() {
    }

    public static float clamp01(float value) {
        return value <= 0.0F ? 0.0F : Math.min(1.0F, value);
    }

    public static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    public static float lerp(float from, float to, float t) {
        return from + (to - from) * clamp01(t);
    }

    public static float easeOutCubic(float t) {
        float inv = 1.0F - clamp01(t);
        return 1.0F - inv * inv * inv;
    }

    public static float easeOutQuad(float t) {
        float inv = 1.0F - clamp01(t);
        return 1.0F - inv * inv;
    }

    public static float smoothstep(float t) {
        float c = clamp01(t);
        return c * c * (3.0F - 2.0F * c);
    }

    /** Frame-rate-independent exponential approach with small snap threshold. */
    public static float approach(float current, float target, float dt, float rate) {
        return approach(current, target, dt, rate, DEFAULT_SNAP_EPS);
    }

    public static float approach(float current, float target, float dt, float rate, float snapEps) {
        float delta = target - current;
        if (Math.abs(delta) <= snapEps) {
            return target;
        }
        if (dt <= 0.0F || rate <= 0.0F) {
            return current;
        }
        float alpha = 1.0F - (float) Math.exp(-dt * rate);
        float next = current + delta * alpha;
        return Math.abs(target - next) <= snapEps ? target : next;
    }

    /** Linear per-channel ARGB interpolation. */
    public static int lerpArgb(int from, int to, float t) {
        float k = clamp01(t);
        if (k <= 0.0F) return from;
        if (k >= 1.0F) return to;
        int a0 = (from >>> 24) & 0xFF, r0 = (from >>> 16) & 0xFF, g0 = (from >>> 8) & 0xFF, b0 = from & 0xFF;
        int a1 = (to >>> 24) & 0xFF, r1 = (to >>> 16) & 0xFF, g1 = (to >>> 8) & 0xFF, b1 = to & 0xFF;
        int a = Math.round(a0 + (a1 - a0) * k);
        int r = Math.round(r0 + (r1 - r0) * k);
        int g = Math.round(g0 + (g1 - g0) * k);
        int b = Math.round(b0 + (b1 - b0) * k);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /** Multiplies the alpha channel of an ARGB color by {@code factor} in [0, 1]. */
    public static int scaleAlpha(int argb, float factor) {
        float k = clamp01(factor);
        if (k >= 0.999F) return argb;
        int alpha = Math.round(((argb >>> 24) & 0xFF) * k);
        return (alpha << 24) | (argb & 0x00FFFFFF);
    }

    /** Damped horizontal shake for validation/refusal cues; zero outside [0, durationSec). */
    public static float dampedShake(float elapsedSec, float durationSec, float cycles, float ampPx) {
        if (elapsedSec < 0.0F || elapsedSec >= durationSec || durationSec <= 0.0F) {
            return 0.0F;
        }
        float t = clamp01(elapsedSec / durationSec);
        float decay = (1.0F - t) * (1.0F - t);
        return (float) Math.sin(t * Math.PI * 2.0D * cycles) * decay * ampPx;
    }

    /** Short tactile attack-decay pulse (peaks quickly, decays smoothly to 0). */
    public static float pulse(float elapsedSec, float durationSec) {
        if (elapsedSec < 0.0F || elapsedSec >= durationSec || durationSec <= 0.0F) {
            return 0.0F;
        }
        float t = clamp01(elapsedSec / durationSec);
        if (t < 0.16F) {
            return easeOutQuad(t / 0.16F);
        }
        float tail = (t - 0.16F) / 0.84F;
        float inv = 1.0F - tail;
        return inv * inv;
    }

    /** Shortest signed wrap-around delta from {@code from} to {@code to} on a ring of size {@code count}. */
    public static float shortestCyclicDelta(float from, float to, int count) {
        if (count <= 1) {
            return 0.0F;
        }
        float raw = (to - from) % count;
        if (raw > count * 0.5F) {
            raw -= count;
        } else if (raw < -count * 0.5F) {
            raw += count;
        }
        return raw;
    }

    /** Wraps a continuous ring coordinate cleanly into [0, count). */
    public static float wrapCyclic(float value, int count) {
        if (count <= 1) {
            return 0.0F;
        }
        float mod = value % count;
        return mod < 0.0F ? mod + count : mod;
    }

    /** Advances a fixed array of hover weights toward 1 for {@code activeIndex} and 0 for all others. */
    public static void stepHoverArray(float[] weights, int activeIndex, float dt, float rate) {
        for (int i = 0; i < weights.length; i++) {
            weights[i] = approach(weights[i], i == activeIndex ? 1.0F : 0.0F, dt, rate);
        }
    }

    /** Safe monotonic frame clock clamped for hitches and screen pauses. */
    public static final class FrameClock {
        private long lastNanos;

        public float step() {
            return step(System.nanoTime());
        }

        public float step(long nowNanos) {
            if (lastNanos == 0L) {
                lastNanos = nowNanos;
                return 0.0F;
            }
            float raw = (nowNanos - lastNanos) / 1_000_000_000.0F;
            lastNanos = nowNanos;
            if (raw <= 0.0F) {
                return 0.0F;
            }
            if (raw > RESET_GAP_SEC) {
                return 0.0F;
            }
            return Math.min(MAX_DT_SEC, raw);
        }

        public void reset() {
            lastNanos = 0L;
        }
    }

    /** Smooth exponential scroll helper for lists and trays. */
    public static final class SmoothScroll {
        private static final float FOLLOW_RATE = 22.0F;
        private static final float SNAP_PX = 0.25F;

        private float current;
        private float target;
        private float max;

        public void setMax(float maxScroll) {
            this.max = Math.max(0.0F, maxScroll);
            this.target = clamp(this.target, 0.0F, this.max);
            this.current = clamp(this.current, 0.0F, this.max);
        }

        public void scrollBy(float delta) {
            this.target = clamp(this.target + delta, 0.0F, this.max);
        }

        public void scrollTo(float position) {
            this.target = clamp(position, 0.0F, this.max);
        }

        public void snapTo(float position) {
            float clamped = clamp(position, 0.0F, this.max);
            this.target = clamped;
            this.current = clamped;
        }

        public void reset() {
            this.current = 0.0F;
            this.target = 0.0F;
        }

        public float step(float dt) {
            current = approach(current, target, dt, FOLLOW_RATE, SNAP_PX);
            return current;
        }

        public float value() {
            return current;
        }

        public float target() {
            return target;
        }

        public float max() {
            return max;
        }
    }

    /** Sparse per-key hover weight map that automatically prunes settled zero entries. */
    public static final class HoverMap<K> {
        private static final float PRUNE_EPS = 0.004F;
        private final HashMap<K, Float> map = new HashMap<>();

        public void step(float dt, float rate, K activeKey) {
            if (activeKey != null) {
                float cur = map.getOrDefault(activeKey, 0.0F);
                map.put(activeKey, approach(cur, 1.0F, dt, rate));
            }
            Iterator<Map.Entry<K, Float>> it = map.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<K, Float> entry = it.next();
                if (Objects.equals(entry.getKey(), activeKey)) {
                    continue;
                }
                float next = approach(entry.getValue(), 0.0F, dt, rate);
                if (next <= PRUNE_EPS) {
                    it.remove();
                } else {
                    entry.setValue(next);
                }
            }
        }

        public float get(K key) {
            if (key == null) return 0.0F;
            return map.getOrDefault(key, 0.0F);
        }

        public void clear() {
            map.clear();
        }
    }
}
