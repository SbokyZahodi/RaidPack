package com.example.examplemod.client;

import com.example.examplemod.anomalies.AnomalyType;

final class AnomalyVolumeParams {
    record Shape(float rx, float ry, float rz, float yCenter, boolean fullSphere) {
    }

    private AnomalyVolumeParams() {
    }

    static Shape shape(AnomalyType type) {
        return switch (type) {
            case ELECTRA -> new Shape(0.72F, 0.42F, 0.72F, 0.02F, false);
            case KISSEL -> new Shape(0.96F, 0.28F, 0.96F, 0.0F, false);
            case CAROUSEL -> new Shape(0.88F, 0.62F, 0.88F, 0.02F, false);
            case TRAMPOLINE -> new Shape(0.66F, 0.42F, 0.66F, 0.42F, true);
            case STEAM -> new Shape(0.52F, 0.78F, 0.52F, 0.78F, true);
            case FUNNEL -> new Shape(0.90F, 0.70F, 0.90F, 0.08F, false);
            case LIGHTER -> new Shape(0.34F, 0.58F, 0.34F, 0.58F, true);
            case BLACKHOLE -> new Shape(0.62F, 0.62F, 0.62F, 0.48F, true);
        };
    }

    static float warp(AnomalyType type) {
        return switch (type) {
            case ELECTRA -> 0.55F;
            case KISSEL -> 0.48F;
            case CAROUSEL -> 0.92F;
            case TRAMPOLINE -> 0.70F;
            case STEAM -> 0.58F;
            case FUNNEL -> 1.05F;
            case LIGHTER -> 1.20F;
            case BLACKHOLE -> 1.35F;
        };
    }

    static float chromatic(AnomalyType type) {
        return switch (type) {
            case ELECTRA -> 1.0F;
            case KISSEL -> 0.35F;
            case CAROUSEL -> 0.25F;
            case TRAMPOLINE -> 0.40F;
            case STEAM -> 0.15F;
            case FUNNEL -> 0.55F;
            case LIGHTER -> 0.45F;
            case BLACKHOLE -> 0.80F;
        };
    }

    static float density(AnomalyType type) {
        return switch (type) {
            case ELECTRA -> 0.42F;
            case KISSEL -> 0.72F;
            case CAROUSEL -> 0.50F;
            case TRAMPOLINE -> 0.38F;
            case STEAM -> 0.55F;
            case FUNNEL -> 0.48F;
            case LIGHTER -> 0.22F;
            case BLACKHOLE -> 0.62F;
        };
    }

    static int stainRgb(AnomalyType type) {
        return switch (type) {
            case ELECTRA -> 0x0A121C;
            case KISSEL -> 0x142808;
            case CAROUSEL -> 0x1E1A14;
            case TRAMPOLINE -> 0x16181A;
            case STEAM -> 0x121416;
            case FUNNEL -> 0x101418;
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
