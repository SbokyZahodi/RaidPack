package com.example.examplemod.client.detector;

/** Camera-space device presentation independent of vanilla equip/swing transforms. */
public final class DetectorHoldMotion {
    public record Pose(float x, float y, float z, float pitch, float yaw, float roll) { }
    public static final float SCALE = .78F;
    public static final float DRAW_TICKS = 10;

    private DetectorHoldMotion() { }

    public static Pose sample(float age, float walkingPhase, float walking, float lowered,
                              float yawDelta, float pitchDelta, float contact, boolean right) {
        float side = right ? 1 : -1;
        float rise = smooth(age / DRAW_TICKS), low = smooth(lowered), focus = smooth(contact);
        float stride = clamp(walking, 0, 1) * (1 - low * .6F);
        float breath = (float) Math.sin(age * .085F);
        float settleAge = Math.max(0, age - 4);
        float settle = (float) (Math.sin(settleAge * .48F) * Math.exp(-settleAge * .30F)) * rise;
        float yawLag = clamp(yawDelta, -12, 12), pitchLag = clamp(pitchDelta, -10, 10);
        return new Pose(
                side * (.30F + (1 - rise) * .17F + low * .09F)
                        + (float) Math.sin(walkingPhase * .8F) * stride * .009F - yawLag * .0012F,
                -.32F - (1 - rise) * .55F - low * .20F + focus * .025F
                        + breath * .003F + (float) Math.cos(walkingPhase * 1.6F) * stride * .006F
                        + settle * .012F - pitchLag * .0008F,
                -.66F + (1 - rise) * .12F + low * .06F,
                -7F + (1 - rise) * 23F + low * 18F - focus * 3F + pitchLag * .16F,
                side * (-9F + (1 - rise) * 19F + low * 8F) - yawLag * .18F,
                side * (-5F - (1 - rise) * 16F - low * 10F + settle * 2F)
                        + (float) Math.sin(walkingPhase * .8F) * stride * 1.3F);
    }

    public static float smooth(float value) {
        float t = clamp(value, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
