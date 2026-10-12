package com.example.examplemod.blowout;

/** Shared phase curves; independent of Minecraft and the user's phase durations. */
public final class BlowoutPresentation {
    private BlowoutPresentation() { }

    public static float progress(long remaining, long total) {
        return total <= 0L ? 0.0F : clamp(1.0F - remaining / (float) total);
    }

    public static float intensity(BlowoutPhase phase, float progress) {
        float p = clamp(progress);
        if (phase == null) return 0.0F;
        return switch (phase) {
            case WARNING -> 0.02F + 0.88F * smooth(p);
            case STRIKE -> 0.90F + 0.10F * smooth(p / 0.30F);
            case FADING -> 1.0F - smooth(p);
            case IDLE, PRESSURE -> 0.0F;
        };
    }

    /** No opening shake: first tremors at the very end of warning, peak later in strike. */
    public static float trauma(BlowoutPhase phase, float progress, boolean sheltered) {
        float p = clamp(progress);
        float amount = switch (phase) {
            case WARNING -> 0.10F * smooth((p - 0.85F) / 0.15F);
            case STRIKE -> 0.10F + 0.68F * smooth((p - 0.08F) / 0.34F);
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
