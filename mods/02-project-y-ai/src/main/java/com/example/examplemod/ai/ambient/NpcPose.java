package com.example.examplemod.ai.ambient;

/** Procedural humanoid clips in radians/model pixels, independent of Minecraft and frame rate. */
public final class NpcPose {
    private NpcPose() {}
    // body, head, right arm, left arm, right leg, left leg; xyz Euler angles per joint.
    public record Frame(float height, float[] angles, float hipShift, float torsoFollow,
                        float rightLegOffset, float leftLegOffset) {
        private Frame(float height, float[] angles) {
            this(height, angles, 0, 0, 0, 0);
        }
    }

    public static Frame sample(NpcActivity activity, long personality, float time, float stride, float movement) {
        if (activity == NpcActivity.SHAMBLE) return shamble(personality, time, stride / 4, movement);
        float[] a = new float[18];
        int style = Math.floorMod(personality, 3);
        float phase = time + Math.floorMod(personality, 97);
        float breathe = sin(phase * .08F) * .025F;
        float walk = cos(stride * .6662F) * Math.min(1, movement);
        float arm = walk * (.5F + style * .12F);
        float height = 0;
        a[6] = -arm + breathe; a[9] = arm + breathe;
        a[8] = .035F + style * .015F; a[11] = -a[8];
        a[12] = walk * (1.05F + style * .1F); a[15] = -a[12];
        a[0] = style == 1 ? .06F * movement : 0;
        a[1] = walk * .035F;
        a[2] = sin(stride * .6662F) * movement * .02F;
        switch (activity) {
            case LOW_READY -> { a[6] = -.65F + walk * .08F; a[9] = -.8F - walk * .06F;
                a[7] = -.2F; a[10] = .38F; }
            case STRETCH -> { float reach = .5F - .5F * cos(phase * .065F);
                a[6] = -2.65F * reach; a[9] = a[6]; a[8] = .12F + reach * .3F;
                a[11] = -a[8]; a[0] = -.08F * reach; }
            case CHECK_GEAR -> { a[3] = .35F; a[6] = -.85F + sin(phase * .17F) * .08F;
                a[9] = -.9F; a[7] = -.6F; a[10] = .6F; }
            case TALK -> { a[6] = -.6F + sin(phase * .13F) * .25F;
                a[8] = .3F + sin(phase * .09F) * .15F; a[3] = sin(phase * .1F) * .06F; }
            case SIT, WARM_HANDS, LIGHT_FIRE -> {
                height = 8;
                a[12] = a[15] = -1.35F;
                a[13] = -.28F; a[16] = .28F; a[14] = .12F; a[17] = -.12F;
                a[0] = .12F; a[6] = a[9] = -.55F; a[3] = .1F;
                if (activity == NpcActivity.WARM_HANDS) {
                    a[6] = -1.05F + breathe; a[9] = -1.05F - breathe;
                    a[7] = -.18F; a[10] = .18F;
                } else if (activity == NpcActivity.LIGHT_FIRE) {
                    a[0] = .3F; a[3] = .45F;
                    a[6] = -1.25F + sin(phase * .4F) * .18F;
                    a[9] = -1.15F; a[7] = -.25F; a[10] = .25F;
                }
            }
            case SEARCH -> { a[0] = .3F; a[3] = .5F;
                a[6] = -.95F + sin(phase * .22F) * .18F;
                a[9] = -.8F - sin(phase * .22F) * .12F; }
            default -> { }
        }
        return new Frame(height, a);
    }

    public static final float SHAMBLE_CYCLE_BLOCKS = .76F;
    public static final float LEG_LENGTH = 12;
    private static final float BOOT_HALF_SIZE = 2;

    public static Frame shamble(long personality, float time, float distance, float movement) {
        float[] a = new float[18];
        float phase = cycle(distance / SHAMBLE_CYCLE_BLOCKS);
        float amount = ease(Math.max(0, Math.min(1, movement)));
        int side = (personality & 1) == 0 ? 1 : -1;
        // The stronger leg receives the weight first. The other foot stays down longer
        // and comes forward close to the ground, landing closer to the hips.
        Foot strong = foot(phase, .60F, 4.25F, 1.05F);
        Foot weak = foot(cycle(phase - .55F), .66F, 2.9F, .38F);
        float load = cos((float) (2 * Math.PI) * (phase - .15F));
        float hipShift = side * (.22F + .52F * load * amount);
        float height = .27F + (.21F * strong.lift + .28F * weak.lift) * amount;

        // Shoulder and head response trails the weight transfer. The shorter arm swing
        // on the weak side keeps the silhouette unbalanced even at the same speed.
        float shoulder = sin((float) (2 * Math.PI) * (phase - .21F)) * amount;
        float breath = sin((time + Math.floorMod(personality, 97)) * .07F);
        a[0] = .19F + .035F * amount + .025F * shoulder;
        a[1] = .055F * shoulder * side;
        a[2] = side * (.045F + .04F * load * amount);
        a[3] = .12F + .025F * breath + .035F * shoulder;
        a[5] = side * (.065F - .025F * shoulder);
        int strongArm = side > 0 ? 9 : 6;
        int weakArm = side > 0 ? 6 : 9;
        a[strongArm] = -.08F + .12F * shoulder;
        a[weakArm] = -.17F - .05F * shoulder;
        a[8] = .10F; a[11] = -.10F;

        Foot right = side > 0 ? weak : strong;
        Foot left = side > 0 ? strong : weak;
        float rightOffset = placeLeg(a, 12, right, hipShift, height, amount);
        float leftOffset = placeLeg(a, 15, left, hipShift, height, amount);
        return new Frame(height, a, hipShift, 1, rightOffset, leftOffset);
    }

    private record Foot(float reach, float lift) {}

    private static Foot foot(float phase, float support, float reach, float lift) {
        float travel = SHAMBLE_CYCLE_BLOCKS * 16;
        if (phase <= support) return new Foot(reach - travel * phase, 0);
        float swing = (phase - support) / (1 - support);
        // The swing joins the planted trajectory at matching velocity at both ends.
        float arc = 4 * swing * (1 - swing);
        return new Foot(reach + travel * (ease(swing) - phase), lift * arc * arc);
    }

    private static float placeLeg(float[] angles, int base, Foot foot, float shift, float height, float amount) {
        float pitch = (float) Math.asin(-foot.reach * amount / LEG_LENGTH);
        float vertical = LEG_LENGTH * cos(pitch);
        float roll = (float) Math.asin(shift / vertical);
        angles[base] = pitch;
        angles[base + 2] = roll;
        // Contact rolls between the heel and toe of the rigid boot without sinking below the ground.
        float lowestEdge = vertical * cos(roll)
                + BOOT_HALF_SIZE * (Math.abs(sin(roll)) + Math.abs(sin(pitch) * cos(roll)));
        return LEG_LENGTH - lowestEdge - height - foot.lift * amount;
    }

    public static Frame blend(Frame first, Frame second, float fraction) {
        float t = ease(Math.max(0, Math.min(1, fraction)));
        float[] a = new float[18];
        for (int i = 0; i < a.length; i++) a[i] = lerp(t, first.angles[i], second.angles[i]);
        return new Frame(lerp(t, first.height, second.height), a, lerp(t, first.hipShift, second.hipShift),
                lerp(t, first.torsoFollow, second.torsoFollow), lerp(t, first.rightLegOffset, second.rightLegOffset),
                lerp(t, first.leftLegOffset, second.leftLegOffset));
    }
    private static float cycle(float phase) { return phase - (float) Math.floor(phase); }
    private static float ease(float t) { return t * t * (3 - 2 * t); }
    private static float lerp(float t, float a, float b) { return a + (b - a) * t; }
    private static float sin(float a) { return (float) Math.sin(a); }
    private static float cos(float a) { return (float) Math.cos(a); }
}
