package com.raidpack.client.vegetation;

import com.raidpack.blowout.BlowoutPhase;

/** A frame clock independent of the age of a saved world and the server tick rate. */
final class GrassWindClock {
    private static final double SMOOTH_TAU_SECONDS = 0.55;

    private long previous;
    private boolean started, wasPaused;
    private double elapsed;
    private double windPhase;
    private double rain;
    private double blowout;

    float current() { return (float) elapsed; }
    float windTime() { return (float) windPhase; }
    float rain() { return (float) rain; }
    float blowout() { return (float) blowout; }

    float seconds(long now, boolean paused) {
        return seconds(now, paused, 0f, 0f);
    }

    float seconds(long now, boolean paused, float targetRain, float targetBlowout) {
        double clampedRain = clamp01(targetRain);
        double clampedBlowout = clamp01(targetBlowout);
        if (!started) {
            rain = clampedRain;
            blowout = clampedBlowout;
        } else if (!paused && !wasPaused) {
            double dt = Math.max(0, now - previous) * 1.0e-9;
            elapsed += dt;
            double alpha = 1.0 - Math.exp(-dt / SMOOTH_TAU_SECONDS);
            rain += (clampedRain - rain) * alpha;
            blowout += (clampedBlowout - blowout) * alpha;
            windPhase += dt * GrassGeometry.windSpeed(rain, blowout);
        }
        previous = now;
        started = true;
        wasPaused = paused;
        return (float) elapsed;
    }

    /** Target hurricane wind intensity for the current blowout phase, matching the blowout audio curve. */
    static float blowoutWind(BlowoutPhase phase, float progress) {
        if (phase == null || phase == BlowoutPhase.IDLE) return 0f;
        float p = (float) clamp01(progress);
        return switch (phase) {
            case PRESSURE -> 0.18f + 0.14f * p;
            case WARNING -> {
                float ramp = smoothstep(p);
                float surge = smoothstep((p - 0.72f) / 0.28f);
                yield 0.28f + 0.44f * ramp + 0.18f * surge;
            }
            case STRIKE -> 0.94f + 0.06f * smoothstep(p / 0.25f);
            case FADING -> (float) Math.pow(1.0 - p, 1.6);
            case IDLE -> 0f;
        };
    }

    private static float smoothstep(float value) {
        float x = (float) clamp01(value);
        return x * x * (3f - 2f * x);
    }

    private static double clamp01(double value) {
        return Double.isFinite(value) ? Math.max(0.0, Math.min(1.0, value)) : 0.0;
    }
}
