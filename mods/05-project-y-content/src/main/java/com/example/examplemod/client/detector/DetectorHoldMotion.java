package com.example.examplemod.client.detector;

import com.example.examplemod.movement.SprintMotion;

/** Camera-space device presentation independent of vanilla equip/swing transforms. */
public final class DetectorHoldMotion {
    public record Pose(float x, float y, float z, float pitch, float yaw, float roll) { }
    public static final float SCALE = .85F;
    public static final float DRAW_TICKS = 10;
    public static final float POWER_ON_START = 7.0F;
    public static final float POWER_ON_END = 14.0F;

    private DetectorHoldMotion() { }

    public static Pose sample(float age, float walkingPhase, float walking, float lowered,
                              float yawDelta, float pitchDelta, float contact, boolean right) {
        return sample(age, walkingPhase, walking, lowered, yawDelta, pitchDelta, contact, right, false);
    }

    public static Pose sample(float age, float walkingPhase, float walking, float lowered,
                              float yawDelta, float pitchDelta, float contact, boolean right,
                              boolean radar) {
        return sample(age, walkingPhase, walking, lowered, yawDelta, pitchDelta, contact, right,
                radar, 0.0F, 0.0F);
    }

    public static Pose sample(float age, float walkingPhase, float walking, float lowered,
                              float yawDelta, float pitchDelta, float contact, boolean right,
                              boolean radar, float sprint, float sprintGait) {
        float side = right ? 1 : -1;
        float rise = smooth(age / DRAW_TICKS), low = smooth(lowered), focus = smooth(contact);
        float sprintAmt = clamp(sprint, 0, 1);
        // Steady the radar screen while retaining the rhythm of the carry.
        float carrySway = radar ? .32F : 1.0F;
        float stride = clamp(walking, 0, 1) * (1 - low * .6F) * (1 - sprintAmt * .65F) * carrySway;
        float breath = radar ? 0.0F : (float) Math.sin(age * .085F);
        float settleAge = Math.max(0, age - 4);
        float settle = (float) (Math.sin(settleAge * .48F) * Math.exp(-settleAge * .30F)) * rise;
        float lagScale = radar ? 0.0F : 1.0F;
        float yawLag = clamp(yawDelta, -12, 12) * lagScale;
        float pitchLag = clamp(pitchDelta, -10, 10) * lagScale;

        // Power-on thumb/switch press motion for Radar (ticks 7..14)
        float powerPulse = 0.0F;
        if (radar && age >= POWER_ON_START && age <= POWER_ON_END) {
            float p = (age - POWER_ON_START) / (POWER_ON_END - POWER_ON_START);
            powerPulse = (float) Math.sin(p * Math.PI);
            powerPulse = powerPulse * powerPulse;
        }

        // Athletic running carry sway: keeps the detector raised and readable while swaying with the stride.
        float runCycle = walkingPhase * SprintMotion.FIRST_PERSON_CYCLE_SCALE;
        float runStride = sprintAmt * clamp(sprintGait, 0, 1) * (1 - low) * carrySway;
        // Use the slower carry rhythm at walking speed, with a steady wrist for reading the screen.
        float steadyWalk = radar ? 1.0F - sprintAmt : 0.0F;
        float walkingSway = stride * (1.0F - steadyWalk);
        float radarWalkY = (float) Math.cos(runCycle) * stride * steadyWalk * .0035F;
        float runX = (float) Math.sin(runCycle) * runStride * .014F;
        float runY = ((float) Math.cos(runCycle * 2.0F) * .010F
                + (float) Math.cos(runCycle) * .005F) * runStride;
        float runZ = -(float) Math.cos(runCycle) * runStride * .008F;
        float runPitch = (float) Math.cos(runCycle) * runStride * 3.0F;
        float runYaw = side * (float) Math.sin(runCycle) * runStride * 2.2F;
        float runRoll = side * (float) Math.sin(runCycle) * runStride * 4.0F;

        return new Pose(
                side * (.255F + (1 - rise) * .17F + low * .09F - powerPulse * .022F)
                        + (float) Math.sin(walkingPhase * .8F) * walkingSway * .009F
                        + runX - yawLag * .0012F,
                -.230F - (1 - rise) * .55F - low * .20F + focus * .025F
                        + breath * .003F + (float) Math.cos(walkingPhase * 1.6F) * walkingSway * .006F + radarWalkY
                        + runY + settle * .012F - pitchLag * .0008F + powerPulse * .018F,
                -.565F + (1 - rise) * .12F + low * .06F + runZ + powerPulse * .028F,
                -11F + (1 - rise) * 23F + low * 18F - focus * 3F + runPitch + pitchLag * .16F + powerPulse * 4.5F,
                side * (-12F + (1 - rise) * 19F + low * 8F + powerPulse * 5.0F) + runYaw - yawLag * .18F,
                side * (-3.5F - (1 - rise) * 16F - low * 10F + settle * 2F - powerPulse * 4.0F)
                        + (float) Math.sin(walkingPhase * .8F) * walkingSway * 1.3F + runRoll);
    }

    /** Normalized 0..1 screen brightness during Radar power-on (lights up at tick 8..14). */
    public static float radarScreenGlow(float age) {
        return smooth((age - 8.0F) / 6.0F);
    }

    public static float smooth(float value) {
        float t = clamp(value, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
