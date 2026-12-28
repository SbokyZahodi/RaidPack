package com.raidpack.client;

/** Detector cadence and psi voice gain for synchronized 0..1000 doses and zone approach warnings. */
public final class ContaminationSoundProfile {
    public static final float BIO_VOLUME = 0.48F;
    public static final long GEIGER_CALM_INTERVAL_MS = 1100L;
    public static final long GEIGER_PANIC_INTERVAL_MS = 70L;
    public static final float GEIGER_VOLUME = 0.65F;
    public static final float PSI_MIN_VOLUME = 0.03F;
    public static final float PSI_MAX_VOLUME = 0.55F;

    private ContaminationSoundProfile() { }

    private static float fraction(int dose) {
        return Math.max(0, Math.min(1000, dose)) / 1000.0F;
    }

    private static float clamp01(float value) {
        return Float.isNaN(value) || value <= 0.0F ? 0.0F : Math.min(1.0F, value);
    }

    public static int bioIntervalTicks(int dose) {
        return dose <= 0 ? 0 : Math.round(18.0F - 8.0F * fraction(dose));
    }

    /** Bio-detector cadence with early warning ticks (28..18) when approaching a bio zone. */
    public static int bioIntervalTicks(int dose, float proximity) {
        if (dose > 0) {
            return bioIntervalTicks(dose);
        }
        float p = clamp01(proximity);
        return p <= 0.0F ? 0 : Math.round(28.0F - 10.0F * p);
    }

    public static float bioPitch(int dose) {
        return 0.90F + 0.09F * fraction(dose);
    }

    public static float bioPitch(int dose, float proximity) {
        if (dose > 0) {
            return bioPitch(dose);
        }
        float p = clamp01(proximity);
        return p <= 0.0F ? 0.90F : 0.84F + 0.06F * p;
    }

    public static float bioVolume(int dose, float proximity) {
        if (dose > 0) {
            return BIO_VOLUME;
        }
        float p = clamp01(proximity);
        return p <= 0.0F ? 0.0F : 0.24F + 0.20F * p;
    }

    /** Geiger base click interval in milliseconds, with early warning (1500..1100 ms) near radiation zones. */
    public static long geigerIntervalMs(int dose, float proximity) {
        if (dose > 0) {
            return Math.round(GEIGER_CALM_INTERVAL_MS
                    + (GEIGER_PANIC_INTERVAL_MS - GEIGER_CALM_INTERVAL_MS) * fraction(dose));
        }
        float p = clamp01(proximity);
        return p <= 0.0F ? 0L : Math.round(1500.0F - 400.0F * p);
    }

    public static float geigerVolume(int dose, float proximity) {
        if (dose > 0) {
            return GEIGER_VOLUME;
        }
        float p = clamp01(proximity);
        return p <= 0.0F ? 0.0F : 0.34F + 0.26F * p;
    }

    public static float psiVolume(int dose) {
        return dose <= 0 ? 0.0F : PSI_MIN_VOLUME + (PSI_MAX_VOLUME - PSI_MIN_VOLUME) * fraction(dose);
    }
}
