package com.example.examplemod.blowout;

/** Shared phase curves; warning color reaches its peak at the end of the shelter window. */
public final class BlowoutPresentation {
    private BlowoutPresentation() { }

    public static float progress(long remaining, long total) {
        return total <= 0L ? 0.0F : clamp(1.0F - remaining / (float) total);
    }

    public static float intensity(BlowoutPhase phase, float progress, long totalTicks) {
        float p = clamp(progress);
        if (phase == null) return 0.0F;
        return switch (phase) {
            case WARNING -> warningIntensity(p, totalTicks);
            case STRIKE -> 0.90F + 0.10F * smooth(p / 0.30F);
            case FADING -> 1.0F - smooth(p);
            case IDLE, PRESSURE -> 0.0F;
        };
    }

    private static float warningIntensity(float progress, long totalTicks) {
        // Redden during the final 20 seconds before the dangerous phase.
        long rampTicks = Math.min(20L * 20L, Math.max(1L, totalTicks));
        float elapsed = progress * Math.max(0L, totalTicks);
        return 0.90F * smooth((elapsed - (totalTicks - rampTicks)) / rampTicks);
    }

    /** Background shake; warning impulses are scheduled separately with the audio. */
    public static float trauma(BlowoutPhase phase, float progress, boolean sheltered) {
        float p = clamp(progress);
        float amount = switch (phase) {
            case WARNING -> 0.10F * smooth((p - 0.85F) / 0.15F);
            case STRIKE -> 0.26F + 0.08F * smooth(p / 0.30F);
            default -> 0.0F;
        };
        return amount * (sheltered ? 0.32F : 1.0F);
    }

    /** Multiplicative world grade: keeps surface detail while removing bright daylight. */
    public static float lightMultiplier(float intensity, int channel) {
        float strength = clamp(intensity);
        float reduction = switch (channel) {
            case 0 -> 0.20F;
            case 1 -> 0.65F;
            default -> 0.72F;
        };
        return 1.0F - reduction * strength;
    }

    private static float smooth(float value) {
        float p = clamp(value);
        return p * p * (3.0F - 2.0F * p);
    }

    private static float clamp(float value) {
        return Float.isFinite(value) ? Math.max(0.0F, Math.min(1.0F, value)) : 0.0F;
    }
}
