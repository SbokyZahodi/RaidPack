package com.raidpack.medical;

/**
 * Pure-Java Hermite spline and easing utilities for medical use animations.
 *
 * <p>Replaces chained smoothstep segments (which stop to zero velocity at every
 * phase boundary) with C1-continuous cubic Hermite curves. Real mechanical or
 * bodily stops opt in explicitly via {@link Mode#STOP}; passing keys preserve
 * momentum through arcs without robotic step pauses.</p>
 */
final class MedicalMotionTrack {
    enum Mode {
        /** Zero velocity at the key (mechanical stop, latch, mouth peak, needle rest). */
        STOP,
        /** Smooth Catmull-Rom passing tangent through an intermediate arc pose. */
        PASS,
        /** Monotone Fritsch-Carlson tangent: keeps momentum without overshooting extrema. */
        MONO
    }

    record Vec3(float x, float y, float z) {
        static final Vec3 ZERO = new Vec3(0.0F, 0.0F, 0.0F);

        Vec3 add(Vec3 other) {
            return new Vec3(x + other.x, y + other.y, z + other.z);
        }

        Vec3 sub(Vec3 other) {
            return new Vec3(x - other.x, y - other.y, z - other.z);
        }

        Vec3 scale(float factor) {
            return new Vec3(x * factor, y * factor, z * factor);
        }
    }

    record VecKey(float time, float x, float y, float z, Mode mode) {
        Vec3 value() {
            return new Vec3(x, y, z);
        }
    }

    record ScalarKey(float time, float value, Mode mode) {
    }

    static final class VecTrack {
        private final VecKey[] keys;

        VecTrack(VecKey... keys) {
            this.keys = keys;
        }

        Vec3 sample(float time) {
            if (keys.length == 0) {
                return Vec3.ZERO;
            }
            if (time <= keys[0].time) {
                return keys[0].value();
            }
            int last = keys.length - 1;
            if (time >= keys[last].time) {
                return keys[last].value();
            }
            int i = 0;
            while (i < last - 1 && time > keys[i + 1].time) {
                i++;
            }
            VecKey a = keys[i];
            VecKey b = keys[i + 1];
            float dt = b.time - a.time;
            if (dt <= 0.0F) {
                return b.value();
            }
            float u = (time - a.time) / dt;
            float u2 = u * u;
            float u3 = u2 * u;
            float h00 = 2.0F * u3 - 3.0F * u2 + 1.0F;
            float h10 = u3 - 2.0F * u2 + u;
            float h01 = -2.0F * u3 + 3.0F * u2;
            float h11 = u3 - u2;
            Vec3 m0 = tangent(i).scale(dt);
            Vec3 m1 = tangent(i + 1).scale(dt);
            return a.value().scale(h00)
                    .add(m0.scale(h10))
                    .add(b.value().scale(h01))
                    .add(m1.scale(h11));
        }

        private Vec3 tangent(int index) {
            VecKey current = keys[index];
            if (current.mode == Mode.STOP || index == 0 || index == keys.length - 1) {
                return Vec3.ZERO;
            }
            VecKey prev = keys[index - 1];
            VecKey next = keys[index + 1];
            if (current.mode == Mode.MONO) {
                return new Vec3(
                        monoTangent(prev.time, prev.x, current.time, current.x, next.time, next.x),
                        monoTangent(prev.time, prev.y, current.time, current.y, next.time, next.y),
                        monoTangent(prev.time, prev.z, current.time, current.z, next.time, next.z));
            }
            float span = next.time - prev.time;
            if (span <= 0.0F) {
                return Vec3.ZERO;
            }
            return next.value().sub(prev.value()).scale(1.0F / span);
        }
    }

    static final class ScalarTrack {
        private final ScalarKey[] keys;

        ScalarTrack(ScalarKey... keys) {
            this.keys = keys;
        }

        float sample(float time) {
            if (keys.length == 0) {
                return 0.0F;
            }
            if (time <= keys[0].time) {
                return keys[0].value;
            }
            int last = keys.length - 1;
            if (time >= keys[last].time) {
                return keys[last].value;
            }
            int i = 0;
            while (i < last - 1 && time > keys[i + 1].time) {
                i++;
            }
            ScalarKey a = keys[i];
            ScalarKey b = keys[i + 1];
            float dt = b.time - a.time;
            if (dt <= 0.0F) {
                return b.value;
            }
            float u = (time - a.time) / dt;
            float u2 = u * u;
            float u3 = u2 * u;
            float m0 = tangent(i) * dt;
            float m1 = tangent(i + 1) * dt;
            return a.value * (2.0F * u3 - 3.0F * u2 + 1.0F)
                    + m0 * (u3 - 2.0F * u2 + u)
                    + b.value * (-2.0F * u3 + 3.0F * u2)
                    + m1 * (u3 - u2);
        }

        private float tangent(int index) {
            ScalarKey current = keys[index];
            if (current.mode == Mode.STOP || index == 0 || index == keys.length - 1) {
                return 0.0F;
            }
            ScalarKey prev = keys[index - 1];
            ScalarKey next = keys[index + 1];
            if (current.mode == Mode.MONO) {
                return monoTangent(prev.time, prev.value, current.time, current.value, next.time, next.value);
            }
            float span = next.time - prev.time;
            return span <= 0.0F ? 0.0F : (next.value - prev.value) / span;
        }
    }

    private MedicalMotionTrack() {
    }

    static VecKey stop(float time, float x, float y, float z) {
        return new VecKey(time, x, y, z, Mode.STOP);
    }

    static VecKey pass(float time, float x, float y, float z) {
        return new VecKey(time, x, y, z, Mode.PASS);
    }

    static VecKey mono(float time, float x, float y, float z) {
        return new VecKey(time, x, y, z, Mode.MONO);
    }

    static ScalarKey sStop(float time, float value) {
        return new ScalarKey(time, value, Mode.STOP);
    }

    static ScalarKey sPass(float time, float value) {
        return new ScalarKey(time, value, Mode.PASS);
    }

    static ScalarKey sMono(float time, float value) {
        return new ScalarKey(time, value, Mode.MONO);
    }

    static float clamp(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }

    static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    /** Quintic smootherstep: continuous position, velocity AND acceleration at 0 and 1. */
    static float smoother(float value) {
        float t = clamp(value);
        return clamp(t * t * t * (t * (6.0F * t - 15.0F) + 10.0F));
    }

    /** Smooth phase transition in [start, end] using quintic smootherstep. */
    static float phase(float progress, float start, float end) {
        return smoother((progress - start) / (end - start));
    }

    /** Asymmetric smooth impulse: rises in [start, peak], settles in [peak, end]. */
    static float pulse(float progress, float start, float peak, float end) {
        return phase(progress, start, peak) * (1.0F - phase(progress, peak, end));
    }

    /** Natural gravity drop curve: gentle release from foil, accelerating smoothly into the palm. */
    static float gravityDrop(float progress, float start, float end) {
        float u = clamp((progress - start) / (end - start));
        // Slight initial push (0.18*u) + quadratic gravitational acceleration (0.82*u^2),
        // with a tiny soft entry ease so the release frame never jerks.
        float eased = u * u * (2.0F - u);
        return clamp(0.15F * eased + 0.85F * u * u);
    }

    /** Quick, controlled damped release recoil (single primary kick, no rubbery wobble). */
    static float dampedKick(float progress, float start, float length) {
        float t = (progress - start) / length;
        if (t <= 0.0F || t >= 1.0F) {
            return 0.0F;
        }
        // Single clean half-wave with gentle settle back to zero.
        float env = (1.0F - t) * (1.0F - t);
        return (float) Math.sin(t * Math.PI * 1.65F) * 2.1F * t * env;
    }

    private static float monoTangent(float t0, float y0, float t1, float y1, float t2, float y2) {
        float h0 = t1 - t0;
        float h1 = t2 - t1;
        if (h0 <= 0.0F || h1 <= 0.0F) {
            return 0.0F;
        }
        float d0 = (y1 - y0) / h0;
        float d1 = (y2 - y1) / h1;
        if (d0 * d1 <= 0.0F) {
            return 0.0F;
        }
        // Weighted harmonic mean (Fritsch-Carlson / Steffen-safe monotone slope).
        float w0 = 2.0F * h1 + h0;
        float w1 = h1 + 2.0F * h0;
        return (w0 + w1) / (w0 / d0 + w1 / d1);
    }
}
