package com.raidpack.client;

import com.raidpack.blowout.BlowoutPhase;
import com.raidpack.blowout.BlowoutPresentation;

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

    /**
     * Storm cloud deck coverage across the whole blowout lifecycle.
     * Rolls in quickly as dark grey overcast storm clouds right at the start of
     * WARNING (so wind &amp; dust never play under clear sunny sky), stays full
     * through STRIKE as the clouds ignite crimson, and parts smoothly in FADING.
     */
    public static float overcastCover(BlowoutPhase phase, float progress, float intensity) {
        if (phase == null || phase == BlowoutPhase.IDLE || phase == BlowoutPhase.PRESSURE) {
            return 0.0F;
        }
        float p = clamp(progress);
        float cover = switch (phase) {
            case WARNING -> {
                // Reach heavy overcast quickly (~15-20s in a full warning, ~4-5s in a 20s preview).
                float entry = smooth(p / 0.22F);
                float thicken = smooth((p - 0.22F) / 0.45F);
                yield 0.28F + 0.62F * entry + 0.07F * thicken;
            }
            case STRIKE -> 0.97F;
            case FADING -> 0.97F * (1.0F - smooth(p));
            default -> 0.0F;
        };
        return Math.min(0.97F, Math.max(cover, skyboxAlpha(intensity)));
    }

    /**
     * World lighting multiplier combining cool overcast gloom during early WARNING
     * with the crimson blowout grade once the sky reddens.
     */
    public static float overcastLightMultiplier(float overcast, float redGradeStrength, int channel) {
        float ov = clamp(overcast);
        float coolReduction = switch (channel) {
            case 0 -> 0.24F;
            case 1 -> 0.22F;
            default -> 0.19F;
        };
        float overcastMul = 1.0F - coolReduction * ov;
        float redMul = BlowoutPresentation.lightMultiplier(redGradeStrength, channel);
        float redBlend = smooth(clamp(redGradeStrength / 0.45F));
        return overcastMul + (redMul - overcastMul) * redBlend;
    }

    /** Lightning flash response, sharpened by the audio/shake pulse. */
    public static float flash(float pulse, float intensity) {
        return clamp(pulse * 1.15F) * clamp(intensity * 1.25F);
    }

    /** Warm veil over the sky; kept restrained over the procedural storm clouds. */
    public static float hazeAlpha(float intensity, float pulse, boolean skyboxDrawn) {
        if (skyboxDrawn) {
            return clamp(0.06F * intensity + 0.10F * pulse);
        }
        return Math.min(0.92F, 0.78F * intensity + 0.20F * pulse);
    }

    /** Additive warm-white lightning flash over the whole world image. */
    public static float flashOverlayAlpha(float pulse) {
        return Math.min(0.28F, 0.18F * clamp(pulse));
    }

    /** Sheltered players get no fullscreen additive flash; flashes remain visible outside through windows. */
    public static float flashOverlayAlpha(float pulse, float boltFlash, boolean sheltered) {
        if (sheltered) {
            return 0.0F;
        }
        float combined = clamp(Math.max(pulse, boltFlash * 0.95F));
        float base = Math.min(0.30F, 0.14F * clamp(pulse) + 0.16F * clamp(boltFlash));
        return Math.max(base, flashOverlayAlpha(combined));
    }

    /**
     * Momentarily lifts the dark crimson world grade during a sharp lightning flash
     * when outdoors. Inside buildings, the grade stays steady so indoor rooms do not
     * flash brightly while outdoor bolts/sky flashes remain visible through windows.
     */
    public static float gradeIntensity(float intensity, float boltFlash, boolean sheltered) {
        float base = clamp(intensity);
        if (sheltered) {
            return base;
        }
        float lift = 1.0F - 0.56F * clamp(boltFlash);
        return clamp(base * lift);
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

    private static float smooth(float value) {
        float p = clamp(value);
        return p * p * (3.0F - 2.0F * p);
    }

    private static float clamp(float value) {
        return Float.isFinite(value) ? Math.max(0.0F, Math.min(1.0F, value)) : 0.0F;
    }
}
