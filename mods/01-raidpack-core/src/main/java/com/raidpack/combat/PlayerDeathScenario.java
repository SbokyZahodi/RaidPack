package com.raidpack.combat;

/**
 * Pure-Java choreography, curves, and timing markers for the three first-person
 * player death animations: universal contamination, lethal headshot, and torso/mutant wound.
 *
 * <p>All tracks use Fritsch-Carlson monotone cubic Hermite interpolation so
 * camera motion and arm trajectories stay C1-continuous without per-key pauses
 * or overshoot jitter.</p>
 */
public final class PlayerDeathScenario {
    public static final float BASE_CAM_SCALE = 1.15F;
    public static final float BASE_FX_SCALE = 1.40F;
    public static final float STANDING_EYE_Y = 1.62F;

    public enum Kind {
        CONTAMINATION(2.58F, 0.62F, 0.62F),
        HEADSHOT(0.32F, 0.72F, 0.58F),
        TORSO(2.48F, 0.62F, 0.62F);

        private final float deathDuration;
        private final float blackHold;
        private final float respawnFade;

        Kind(float deathDuration, float blackHold, float respawnFade) {
            this.deathDuration = deathDuration;
            this.blackHold = blackHold;
            this.respawnFade = respawnFade;
        }

        public float deathDuration() {
            return deathDuration;
        }

        public float blackHold() {
            return blackHold;
        }

        public float respawnFade() {
            return respawnFade;
        }

        /** Seconds after death start when the client requests respawn while fully black. */
        public float respawnRequestTime() {
            return deathDuration + blackHold;
        }

        public static Kind fromOrdinal(int ordinal) {
            Kind[] values = values();
            return ordinal >= 0 && ordinal < values.length ? values[ordinal] : TORSO;
        }
    }

    public enum ImpactStyle {
        NONE,
        BULLET,
        MUTANT;

        public static ImpactStyle fromOrdinal(int ordinal) {
            ImpactStyle[] values = values();
            return ordinal >= 0 && ordinal < values.length ? values[ordinal] : NONE;
        }
    }

    public enum CueKind {
        HEARTBEAT_1,
        HEARTBEAT_2,
        HEARTBEAT_FADE,
        CONTAM_COUGH,
        BODY_FALL_SIDE,
        HEADSHOT_SNAP,
        SILENCE_CUT,
        TORSO_HIT,
        KNEES_HIT,
        BODY_FALL_BACK
    }

    public record Cue(float timeSeconds, CueKind kind) { }

    public record ArmPose(float x, float y, float z, float rx, float ry, float rz) { }

    /**
     * Sampled camera, first-person arm, and screen-veil state at a given elapsed time.
     * Pitch delta follows Minecraft sign conventions (+pitch looks DOWN, -pitch looks UP).
     */
    public record Frame(
            float eyeHeight,
            float slumpRight,
            float slumpBack,
            float pitchDelta,
            float yawDelta,
            float roll,
            float fovDelta,
            ArmPose leftArm,
            ArmPose rightArm,
            float blackout,
            float eyelid,
            float bloodEdge,
            float toxinHaze,
            float flash,
            float modelBlood) { }

    private static final Cue[] CONTAMINATION_CUES = {
            new Cue(0.16F, CueKind.HEARTBEAT_1),
            new Cue(0.44F, CueKind.CONTAM_COUGH),
            new Cue(0.98F, CueKind.HEARTBEAT_2),
            new Cue(1.80F, CueKind.HEARTBEAT_FADE),
            new Cue(1.98F, CueKind.BODY_FALL_SIDE),
    };

    private static final Cue[] HEADSHOT_CUES = {
            new Cue(0.005F, CueKind.HEADSHOT_SNAP),
            new Cue(0.105F, CueKind.SILENCE_CUT),
    };

    private static final Cue[] TORSO_CUES = {
            new Cue(0.008F, CueKind.TORSO_HIT),
            new Cue(0.38F, CueKind.HEARTBEAT_1),
            new Cue(0.71F, CueKind.KNEES_HIT),
            new Cue(1.18F, CueKind.HEARTBEAT_2),
            new Cue(1.62F, CueKind.BODY_FALL_BACK),
            new Cue(1.90F, CueKind.HEARTBEAT_FADE),
    };

    // --- Contamination tracks ---
    private static final float[][] C_EYE_Y = {
            {0.00F, 1.62F}, {0.40F, 1.50F}, {0.84F, 1.18F}, {1.24F, 0.96F},
            {1.64F, 0.90F}, {2.00F, 0.25F}, {2.12F, 0.28F}, {2.32F, 0.22F}, {2.58F, 0.22F}
    };
    private static final float[][] C_SLUMP_R = {
            {0.00F, 0.00F}, {0.52F, -0.05F}, {1.10F, -0.10F}, {1.66F, -0.18F}, {2.04F, -0.52F}, {2.58F, -0.58F}
    };
    private static final float[][] C_SLUMP_B = {
            {0.00F, 0.00F}, {0.48F, 0.08F}, {1.18F, 0.14F}, {2.04F, 0.24F}, {2.58F, 0.26F}
    };
    private static final float[][] C_PITCH = {
            {0.00F, 0.0F}, {0.42F, 7.0F}, {0.90F, 13.0F}, {1.30F, 8.5F},
            {1.70F, 11.0F}, {2.04F, 4.0F}, {2.58F, 2.0F}
    };
    private static final float[][] C_YAW = {
            {0.00F, 0.0F}, {0.56F, -4.5F}, {1.14F, -7.5F}, {1.66F, -11.0F}, {2.08F, -24.0F}, {2.58F, -26.0F}
    };
    private static final float[][] C_ROLL = {
            {0.00F, 0.0F}, {0.44F, 3.5F}, {1.02F, 8.5F}, {1.62F, 16.0F},
            {2.00F, 74.0F}, {2.14F, 69.0F}, {2.38F, 73.0F}, {2.58F, 73.0F}
    };
    // Camera-anchored wrist coordinates (same convention as WatchArmScene:
    // arm runs from wrist DOWN toward shoulder, so negative rz tilts forearm down-left off-screen).
    private static final float[][] C_LX = {
            {0.00F, -0.38F}, {0.34F, -0.22F}, {0.56F, -0.06F}, {0.94F, -0.055F},
            {1.24F, -0.105F}, {1.62F, -0.12F}, {1.98F, -0.34F}, {2.34F, -0.46F}
    };
    private static final float[][] C_LY = {
            {0.00F, -1.08F}, {0.34F, -0.42F}, {0.56F, -0.06F}, {0.94F, -0.05F},
            {1.24F, -0.18F}, {1.62F, -0.22F}, {1.98F, -0.68F}, {2.34F, -1.12F}
    };
    private static final float[][] C_LZ = {
            {0.00F, -0.84F}, {0.36F, -0.68F}, {0.56F, -0.56F}, {0.94F, -0.55F},
            {1.24F, -0.68F}, {1.62F, -0.71F}, {1.98F, -0.78F}, {2.34F, -0.86F}
    };
    private static final float[][] C_LRX = {
            {0.00F, -22.0F}, {0.48F, -8.0F}, {0.94F, -4.0F}, {1.24F, 2.0F}, {1.62F, 0.0F}, {2.04F, -20.0F}
    };
    private static final float[][] C_LRY = {
            {0.00F, 115.0F}, {0.48F, 162.0F}, {0.94F, 168.0F}, {1.24F, 178.0F}, {1.62F, 180.0F}, {2.04F, 125.0F}
    };
    private static final float[][] C_LRZ = {
            {0.00F, -32.0F}, {0.52F, -18.0F}, {0.94F, -16.0F}, {1.24F, -13.0F}, {1.62F, -15.0F}, {2.04F, -34.0F}
    };
    private static final float[][] C_RX = { {0.00F, 0.55F}, {2.58F, 0.55F} };
    private static final float[][] C_RY = { {0.00F, -1.35F}, {2.58F, -1.35F} };
    private static final float[][] C_RZ = { {0.00F, -0.85F}, {2.58F, -0.85F} };

    // --- Torso / mutant tracks ---
    private static final float[][] T_EYE_Y = {
            {0.00F, 1.62F}, {0.25F, 1.54F}, {0.54F, 1.24F}, {0.73F, 0.90F},
            {1.02F, 0.86F}, {1.33F, 0.62F}, {1.62F, 0.22F}, {1.73F, 0.26F}, {1.89F, 0.21F}, {2.48F, 0.21F}
    };
    private static final float[][] T_SLUMP_R = {
            {0.00F, 0.00F}, {0.25F, 0.08F}, {0.75F, 0.10F}, {1.26F, 0.15F}, {1.67F, 0.20F}, {2.48F, 0.22F}
    };
    private static final float[][] T_SLUMP_B = {
            {0.00F, 0.00F}, {0.25F, 0.22F}, {0.75F, 0.30F}, {1.26F, 0.48F}, {1.67F, 0.78F}, {2.48F, 0.84F}
    };
    // Minecraft pitch: + = looking down at chest, - = looking up at the sky when lying on back
    private static final float[][] T_PITCH = {
            {0.00F, 0.0F}, {0.12F, -9.0F}, {0.42F, 28.0F}, {0.79F, 36.0F},
            {1.09F, 16.0F}, {1.41F, -26.0F}, {1.64F, -65.0F}, {1.77F, -57.0F}, {2.05F, -61.0F}, {2.48F, -63.0F}
    };
    private static final float[][] T_YAW = {
            {0.00F, 0.0F}, {0.16F, -7.0F}, {0.61F, -4.0F}, {1.11F, 6.0F}, {1.64F, 16.0F}, {2.48F, 19.0F}
    };
    private static final float[][] T_ROLL = {
            {0.00F, 0.0F}, {0.13F, 9.5F}, {0.54F, 5.0F}, {0.99F, 11.0F},
            {1.38F, 22.0F}, {1.67F, 14.0F}, {2.05F, 17.0F}, {2.48F, 18.0F}
    };
    // Left arm reaches diagonally from bottom-left shoulder to clutch the chest,
    // then relaxes cleanly off-screen as the stalker falls onto their back.
    private static final float[][] T_LX = {
            {0.00F, -0.42F}, {0.22F, -0.24F}, {0.46F, -0.09F}, {1.00F, -0.07F},
            {1.42F, -0.16F}, {1.84F, -0.36F}, {2.24F, -0.48F}
    };
    private static final float[][] T_LY = {
            {0.00F, -1.08F}, {0.22F, -0.54F}, {0.46F, -0.32F}, {1.00F, -0.30F},
            {1.42F, -0.46F}, {1.84F, -0.84F}, {2.24F, -1.16F}
    };
    private static final float[][] T_LZ = {
            {0.00F, -0.84F}, {0.22F, -0.70F}, {0.46F, -0.62F}, {1.00F, -0.61F},
            {1.42F, -0.70F}, {1.84F, -0.78F}, {2.24F, -0.86F}
    };
    private static final float[][] T_LRX = {
            {0.00F, -24.0F}, {0.46F, -18.0F}, {1.00F, -16.0F}, {1.65F, -22.0F}, {2.20F, -26.0F}
    };
    private static final float[][] T_LRY = {
            {0.00F, 110.0F}, {0.46F, 138.0F}, {1.00F, 142.0F}, {1.65F, 124.0F}, {2.20F, 110.0F}
    };
    private static final float[][] T_LRZ = {
            {0.00F, -36.0F}, {0.46F, -44.0F}, {1.00F, -46.0F}, {1.65F, -38.0F}, {2.20F, -32.0F}
    };
    private static final float[][] T_RX = { {0.00F, 0.55F}, {2.48F, 0.55F} };
    private static final float[][] T_RY = { {0.00F, -1.35F}, {2.48F, -1.35F} };
    private static final float[][] T_RZ = { {0.00F, -0.85F}, {2.48F, -0.85F} };

    private PlayerDeathScenario() {
    }

    public static Cue[] cues(Kind kind) {
        return switch (kind) {
            case CONTAMINATION -> CONTAMINATION_CUES;
            case HEADSHOT -> HEADSHOT_CUES;
            case TORSO -> TORSO_CUES;
        };
    }

    public static Frame sample(Kind kind, float t) {
        float clampedT = Math.max(0.0F, t);
        return switch (kind) {
            case CONTAMINATION -> sampleContamination(clampedT);
            case HEADSHOT -> sampleHeadshot(clampedT);
            case TORSO -> sampleTorso(clampedT);
        };
    }

    private static Frame sampleContamination(float t) {
        float dEnd = Kind.CONTAMINATION.deathDuration();
        float coughSpasm = gaussian(t, 0.54F, 0.095F) * 7.8F;
        float impactBounce = gaussian(t, 2.04F, 0.065F) * 6.5F - gaussian(t, 2.16F, 0.070F) * 2.5F;

        float eyeY = evalTrack(C_EYE_Y, t);
        float slumpR = evalTrack(C_SLUMP_R, t);
        float slumpB = evalTrack(C_SLUMP_B, t);
        float pitch = (evalTrack(C_PITCH, t) + coughSpasm * 0.85F) * BASE_CAM_SCALE;
        float yaw = evalTrack(C_YAW, t) * BASE_CAM_SCALE;
        float roll = (evalTrack(C_ROLL, t) - impactBounce * 0.45F) * BASE_CAM_SCALE;
        float fovDelta = -smoothstep(0.18F, 2.10F, t) * 5.5F * BASE_CAM_SCALE;

        float tremor = (t > 0.88F && t < 2.04F)
                ? (float) (Math.sin(t * 44.0D) * 0.006D + Math.cos(t * 62.0D) * 0.004D)
                * smoothstep(0.88F, 1.12F, t) * (1.0F - smoothstep(1.76F, 2.04F, t))
                : 0.0F;

        ArmPose left = new ArmPose(
                evalTrack(C_LX, t) + tremor,
                evalTrack(C_LY, t) - coughSpasm * 0.004F + tremor * 0.8F,
                evalTrack(C_LZ, t),
                evalTrack(C_LRX, t),
                evalTrack(C_LRY, t),
                evalTrack(C_LRZ, t));
        ArmPose right = new ArmPose(
                evalTrack(C_RX, t),
                evalTrack(C_RY, t),
                evalTrack(C_RZ, t),
                -16.0F, -10.0F, 14.0F);

        float modelBlood = smoothstep(0.0F, 0.14F, t);
        float toxinHaze = clamp01(smoothstep(0.0F, 1.18F, t) * 0.60F * BASE_FX_SCALE);
        float bloodEdge = clamp01((smoothstep(0.42F, 1.14F, t) * 0.48F + smoothstep(1.66F, 2.24F, t) * 0.30F) * BASE_FX_SCALE);
        float eyelid = smoothstep(1.80F, dEnd, t);
        float blackout = smoothstep(1.92F, dEnd, t);

        return new Frame(eyeY, slumpR, slumpB, pitch, yaw, roll, fovDelta,
                left, right, blackout, eyelid, bloodEdge, toxinHaze, 0.0F, modelBlood);
    }

    private static Frame sampleHeadshot(float t) {
        float kick = smoothstep(0.0F, 0.07F, t);
        float fall = smoothstep(0.06F, 0.32F, t);
        float blackout = smoothstep(0.06F, 0.115F, t);
        float modelBlood = smoothstep(0.0F, 0.04F, t);

        float eyeY = lerp(STANDING_EYE_Y, 1.44F, fall);
        float slumpR = lerp(0.0F, 0.15F, fall);
        float slumpB = lerp(0.0F, 0.20F, fall);
        // Pitch kicks upward (- in MC)
        float pitch = -(kick * 14.0F + fall * 16.0F) * BASE_CAM_SCALE;
        float yaw = (kick * 11.0F + fall * 10.0F) * BASE_CAM_SCALE;
        float roll = (kick * 18.0F + fall * 36.0F) * BASE_CAM_SCALE;
        float fovDelta = kick * 4.0F * BASE_CAM_SCALE;

        ArmPose left = new ArmPose(-0.46F, -1.35F, -0.85F, -20.0F, 120.0F, -30.0F);
        ArmPose right = new ArmPose(0.55F, -1.35F, -0.85F, -20.0F, -120.0F, 30.0F);

        float bloodEdge = clamp01(smoothstep(0.0F, 0.045F, t) * (1.0F - blackout) * 0.55F * BASE_FX_SCALE);
        float flash = clamp01(gaussian(t, 0.02F, 0.02F) * 0.22F * BASE_FX_SCALE);

        return new Frame(eyeY, slumpR, slumpB, pitch, yaw, roll, fovDelta,
                left, right, blackout, 0.0F, bloodEdge, 0.0F, flash, modelBlood);
    }

    private static Frame sampleTorso(float t) {
        float dEnd = Kind.TORSO.deathDuration();
        float hitPunch = gaussian(t, 0.06F, 0.05F);
        float kneeThud = gaussian(t, 0.73F, 0.055F) * 4.5F;
        float backBounce = gaussian(t, 1.66F, 0.06F) * 7.5F - gaussian(t, 1.78F, 0.065F) * 2.8F;

        float eyeY = evalTrack(T_EYE_Y, t);
        float slumpR = evalTrack(T_SLUMP_R, t);
        float slumpB = evalTrack(T_SLUMP_B, t);
        float pitch = (evalTrack(T_PITCH, t) + kneeThud - backBounce) * BASE_CAM_SCALE;
        float yaw = evalTrack(T_YAW, t) * BASE_CAM_SCALE;
        float roll = evalTrack(T_ROLL, t) * BASE_CAM_SCALE;
        float fovDelta = (hitPunch * 4.5F - smoothstep(0.85F, 2.38F, t) * 5.0F) * BASE_CAM_SCALE;

        float chestPulse = (float) Math.sin(t * 10.5D) * 0.006F * (1.0F - smoothstep(1.72F, 2.30F, t));
        ArmPose left = new ArmPose(
                evalTrack(T_LX, t),
                evalTrack(T_LY, t) + chestPulse,
                evalTrack(T_LZ, t),
                evalTrack(T_LRX, t),
                evalTrack(T_LRY, t),
                evalTrack(T_LRZ, t));
        ArmPose right = new ArmPose(
                evalTrack(T_RX, t),
                evalTrack(T_RY, t),
                evalTrack(T_RZ, t),
                -20.0F, -12.0F, 16.0F);

        float modelBlood = smoothstep(0.0F, 0.10F, t);
        float bloodEdge = clamp01((hitPunch * 0.45F + smoothstep(0.10F, 1.60F, t) * 0.68F) * BASE_FX_SCALE);
        float flash = clamp01(hitPunch * 0.10F * BASE_FX_SCALE);
        float eyelid = smoothstep(1.68F, dEnd, t);
        float blackout = smoothstep(1.85F, dEnd, t);

        return new Frame(eyeY, slumpR, slumpB, pitch, yaw, roll, fovDelta,
                left, right, blackout, eyelid, bloodEdge, 0.0F, flash, modelBlood);
    }

    /** Fritsch-Carlson monotone cubic Hermite interpolation. */
    public static float evalTrack(float[][] keys, float t) {
        int n = keys.length;
        if (n == 0) return 0.0F;
        if (t <= keys[0][0]) return keys[0][1];
        if (t >= keys[n - 1][0]) return keys[n - 1][1];

        int i = 0;
        while (i < n - 2 && t > keys[i + 1][0]) {
            i++;
        }
        float x0 = keys[i][0];
        float y0 = keys[i][1];
        float x1 = keys[i + 1][0];
        float y1 = keys[i + 1][1];
        float h = x1 - x0;
        if (h <= 1.0E-6F) {
            return y1;
        }
        float m0 = slope(keys, i);
        float m1 = slope(keys, i + 1);
        float u = (t - x0) / h;
        float u2 = u * u;
        float u3 = u2 * u;
        return (2.0F * u3 - 3.0F * u2 + 1.0F) * y0
                + (u3 - 2.0F * u2 + u) * h * m0
                + (-2.0F * u3 + 3.0F * u2) * y1
                + (u3 - u2) * h * m1;
    }

    private static float slope(float[][] keys, int idx) {
        int n = keys.length;
        if (idx <= 0) {
            return (keys[1][1] - keys[0][1]) / Math.max(1.0E-6F, keys[1][0] - keys[0][0]);
        }
        if (idx >= n - 1) {
            return (keys[n - 1][1] - keys[n - 2][1]) / Math.max(1.0E-6F, keys[n - 1][0] - keys[n - 2][0]);
        }
        float dPrev = (keys[idx][1] - keys[idx - 1][1]) / Math.max(1.0E-6F, keys[idx][0] - keys[idx - 1][0]);
        float dNext = (keys[idx + 1][1] - keys[idx][1]) / Math.max(1.0E-6F, keys[idx + 1][0] - keys[idx][0]);
        if (dPrev * dNext <= 0.0F) {
            return 0.0F;
        }
        return 0.5F * (dPrev + dNext);
    }

    public static float smoothstep(float e0, float e1, float x) {
        float t = clamp01((x - e0) / Math.max(1.0E-6F, e1 - e0));
        return t * t * (3.0F - 2.0F * t);
    }

    private static float gaussian(float t, float center, float width) {
        float d = (t - center) / width;
        return (float) Math.exp(-(d * d));
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float clamp01(float v) {
        return Math.max(0.0F, Math.min(1.0F, v));
    }
}
