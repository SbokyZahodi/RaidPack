package com.example.examplemod.client;

import com.example.examplemod.anomalies.AnomalyType;

final class AnomalyVolumeParams {
    record Shape(float rx, float ry, float rz, float yCenter, boolean fullSphere) {
    }

    private AnomalyVolumeParams() {
    }

    /** Only heat/gravity-lens fields draw world-space refraction; Carousel/Electra/Kissel/Steam stay crisp without lens domes. */
    static boolean hasWorldVolume(AnomalyType type) {
        return type == AnomalyType.TRAMPOLINE || type == AnomalyType.LIGHTER || type == AnomalyType.BLACKHOLE;
    }

    static Shape shape(AnomalyType type) {
        return switch (type) {
            case ELECTRA -> new Shape(0.75F, 0.45F, 0.75F, 0.02F, false);
            case KISSEL -> new Shape(0.96F, 0.28F, 0.96F, 0.0F, false);
            case CAROUSEL -> new Shape(0.88F, 0.65F, 0.88F, 0.02F, false);
            case TRAMPOLINE -> new Shape(0.74F, 0.32F, 0.74F, 0.14F, false);
            case STEAM -> new Shape(0.72F, 0.40F, 0.72F, 0.36F, true);
            case LIGHTER -> new Shape(0.42F, 0.62F, 0.42F, 0.56F, true);
            case BLACKHOLE -> new Shape(0.56F, 0.56F, 0.56F, 0.46F, true);
        };
    }

    static float warp(AnomalyType type) {
        return switch (type) {
            case ELECTRA -> 0.35F;
            case KISSEL -> 0.25F;
            case CAROUSEL -> 0.60F;
            case TRAMPOLINE -> 0.48F;
            case STEAM -> 0.28F;
            case LIGHTER -> 0.72F;
            case BLACKHOLE -> 0.72F;
        };
    }

    static float chromatic(AnomalyType type) {
        return switch (type) {
            case ELECTRA -> 0.75F;
            case KISSEL -> 0.20F;
            case CAROUSEL -> 0.15F;
            case TRAMPOLINE -> 0.30F;
            case STEAM -> 0.12F;
            case LIGHTER -> 0.35F;
            case BLACKHOLE -> 0.25F;
        };
    }

    static float density(AnomalyType type) {
        return switch (type) {
            case ELECTRA -> 0.28F;
            case KISSEL -> 0.36F;
            case CAROUSEL -> 0.32F;
            case TRAMPOLINE -> 0.38F;
            case STEAM -> 0.40F;
            case LIGHTER -> 0.32F;
            case BLACKHOLE -> 0.42F;
        };
    }

    static int stainRgb(AnomalyType type) {
        return switch (type) {
            case ELECTRA -> 0x0A121C;
            case KISSEL -> 0x142808;
            case CAROUSEL -> 0x1E1A14;
            case TRAMPOLINE -> 0x16181A;
            case STEAM -> 0x121416;
            case LIGHTER -> 0x140A06;
            case BLACKHOLE -> 0x0A0812;
        };
    }

    static int stainAlpha(AnomalyType type) {
        return switch (type) {
            case KISSEL -> 90;
            case LIGHTER -> 70;
            case CAROUSEL -> 55;
            case BLACKHOLE -> 60;
            case STEAM -> 40;
            default -> 48;
        };
    }

    static float stainRadius(AnomalyType type) {
        return switch (type) {
            case KISSEL, TRAMPOLINE -> 1.05F;
            case LIGHTER -> 0.55F;
            case BLACKHOLE -> 0.72F;
            case STEAM -> 0.62F;
            default -> 0.92F;
        };
    }
}