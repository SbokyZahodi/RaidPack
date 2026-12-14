package com.raidpack.ai.client;

import com.raidpack.movement.SprintMotion;

/**
 * Camera-space hold and active field-scanning motion for the AS-4M field scanner.
 * Pure math — testable without Minecraft runtime.
 */
public final class ScannerHoldMotion {
    public record Pose(float x, float y, float z, float pitch, float yaw, float roll) { }

    public static final float SCALE = 0.56F;
    public static final float DRAW_TICKS = 10.0F;
    public static final float POWER_ON_START = 4.0F;
    public static final float POWER_ON_END = 10.0F;

    private ScannerHoldMotion() { }

    public static Pose sample(float age, float walkingPhase, float walking, float lowered,
                              float yawDelta, float pitchDelta, float scanWeight, float scanTime,
                              boolean right, float sprint, float sprintGait) {
        float side = right ? 1.0F : -1.0F;
        float rise = smooth(age / DRAW_TICKS);
        float low = smooth(lowered);
        float scan = smooth(scanWeight) * (1.0F - low * 0.75F);
        float sprintAmt = clamp(sprint, 0.0F, 1.0F);

        // Keep screen legible while retaining grounded body motion.
        float carrySway = 0.36F;
        float stride = clamp(walking, 0.0F, 1.0F) * (1.0F - low * 0.6F) * (1.0F - sprintAmt * 0.65F) * carrySway;
        float breath = (float) Math.sin(age * 0.075F) * (1.0F - scan * 0.65F);
        float settleAge = Math.max(0.0F, age - 4.0F);
        float settle = (float) (Math.sin(settleAge * 0.45F) * Math.exp(-settleAge * 0.32F)) * rise;
        float yawLag = clamp(yawDelta, -12.0F, 12.0F) * 0.35F;
        float pitchLag = clamp(pitchDelta, -10.0F, 10.0F) * 0.35F;

        // Athletic sprint carry sway (matches DetectorHoldMotion cadence).
        float runCycle = walkingPhase * SprintMotion.FIRST_PERSON_CYCLE_SCALE;
        float runStride = sprintAmt * clamp(sprintGait, 0.0F, 1.0F) * (1.0F - low) * carrySway;
        float walkY = (float) Math.cos(runCycle) * stride * 0.004F;
        float runX = (float) Math.sin(runCycle) * runStride * 0.015F;
        float runY = ((float) Math.cos(runCycle * 2.0F) * 0.010F
                + (float) Math.cos(runCycle) * 0.005F) * runStride;
        float runZ = -(float) Math.cos(runCycle) * runStride * 0.008F;
        float runPitch = (float) Math.cos(runCycle) * runStride * 3.0F;
        float runYaw = side * (float) Math.sin(runCycle) * runStride * 2.2F;
        float runRoll = side * (float) Math.sin(runCycle) * runStride * 3.8F;

        // Active arch-anomaly field scan: purposeful forearm arc left-to-right with gentle wrist turn
        // and restrained field tremor so the player immediately reads that scanning is underway.
        float sweepPhase = scanTime * 0.145F;
        float rawSweep = (float) Math.sin(sweepPhase) + 0.14F * (float) Math.sin(2.0F * sweepPhase + 0.4F);
        float sweep = clamp(rawSweep / 1.14F, -1.0F, 1.0F);
        float fieldTremor = (float) (Math.sin(scanTime * 0.92F) * Math.cos(scanTime * 0.37F));

        float scanX = (-side * 0.028F + sweep * 0.052F) * scan;
        float scanY = (0.026F - sweep * sweep * 0.009F + (float) Math.cos(sweepPhase * 2.0F) * 0.004F
                + fieldTremor * 0.0020F) * scan;
        float scanZ = (-0.016F + (float) Math.cos(sweepPhase) * 0.006F) * scan;
        float scanPitch = (2.4F + fieldTremor * 0.65F) * scan;
        float scanYaw = (-sweep * 9.5F) * scan;
        float scanRoll = (-sweep * 5.2F) * scan;

        return new Pose(
                side * (0.245F + (1.0F - rise) * 0.17F + low * 0.09F)
                        + (float) Math.sin(walkingPhase * 0.8F) * stride * 0.007F
                        + runX - yawLag * 0.0011F + scanX,
                -0.180F - (1.0F - rise) * 0.54F - low * 0.20F
                        + breath * 0.0025F + walkY + runY + settle * 0.011F - pitchLag * 0.0008F + scanY,
                -0.555F + (1.0F - rise) * 0.12F + low * 0.06F + runZ + scanZ,
                -8.5F + (1.0F - rise) * 22.0F + low * 18.0F + runPitch + pitchLag * 0.15F + scanPitch,
                side * (-14.0F + (1.0F - rise) * 18.0F + low * 8.0F) + runYaw - yawLag * 0.16F + scanYaw,
                side * (-2.5F - (1.0F - rise) * 15.0F - low * 9.0F + settle * 1.8F)
                        + (float) Math.sin(walkingPhase * 0.8F) * stride * 1.1F + runRoll + scanRoll
        );
    }

    /** Normalized 0..1 OLED screen warm-up glow as the scanner is raised. */
    public static float screenGlow(float age) {
        return smooth((age - POWER_ON_START) / (POWER_ON_END - POWER_ON_START));
    }

    /** Third-person arm yaw sweep offset (radians) while actively scanning an anomaly field. */
    public static float thirdPersonScanYaw(float scanTime, float scanWeight) {
        float w = smooth(scanWeight);
        if (w <= 0.001F) return 0.0F;
        return (float) Math.sin(scanTime * 0.145F) * 0.24F * w;
    }

    public static float smooth(float value) {
        float t = clamp(value, 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
