package com.example.examplemod.content;

/** Authored hammer arc, independent of the six-tick vanilla hand swing. Angles are in degrees. */
public final class SledgehammerMotion {
    public static final float STRIKE_TICKS = 14;
    public static final float SCALE = .90F;
    public static final float HOLD_GRIP_Y = -.24F;
    public record Pose(float x, float y, float z, float pitch, float yaw, float roll) { }
    public record Arm(float pitch, float yaw, float roll) { }
    public record Body(Arm holding, Arm torso) { }

    // One-handed wrist/forearm arc: anticipation, lift, strike, follow-through, recovery.
    private static final float[] TIMES = {0, .12F, .30F, .55F, .68F, .82F, 1};
    private static final float[][] HAND = {
            {.43F, .45F, .48F, .30F, .28F, .37F, .43F},
            {-.48F, -.46F, -.37F, -.45F, -.55F, -.52F, -.48F},
            {-.72F, -.74F, -.79F, -.84F, -.82F, -.76F, -.72F},
            {-8, 3, 30, -48, -64, -26, -8},
            {-15, -18, -22, -4, 2, -9, -15},
            {-12, -16, -24, 2, 8, -4, -12}
    };
    private static final float[][] HOLDING = {
            {-42, -51, -95, -43, -18, -34, -42},
            {-8, -11, -18, 0, 6, -3, -8},
            {8, 11, 18, 3, -5, 2, 8}
    };
    private static final float[][] TORSO = {
            {0, -1, -5, 4, 7, 3, 0},
            {0, -2, -8, 4, 8, 3, 0},
            {0, 0, -2, 1, 2, 1, 0}
    };

    private SledgehammerMotion() { }

    public static Pose sample(float time, float walk, float gait, float progress, float equip,
                              float lowered, float yawLag, float pitchLag, boolean right) {
        float side = right ? 1 : -1;
        float t = clamp(progress), attack = envelope(t);
        float run = smooth(lowered) * (1 - attack * .9F);
        float stride = clamp(gait) * (1 - attack * .85F);
        float lateral = (float) Math.sin(walk * .75F), vertical = (float) Math.cos(walk * 1.5F);
        float breath = (float) Math.sin(time * .075F) * (1 - run * .7F) * (1 - attack);
        return new Pose(
                side * (lerp(run, track(t, HAND[0]), .43F) + lateral * stride * .009F) - yawLag * .0015F,
                lerp(run, track(t, HAND[1]), -.68F) + breath * .004F + vertical * stride * .008F - smooth(equip) * .65F - pitchLag * .001F,
                lerp(run, track(t, HAND[2]), -.68F) + lateral * stride * .004F,
                lerp(run, track(t, HAND[3]), -35) + pitchLag * .20F + vertical * stride * .8F,
                side * lerp(run, track(t, HAND[4]), -5) - yawLag * .22F,
                side * (lerp(run, track(t, HAND[5]), -8) + lateral * stride * (1 + run)));
    }

    public static Body body(float progress, float lowered, float gait, float walk, boolean right) {
        float side = right ? 1 : -1, t = clamp(progress);
        float attack = envelope(t), run = smooth(lowered) * (1 - attack * .9F);
        float step = (float) Math.sin(walk * .75F) * clamp(gait) * (1 - attack) * run * 3;
        return new Body(
                new Arm(lerp(run, track(t, HOLDING[0]), -35) + step,
                        side * lerp(run, track(t, HOLDING[1]), -7), side * lerp(run, track(t, HOLDING[2]), 15)),
                new Arm(track(t, TORSO[0]), side * track(t, TORSO[1]), side * track(t, TORSO[2])));
    }

    /** Cubic Hermite with monotone tangents: continuous speed through poses, no key overshoot. */
    private static float track(float t, float[] values) {
        if (t <= 0) return values[0];
        if (t >= 1) return values[values.length - 1];
        int i = 0;
        while (t > TIMES[i + 1]) i++;
        float duration = TIMES[i + 1] - TIMES[i], u = (t - TIMES[i]) / duration;
        float u2 = u * u, u3 = u2 * u;
        return (2 * u3 - 3 * u2 + 1) * values[i] + (u3 - 2 * u2 + u) * duration * tangent(i, values)
                + (-2 * u3 + 3 * u2) * values[i + 1] + (u3 - u2) * duration * tangent(i + 1, values);
    }

    private static float tangent(int i, float[] values) {
        if (i == 0 || i == values.length - 1) return 0;
        float a = (values[i] - values[i - 1]) / (TIMES[i] - TIMES[i - 1]);
        float b = (values[i + 1] - values[i]) / (TIMES[i + 1] - TIMES[i]);
        return a * b <= 0 ? 0 : 2 * a * b / (a + b);
    }

    private static float envelope(float t) { return smooth(t / .22F) * smooth((1 - t) / .28F); }
    private static float smooth(float t) { t = clamp(t); return t * t * t * (t * (6 * t - 15) + 10); }
    private static float clamp(float t) { return Math.max(0, Math.min(1, t)); }
    private static float lerp(float t, float a, float b) { return a + (b - a) * t; }
}
