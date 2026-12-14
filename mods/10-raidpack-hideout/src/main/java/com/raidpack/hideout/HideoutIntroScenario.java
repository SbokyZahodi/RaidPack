package com.raidpack.hideout;

import java.util.List;

/**
 * Pure-Java choreography, monotone cubic camera curves, and foley markers for
 * the hideout login intro: sitting relaxed on the sofa looking slightly upward,
 * lowering the gaze forward, standing up reluctantly with body weight, then
 * drawing the weapon and entering TaCZ inspect with full player control.
 *
 * <p>Uses Fritsch-Carlson monotone cubic Hermite interpolation (matching
 * {@code PlayerDeathScenario}) so every camera channel stays C1-continuous
 * with zero per-key pauses or mechanical overshoot.</p>
 */
public final class HideoutIntroScenario {
    public static final float STANDING_EYE_Y = 1.62F;
    /** Horizontal distance from sofa block center to the standing block center directly in front. */
    public static final float STAND_FORWARD_DISTANCE = 1.00F;

    /** Phase milestones in seconds (default "weary / relaxed" tempo). */
    public static final float T_LOUNGE_END = 1.75F;
    public static final float T_LOOK_END = 2.90F;
    public static final float T_STAND_END = 5.25F;
    public static final float T_DRAW_START = 5.45F;
    public static final float T_CONTROL_UNLOCK_WITH_GUN = 5.85F;
    public static final float T_INSPECT_EARLIEST = 5.85F;
    public static final float T_INSPECT_DEADLINE = 8.25F;
    public static final float T_TOTAL_NO_GUN = 5.30F;

    public enum CueKind {
        CLOTH_HEAD,
        SOFA_LEAN,
        SOFA_RISE,
        GEAR_STAND,
        BOOT_STEP_1,
        BOOT_STEP_2,
        DRAW_WEAPON,
        INSPECT_WEAPON
    }

    public record Cue(float timeSeconds, CueKind kind) { }

    public record Frame(
            float eyeY,
            float forwardOffset,
            float rightOffset,
            float yawDelta,
            float pitchDeg,
            float rollDeg,
            float fadeBlack,
            float eyelidClosed,
            boolean hidingHands,
            boolean movementLocked,
            boolean cameraControlled) {
    }

    private static final float S_DUR = T_STAND_END - T_LOOK_END;
    private static final float S_LEAN = T_LOOK_END + S_DUR * 0.28F;
    private static final float S_LIFT = T_LOOK_END + S_DUR * 0.44F;
    private static final float S_MID = T_LOOK_END + S_DUR * 0.68F;
    private static final float S_PLANT = T_LOOK_END + S_DUR * 0.87F;

    private static final float[][] EYE_Y_KEYS = {
            {0.00F, 1.220F},
            {T_LOUNGE_END, 1.226F},
            {T_LOOK_END, 1.248F},
            {S_LEAN, 1.196F},
            {S_LIFT, 1.255F},
            {S_MID, 1.455F},
            {S_PLANT, 1.608F},
            {T_STAND_END, STANDING_EYE_Y}
    };

    /** Forward offset measured from the sofa block center toward the room (ends at +1.00 = standPos). */
    private static final float[][] FORWARD_KEYS = {
            {0.00F, -0.08F},
            {T_LOUNGE_END, -0.07F},
            {T_LOOK_END, 0.04F},
            {S_LEAN, 0.28F},
            {S_LIFT, 0.48F},
            {S_MID, 0.73F},
            {S_PLANT, 0.94F},
            {T_STAND_END, STAND_FORWARD_DISTANCE}
    };

    /** Subtle asymmetric lateral weight shift while pushing up off the sofa. */
    private static final float[][] RIGHT_KEYS = {
            {0.00F, -0.015F},
            {T_LOUNGE_END, -0.015F},
            {T_LOOK_END, 0.000F},
            {S_LEAN, -0.042F},
            {S_LIFT, -0.030F},
            {S_MID, 0.028F},
            {S_PLANT, 0.022F},
            {T_STAND_END, 0.000F}
    };

    /** Pitch in Minecraft degrees (negative = looking UP toward ceiling, positive = looking DOWN). */
    private static final float[][] PITCH_KEYS = {
            {0.00F, -17.8F},
            {T_LOUNGE_END * 0.55F, -16.8F},
            {T_LOUNGE_END, -14.8F},
            {lerp(T_LOUNGE_END, T_LOOK_END, 0.55F), -5.0F},
            {T_LOOK_END, 2.4F},
            {S_LEAN, 9.2F},
            {S_LIFT, 8.4F},
            {S_MID, 3.8F},
            {S_PLANT, 0.9F},
            {T_STAND_END, 0.0F}
    };

    private static final float[][] YAW_KEYS = {
            {0.00F, -5.5F},
            {T_LOUNGE_END, -2.2F},
            {T_LOOK_END, 2.8F},
            {S_LEAN, 1.2F},
            {S_MID, -0.8F},
            {T_STAND_END, 0.0F}
    };

    private static final float[][] ROLL_KEYS = {
            {0.00F, -2.7F},
            {T_LOUNGE_END, -2.3F},
            {T_LOOK_END, -0.8F},
            {S_LEAN, 2.3F},
            {S_LIFT, 2.5F},
            {S_MID, -1.1F},
            {S_PLANT, -0.6F},
            {T_STAND_END, 0.0F}
    };

    private static final List<Cue> CUES_WITH_GUN = List.of(
            new Cue(T_LOUNGE_END + (T_LOOK_END - T_LOUNGE_END) * 0.22F, CueKind.CLOTH_HEAD),
            new Cue(T_LOOK_END + 0.02F, CueKind.SOFA_LEAN),
            new Cue(T_LOOK_END + S_DUR * 0.34F, CueKind.SOFA_RISE),
            new Cue(T_LOOK_END + S_DUR * 0.58F, CueKind.GEAR_STAND),
            new Cue(T_LOOK_END + S_DUR * 0.78F, CueKind.BOOT_STEP_1),
            new Cue(T_STAND_END - 0.14F, CueKind.BOOT_STEP_2),
            new Cue(T_DRAW_START, CueKind.DRAW_WEAPON)
    );

    private static final List<Cue> CUES_NO_GUN = List.of(
            new Cue(T_LOUNGE_END + (T_LOOK_END - T_LOUNGE_END) * 0.22F, CueKind.CLOTH_HEAD),
            new Cue(T_LOOK_END + 0.02F, CueKind.SOFA_LEAN),
            new Cue(T_LOOK_END + S_DUR * 0.34F, CueKind.SOFA_RISE),
            new Cue(T_LOOK_END + S_DUR * 0.58F, CueKind.GEAR_STAND),
            new Cue(T_LOOK_END + S_DUR * 0.78F, CueKind.BOOT_STEP_1),
            new Cue(T_STAND_END - 0.14F, CueKind.BOOT_STEP_2)
    );

    private HideoutIntroScenario() {
    }

    public static float duration(boolean hasWeapon) {
        return hasWeapon ? T_INSPECT_DEADLINE : T_TOTAL_NO_GUN;
    }

    public static float controlUnlockTime(boolean hasWeapon) {
        return hasWeapon ? T_CONTROL_UNLOCK_WITH_GUN : T_STAND_END;
    }

    public static List<Cue> cues(boolean hasWeapon) {
        return hasWeapon ? CUES_WITH_GUN : CUES_NO_GUN;
    }

    public static Frame sample(float elapsedSeconds, boolean hasWeapon) {
        float t = Math.max(0.0F, elapsedSeconds);
        float fadeBlack = 1.0F - smootherstep(t / 1.05F);
        float eyelidClosed = 1.0F - smootherstep((t - 0.08F) / 1.15F);

        // Slow tired breathing that gently tapers as the player stands up.
        float standFade = 1.0F - smootherstep((t - T_LOOK_END) / Math.max(0.1F, S_DUR));
        float breathAmp = 0.0080F * standFade;
        float breathY = (float) Math.sin(t * 1.32F - 0.6F) * breathAmp;
        float breathPitch = (float) Math.cos(t * 1.32F - 0.6F) * (0.40F * standFade);

        float eyeY = evalMonotoneSpline(EYE_Y_KEYS, t) + breathY;
        float forward = evalMonotoneSpline(FORWARD_KEYS, t);
        float right = evalMonotoneSpline(RIGHT_KEYS, t);
        float yaw = evalMonotoneSpline(YAW_KEYS, t);
        float pitch = evalMonotoneSpline(PITCH_KEYS, t) + breathPitch;
        float roll = evalMonotoneSpline(ROLL_KEYS, t);

        // Subtle sympathetic shoulder weight settle while raising the rifle.
        if (hasWeapon && t >= T_DRAW_START && t < T_DRAW_START + 0.90F) {
            float u = clamp((t - T_DRAW_START) / 0.90F, 0.0F, 1.0F);
            pitch += (float) Math.sin(u * Math.PI) * 0.45F
                    - (float) Math.sin(clamp((u - 0.55F) / 0.45F, 0.0F, 1.0F) * Math.PI) * 0.30F;
            roll += (float) Math.sin(u * Math.PI) * -0.40F;
        }

        boolean hidingHands = hasWeapon ? t < T_DRAW_START : t < T_STAND_END;
        boolean movementLocked = t < controlUnlockTime(hasWeapon);
        boolean cameraControlled = t < T_STAND_END;

        return new Frame(eyeY, forward, right, yaw, pitch, roll,
                fadeBlack, eyelidClosed, hidingHands, movementLocked, cameraControlled);
    }

    /** Fritsch-Carlson monotone cubic Hermite interpolation through sorted [time, value] keys. */
    static float evalMonotoneSpline(float[][] keys, float t) {
        int n = keys.length;
        if (t <= keys[0][0]) {
            return keys[0][1];
        }
        if (t >= keys[n - 1][0]) {
            return keys[n - 1][1];
        }
        int seg = 0;
        while (seg < n - 2 && t > keys[seg + 1][0]) {
            seg++;
        }
        float[] h = new float[n - 1];
        float[] d = new float[n - 1];
        for (int k = 0; k < n - 1; k++) {
            h[k] = Math.max(1.0E-5F, keys[k + 1][0] - keys[k][0]);
            d[k] = (keys[k + 1][1] - keys[k][1]) / h[k];
        }
        float[] m = new float[n];
        m[0] = 0.0F;
        m[n - 1] = 0.0F;
        for (int k = 1; k < n - 1; k++) {
            if (d[k - 1] * d[k] <= 0.0F) {
                m[k] = 0.0F;
            } else {
                float w1 = 2.0F * h[k] + h[k - 1];
                float w2 = h[k] + 2.0F * h[k - 1];
                m[k] = (w1 + w2) / (w1 / d[k - 1] + w2 / d[k]);
            }
        }
        float u = (t - keys[seg][0]) / h[seg];
        float u2 = u * u;
        float u3 = u2 * u;
        return (2.0F * u3 - 3.0F * u2 + 1.0F) * keys[seg][1]
                + (u3 - 2.0F * u2 + u) * h[seg] * m[seg]
                + (-2.0F * u3 + 3.0F * u2) * keys[seg + 1][1]
                + (u3 - u2) * h[seg] * m[seg + 1];
    }

    public static float smootherstep(float t) {
        float c = clamp(t, 0.0F, 1.0F);
        return c * c * c * (c * (c * 6.0F - 15.0F) + 10.0F);
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
