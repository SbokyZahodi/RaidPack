package com.example.examplemod.ai.ambient;

/** Procedural humanoid clips in radians/model pixels, independent of Minecraft and frame rate. */
public final class NpcPose {
    private NpcPose() {}
    // body, head, right arm, left arm, right leg, left leg; xyz Euler angles per joint.
    public record Frame(float height, float[] angles) {}

    public static Frame sample(NpcActivity activity, long personality, float time, float stride, float movement) {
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

    public static Frame blend(Frame first, Frame second, float fraction) {
        float t = Math.max(0, Math.min(1, fraction));
        t = t * t * (3 - 2 * t);
        float[] a = new float[18];
        for (int i = 0; i < a.length; i++) a[i] = first.angles[i] + (second.angles[i] - first.angles[i]) * t;
        return new Frame(first.height + (second.height - first.height) * t, a);
    }
    private static float sin(float a) { return (float) Math.sin(a); }
    private static float cos(float a) { return (float) Math.cos(a); }
}
