package com.example.examplemod.client;

/** Detector cadence and psi voice gain for the synchronized 0..1000 dose. */
public final class ContaminationSoundProfile {
    private ContaminationSoundProfile() { }

    private static float fraction(int dose) {
        return Math.max(0, Math.min(1000, dose)) / 1000.0F;
    }

    public static int bioIntervalTicks(int dose) {
        return dose <= 0 ? 0 : Math.round(18.0F - 8.0F * fraction(dose));
    }

    public static float bioPitch(int dose) {
        return 0.90F + 0.09F * fraction(dose);
    }

    public static float psiVolume(int dose) {
        return dose <= 0 ? 0.0F : 0.20F + 0.35F * fraction(dose);
    }
}
