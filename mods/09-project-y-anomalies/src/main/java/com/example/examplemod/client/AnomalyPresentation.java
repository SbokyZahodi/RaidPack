package com.example.examplemod.client;

import com.example.examplemod.anomalies.AnomalyType;

/** Presentation only: no damage, movement or trap timing changes. */
public final class AnomalyPresentation {
    public record Profile(int color, int flashColor, int lifetime, float decay,
                          float shake, float flash, float fov) { }
    private AnomalyPresentation() { }
    private static final Profile[] PROFILES = java.util.Arrays.stream(AnomalyType.values())
            .map(AnomalyPresentation::createProfile).toArray(Profile[]::new);
    public static Profile profile(AnomalyType type) {
        return PROFILES[type.ordinal()];
    }
    private static Profile createProfile(AnomalyType type) {
        return switch (type) {
            case ELECTRA -> new Profile(0x699DD6, 0xDCEFFF, 22, 0.14F, 0.85F, 1.0F, 2.0F);
            case KISSEL -> new Profile(0x87B82A, 0xB0DF54, 18, 0.065F, 0.25F, 0.35F, -1.0F);
            case CAROUSEL -> new Profile(0x968775, 0xC6BBA8, 28, 0.075F, 0.60F, 0.40F, 2.5F);
            case TRAMPOLINE -> new Profile(0xA0ADB0, 0xE0E6E2, 24, 0.12F, 0.70F, 0.60F, 3.5F);
            case STEAM -> new Profile(0xB8C6CC, 0xDDE8E8, 18, 0.07F, 0.30F, 0.40F, -1.5F);
            case FUNNEL -> new Profile(0x667C8B, 0x9DAEBD, 30, 0.075F, 0.65F, 0.35F, -3.0F);
            case LIGHTER -> new Profile(0xCD6027, 0xFFBA65, 20, 0.10F, 0.70F, 0.85F, 2.5F);
            case BLACKHOLE -> new Profile(0x685477, 0x33233F, 34, 0.06F, 0.55F, 0.80F, -4.0F);
        };
    }
    public static float daylight(long dayTime, float partialTick) {
        double phase = (Math.floorMod(dayTime, 24000L) + partialTick - 6000.0) * Math.PI / 12000.0;
        return (float) Math.max(0.0, Math.min(1.0, Math.cos(phase) * 2.0 + 0.5));
    }

    /** Smooth dusk/dawn; keep a faint silhouette at night. */
    public static float nightBrightness(AnomalyType type, float daylight) {
        if (type == AnomalyType.ELECTRA || type == AnomalyType.KISSEL) return 1.0F;
        float t = Math.max(0.0F, Math.min(1.0F, daylight));
        return 0.18F + 0.82F * t * t * (3.0F - 2.0F * t);
    }
    /** Strong contact, small nearby reaction, zero outside the local impact radius. */
    public static float proximity(double distance, double contactRadius) {
        double radius = Math.max(1.5, contactRadius);
        if (!Double.isFinite(distance) || distance >= radius + 8.0) return 0;
        if (distance <= radius) return 1;
        double t = (distance - radius) / 8.0;
        return (float) Math.pow(1 - t, 3);
    }
}
