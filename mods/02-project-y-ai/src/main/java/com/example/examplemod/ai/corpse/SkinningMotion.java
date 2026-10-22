package com.example.examplemod.ai.corpse;

/** One economical cut: draw, anticipate, slice, follow through, lower. Times are ticks. */
public final class SkinningMotion {
    public static final int CONTACT_TICK = 9;
    public static final int DURATION = 22;
    public static final int RETURN_TICKS = 4;
    public record Pose(float x, float y, float z, float pitch, float yaw, float roll) { }
    private static final float[] TIMES = {0, 4, 6, 9, 11, 15, 18, DURATION};
    // Wrist coordinates in the first-person camera. Knife geometry is attached to this wrist.
    private static final float[][] TRACKS = {
            {.43F, .40F, .49F, -.08F, -.30F, -.32F, -.16F, .12F},
            {-1.12F, -.43F, -.39F, -.47F, -.51F, -.54F, -.71F, -1.12F},
            {-.52F, -.66F, -.61F, -.83F, -.78F, -.70F, -.61F, -.52F},
            {-22, -6, 6, -25, -32, -24, -22, -22},
            {-12, -18, -30, 18, 36, 38, 21, 10},
            {-20, -18, -27, 42, 58, 52, 26, 12}
    };
    private SkinningMotion() { }

    public static Pose sample(float tick, boolean right) {
        float side = right ? 1 : -1;
        return new Pose(side * track(tick, TRACKS[0]), track(tick, TRACKS[1]), track(tick, TRACKS[2]),
                track(tick, TRACKS[3]), side * track(tick, TRACKS[4]), side * track(tick, TRACKS[5]));
    }

    public static float visibility(float tick) {
        return smooth(tick / 4) * smooth((DURATION - tick) / 5);
    }

    public static float smooth(float t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * t * (t * (6 * t - 15) + 10);
    }

    /** Monotone Hermite tangents carry speed through the contact, without position overshoot. */
    private static float track(float tick, float[] values) {
        if (tick <= 0) return values[0];
        if (tick >= DURATION) return values[values.length - 1];
        int i = 0;
        while (tick > TIMES[i + 1]) i++;
        float dt = TIMES[i + 1] - TIMES[i], u = (tick - TIMES[i]) / dt;
        float u2 = u * u, u3 = u2 * u;
        return (2*u3-3*u2+1)*values[i] + (u3-2*u2+u)*dt*tangent(i, values)
                + (-2*u3+3*u2)*values[i+1] + (u3-u2)*dt*tangent(i+1, values);
    }

    private static float tangent(int i, float[] v) {
        if (i == 0 || i == v.length - 1) return 0;
        float a = (v[i]-v[i-1])/(TIMES[i]-TIMES[i-1]);
        float b = (v[i+1]-v[i])/(TIMES[i+1]-TIMES[i]);
        return a*b <= 0 ? 0 : 2*a*b/(a+b);
    }
}
