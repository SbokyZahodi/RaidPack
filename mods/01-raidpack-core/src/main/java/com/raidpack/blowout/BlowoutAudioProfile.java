package com.raidpack.blowout;

/**
 * Pure audio mix curves and event timing for the blowout soundscape.
 *
 * <p>Kept independent of Minecraft classes so phase curves, outdoor/shelter
 * acoustics, release envelopes and cadence bounds are directly covered by
 * standalone logic tests.</p>
 */
public final class BlowoutAudioProfile {
    /** Progress mark in WARNING where the sky reddens and pre-strike tension surges. */
    public static final float WARNING_SURGE_START = 0.72F;
    /** Progress mark in WARNING where electrical sky cracks begin. */
    public static final float WARNING_CRACK_START = 0.74F;

    private BlowoutAudioProfile() {
    }

    /** Target volumes for all five continuous blowout bed loops, each in {@code 0..1}. */
    public record Beds(float wind, float rumble, float shelter, float storm, float psy) {
        public static final Beds SILENT = new Beds(0.0F, 0.0F, 0.0F, 0.0F, 0.0F);
    }

    /** Slow organic gust breathing (0.86 .. 1.14) so looped storm/wind beds never feel static. */
    public static float gustModulation(long ticks) {
        double seconds = ticks * 0.05D;
        double primary = Math.sin(seconds * (2.0D * Math.PI / 17.0D));
        double secondary = Math.sin(seconds * (2.0D * Math.PI / 29.0D) + 1.1D);
        return (float) (1.00D + 0.09D * primary + 0.05D * secondary);
    }

    /**
     * Computes target bed volumes for active non-fading phases.
     * In FADING, {@link #fadingBeds} scales the captured release levels instead.
     */
    public static Beds activeBeds(BlowoutPhase phase, float progress, boolean sheltered, float gustModulation) {
        if (phase == null || phase == BlowoutPhase.IDLE || phase == BlowoutPhase.FADING) {
            return Beds.SILENT;
        }
        float p = clamp01(progress);
        float gust = clamp(gustModulation, 0.75F, 1.20F);
        return switch (phase) {
            case PRESSURE -> new Beds(
                    0.0F,
                    (sheltered ? 0.10F : 0.14F) * (0.4F + 0.6F * p),
                    sheltered ? 0.14F * p : 0.0F,
                    0.0F,
                    sheltered ? 0.0F : 0.16F * p);
            case WARNING -> warningBeds(p, sheltered, gust);
            case STRIKE -> strikeBeds(p, sheltered, gust);
            default -> Beds.SILENT;
        };
    }

    private static Beds warningBeds(float progress, boolean sheltered, float gust) {
        float ramp = smoothstep(progress);
        float surge = smoothstep((progress - WARNING_SURGE_START) / (1.0F - WARNING_SURGE_START));
        float stormLead = smoothstep((progress - 0.85F) / 0.15F);
        if (sheltered) {
            return new Beds(
                    clamp01((0.10F + 0.12F * ramp) * gust),
                    clamp01(0.22F + 0.30F * ramp + 0.12F * surge),
                    clamp01((0.30F + 0.40F * ramp + 0.15F * surge) * gust),
                    clamp01(0.14F * stormLead * gust),
                    0.0F);
        }
        return new Beds(
                clamp01((0.28F + 0.44F * ramp + 0.14F * surge) * gust),
                clamp01(0.24F + 0.42F * ramp + 0.20F * surge),
                0.0F,
                clamp01(0.28F * stormLead * gust),
                clamp01(0.16F * surge));
    }

    private static Beds strikeBeds(float progress, boolean sheltered, float gust) {
        float swell = 0.88F + 0.12F * smoothstep(progress / 0.25F);
        if (sheltered) {
            return new Beds(
                    clamp01(0.14F * gust),
                    0.26F,
                    clamp01(0.86F * swell * gust),
                    clamp01(0.38F * swell * gust),
                    clamp01(0.10F * swell));
        }
        return new Beds(
                clamp01(0.62F * swell * gust),
                0.28F,
                0.0F,
                clamp01(0.92F * swell * gust),
                clamp01(0.42F * swell));
    }

    /**
     * Smooth post-strike decay of all beds while keeping shelter acoustics responsive
     * if the player steps outside or ducks indoors during FADING.
     */
    public static Beds fadingBeds(float progress, boolean sheltered, float gustModulation) {
        float remaining = 1.0F - clamp01(progress);
        float envelope = (float) Math.pow(remaining, 1.8D);
        Beds peak = strikeBeds(1.0F, sheltered, gustModulation);
        return new Beds(
                clamp01(peak.wind() * envelope),
                clamp01(peak.rumble() * envelope),
                clamp01(peak.shelter() * envelope),
                clamp01(peak.storm() * envelope),
                clamp01(peak.psy() * envelope * remaining));
    }

    /**
     * Attenuates surface weather layers when the listener descends deep underground while
     * preserving muffled bunker resonance and heavy structural earth tremor.
     */
    public static Beds applyUnderground(Beds beds, float undergroundWeight) {
        if (beds == null) {
            return Beds.SILENT;
        }
        float u = clamp01(undergroundWeight);
        if (u <= 0.005F) {
            return beds;
        }
        float weather = surfaceWeatherScale(u);
        float depthCurve = smoothstep(u);
        return new Beds(
                clamp01(beds.wind() * weather),
                clamp01(beds.rumble() * lerp(1.0F, 0.92F, depthCurve)),
                clamp01(beds.shelter() * lerp(1.0F, 0.70F, depthCurve)),
                clamp01(beds.storm() * weather),
                clamp01(beds.psy() * lerp(1.0F, 0.55F, depthCurve)));
    }

    /** Surface wind, storm, roaring wave surges, and overhead thunderclaps vanish deep underground. */
    public static float surfaceWeatherScale(float undergroundWeight) {
        return 1.0F - smoothstep(clamp01(undergroundWeight) / 0.60F);
    }

    /** Outdoor emission siren fades completely under thick concrete and earth overburden. */
    public static float sirenScale(float undergroundWeight) {
        return 1.0F - smoothstep(clamp01(undergroundWeight) / 0.55F);
    }

    /** Heavy seismic emission impacts and strikes remain perceptible through concrete and rock. */
    public static float deepImpactScale(float undergroundWeight) {
        return lerp(1.0F, 0.48F, smoothstep(clamp01(undergroundWeight)));
    }

    /** Distant booms, onset, and outro soften to muffled low-end thuds underground. */
    public static float deepBoomScale(float undergroundWeight) {
        return lerp(1.0F, 0.36F, smoothstep(clamp01(undergroundWeight)));
    }

    public static float beginVolume(boolean sheltered) {
        return sheltered ? 0.68F : 0.95F;
    }

    public static float sirenVolume(boolean sheltered) {
        return sheltered ? 0.44F : 0.64F;
    }

    public static float distantVolume(float progress, boolean sheltered) {
        float base = 0.58F + 0.34F * clamp01(progress);
        return clamp01(base * (sheltered ? 0.66F : 1.0F));
    }

    public static float impactVolume(boolean sheltered) {
        return sheltered ? 0.76F : 1.00F;
    }

    public static float waveVolume(boolean sheltered) {
        return sheltered ? 0.68F : 0.88F;
    }

    public static float strikeVolume(boolean sheltered) {
        return sheltered ? 0.70F : 0.94F;
    }

    public static float crackVolume(BlowoutPhase phase, float progress, boolean sheltered) {
        if (phase == BlowoutPhase.STRIKE) {
            return sheltered ? 0.42F : 0.80F;
        }
        if (phase == BlowoutPhase.WARNING && progress >= WARNING_CRACK_START) {
            float t = clamp01((progress - WARNING_CRACK_START) / (1.0F - WARNING_CRACK_START));
            float outdoor = 0.48F + 0.24F * t;
            return clamp01(outdoor * (sheltered ? 0.52F : 1.0F));
        }
        return 0.0F;
    }

    public static float outroVolume(boolean sheltered) {
        return sheltered ? 0.62F : 0.80F;
    }

    /** First distant warning boom fires ~7s into WARNING. */
    public static int initialWarningBoomTicks() {
        return 140;
    }

    /** Subsequent warning booms accelerate from ~11-13.5s down to ~4.5-6.5s as STRIKE nears. */
    public static int nextWarningBoomTicks(float progress, float randomUnit) {
        float p = clamp01(progress);
        float r = clamp01(randomUnit);
        int base = Math.round(220.0F - 130.0F * p);
        int jitter = Math.round(50.0F * r);
        return Math.max(80, base + jitter);
    }

    /** Alternating wave and close-strike cadence in STRIKE (~3.9-5.7s). */
    public static int nextStrikeEventTicks(float randomUnit) {
        return 78 + Math.round(36.0F * clamp01(randomUnit));
    }

    /** Independent dry thunder-crack cadence in late WARNING and STRIKE. */
    public static int nextCrackTicks(BlowoutPhase phase, float randomUnit) {
        float r = clamp01(randomUnit);
        if (phase == BlowoutPhase.STRIKE) {
            return 95 + Math.round(70.0F * r);
        }
        return 105 + Math.round(65.0F * r);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float smoothstep(float value) {
        float x = clamp01(value);
        return x * x * (3.0F - 2.0F * x);
    }

    private static float clamp(float value, float min, float max) {
        if (Float.isNaN(value)) {
            return min;
        }
        return Math.max(min, Math.min(max, value));
    }

    private static float clamp01(float value) {
        return clamp(value, 0.0F, 1.0F);
    }
}
