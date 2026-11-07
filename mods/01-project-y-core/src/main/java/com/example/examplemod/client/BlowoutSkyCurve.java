package com.example.examplemod.client;

/**
 * Client-side curves for the blowout sky passes.
 *
 * <p>Pure math on purpose: the alpha/fade/flash profile and the slow sky drift
 * can be exercised without a GL context or a running game.</p>
 */
public final class BlowoutSkyCurve {
    /** Radians per game tick for the slow cloud-front drift (about 44 minutes per turn). */
    private static final double DRIFT_PER_TICK = 0.00012D;

    private BlowoutSkyCurve() {
    }

    /** Full-sky alpha: absent at the start of WARNING, nearly opaque at STRIKE. */
    public static float skyboxAlpha(float intensity) {
        float p = clamp(intensity / 0.85F);
        float smooth = p * p * (3.0F - 2.0F * p);
        return 0.97F * smooth;
    }

    /** Lightning flash response, sharpened by the audio/shake pulse. */
    public static float flash(float pulse, float intensity) {
        return clamp(pulse * 1.15F) * clamp(intensity * 1.25F);
    }

    /** Warm veil over the sky; the old flat-red fallback stays stronger. */
    public static float hazeAlpha(float intensity, float pulse, boolean skyboxDrawn) {
        if (skyboxDrawn) {
            return clamp(0.10F * intensity + 0.15F * pulse);
        }
        return Math.min(0.92F, 0.78F * intensity + 0.20F * pulse);
    }

    /** Additive warm-white lightning flash over the whole world image. */
    public static float flashOverlayAlpha(float pulse) {
        return Math.min(0.28F, 0.18F * clamp(pulse));
    }

    /** Seamless slow rotation of the sampled sky direction. */
    public static float drift(double gameTime, float partialTick) {
        double angle = (gameTime + partialTick) * DRIFT_PER_TICK;
        return (float) (angle % (Math.PI * 2.0D));
    }

    /** Seconds wrapped to the shader's shimmer period so the phase never jumps. */
    public static float shimmerTime(double gameTime, float partialTick) {
        double seconds = (gameTime + partialTick) / 20.0D;
        return (float) (seconds % (Math.PI * 2.0D / 1.35D));
    }

    private static float clamp(float value) {
        return Float.isFinite(value) ? Math.max(0.0F, Math.min(1.0F, value)) : 0.0F;
    }
}
