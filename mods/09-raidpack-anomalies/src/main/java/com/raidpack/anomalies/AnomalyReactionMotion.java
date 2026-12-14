package com.raidpack.anomalies;

/**
 * Pure kinematic model and second-order spring solver for player anomaly hit reactions:
 * Electra (taser convulsion + post-shock daze), Zharka (beating out flames),
 * Kissel (scraping & flicking acid off sleeves), Carousel (vortex spin + falling reach + landing),
 * and Trampoline (upward launch + falling reach + cushioned landing).
 *
 * <p>All state advances strictly on fixed 20 Hz ticks (using 4 internal 80 Hz spring substeps
 * for unconditional stability and velocity continuity) and is interpolated via {@code partialTick}
 * in render callbacks. Coordinates use Minecraft / PlayerAnimator conventions:
 * {@code pitch < 0} raises limbs forward; for the right arm {@code yaw < 0} crosses inward
 * across the chest and {@code roll > 0} abducts outward; elbow {@code bend < 0} flexes forward
 * and knee {@code bend > 0} flexes backward.</p>
 */
public final class AnomalyReactionMotion {
    public static final float SECONDS_PER_TICK = 0.05F;
    private static final int SPRING_SUBSTEPS = 4;
    private static final float SUBSTEP_DT = SECONDS_PER_TICK / SPRING_SUBSTEPS;
    private static final float PI = (float) Math.PI;
    private static final int MAX_AIRBORNE_HOLD_TICKS = 110;
    private static final int LANDING_TICKS = 14;

    public static final byte PHASE_HIT = 0;
    public static final byte PHASE_CAPTURE = 1;
    public static final byte PHASE_DISCHARGE = 2;

    private AnomalyReactionMotion() {
    }

    /** Supported anomaly hit reaction choreographies. */
    public enum Kind {
        ELECTRA(AnomalyType.ELECTRA, 47, false),
        ZHARKA(AnomalyType.LIGHTER, 55, false),
        KISSEL(AnomalyType.KISSEL, 57, false),
        CAROUSEL(AnomalyType.CAROUSEL, 64, true),
        TRAMPOLINE(AnomalyType.TRAMPOLINE, 52, true);

        private final AnomalyType anomalyType;
        private final int baseDurationTicks;
        private final boolean airborneLanding;

        Kind(AnomalyType anomalyType, int baseDurationTicks, boolean airborneLanding) {
            this.anomalyType = anomalyType;
            this.baseDurationTicks = baseDurationTicks;
            this.airborneLanding = airborneLanding;
        }

        public AnomalyType anomalyType() {
            return anomalyType;
        }

        public int baseDurationTicks() {
            return baseDurationTicks;
        }

        public boolean usesAirborneLanding() {
            return airborneLanding;
        }

        public static Kind fromAnomalyType(AnomalyType type) {
            if (type == null) {
                return null;
            }
            return switch (type) {
                case ELECTRA -> ELECTRA;
                case LIGHTER -> ZHARKA;
                case KISSEL -> KISSEL;
                case CAROUSEL -> CAROUSEL;
                case TRAMPOLINE -> TRAMPOLINE;
                default -> null;
            };
        }
    }

    /** Model-space Euler angles (radians) and anatomical bend (radians) for an arm. */
    public record ArmPose(float pitch, float yaw, float roll, float bend) {
        public static final ArmPose ZERO = new ArmPose(0.0F, 0.0F, 0.0F, 0.0F);
    }

    /** Model-space Euler angles (radians) and knee bend (radians) for a leg. */
    public record LegPose(float pitch, float roll, float bend) {
        public static final LegPose ZERO = new LegPose(0.0F, 0.0F, 0.0F);
    }

    /** Full third-person body pose in Minecraft / PlayerAnimator space. */
    public record BodyPose(
            float weight,
            float bodyPosY,
            float bodyPitch,
            float bodyYaw,
            float bodyRoll,
            float spinYawRad,
            float torsoBend,
            float headPitch,
            float headYaw,
            float headRoll,
            ArmPose rightArm,
            ArmPose leftArm,
            LegPose rightLeg,
            LegPose leftLeg
    ) {
        public static final BodyPose ZERO = new BodyPose(
                0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F,
                ArmPose.ZERO, ArmPose.ZERO, LegPose.ZERO, LegPose.ZERO);
    }

    /** Camera-anchored first-person arm placement (blocks + degrees). */
    public record FirstPersonArm(
            float x,
            float y,
            float z,
            float rxDeg,
            float ryDeg,
            float rzDeg
    ) {
        public static final FirstPersonArm HIDDEN = new FirstPersonArm(0.0F, -1.2F, 0.0F, 0.0F, 0.0F, 0.0F);
    }

    /** Bounded camera offsets (degrees) plus optional continuous vortex spin (degrees). */
    public record CameraPose(float pitchDeg, float yawDeg, float rollDeg, float spinYawDeg, float weight) {
        public static final CameraPose ZERO = new CameraPose(0.0F, 0.0F, 0.0F, 0.0F, 0.0F);
    }

    /** Body-attached VFX intensities for render layers and world pass. */
    public record VfxPose(
            float arcIntensity,
            float fireRightShoulder,
            float fireChest,
            float fireLeftArm,
            float fireLegs,
            float acidRightArm,
            float acidChest,
            float acidLeftArm,
            float vortexIntensity,
            float shockIntensity,
            float windIntensity
    ) {
        public static final VfxPose ZERO = new VfxPose(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    /** Single-fire event cues emitted during one fixed tick. */
    public enum Cue {
        NONE,
        ZHARKA_SLAP_RIGHT_CHEST,
        ZHARKA_SLAP_LEFT_ARM,
        ZHARKA_SLAP_THIGHS,
        KISSEL_FLING_LEFT,
        KISSEL_FLING_RIGHT,
        KISSEL_FLING_BOTH,
        LANDING_DUST
    }

    /** Complete interpolated snapshot for one render frame. */
    public record Frame(
            Kind kind,
            float elapsedSeconds,
            BodyPose body,
            FirstPersonArm rightHand,
            FirstPersonArm leftHand,
            CameraPose camera,
            VfxPose vfx
    ) {
    }

    // Channel indices for the spring bank
    private static final int CH_WEIGHT = 0;
    private static final int CH_BODY_Y = 1;
    private static final int CH_BODY_PITCH = 2;
    private static final int CH_BODY_YAW = 3;
    private static final int CH_BODY_ROLL = 4;
    private static final int CH_TORSO_BEND = 5;
    private static final int CH_HEAD_PITCH = 6;
    private static final int CH_HEAD_YAW = 7;
    private static final int CH_HEAD_ROLL = 8;
    private static final int CH_R_PITCH = 9;
    private static final int CH_R_YAW = 10;
    private static final int CH_R_ROLL = 11;
    private static final int CH_R_BEND = 12;
    private static final int CH_L_PITCH = 13;
    private static final int CH_L_YAW = 14;
    private static final int CH_L_ROLL = 15;
    private static final int CH_L_BEND = 16;
    private static final int CH_RL_PITCH = 17;
    private static final int CH_RL_ROLL = 18;
    private static final int CH_RL_BEND = 19;
    private static final int CH_LL_PITCH = 20;
    private static final int CH_LL_ROLL = 21;
    private static final int CH_LL_BEND = 22;
    private static final int CH_FP_RX = 23;
    private static final int CH_FP_RY = 24;
    private static final int CH_FP_RZ = 25;
    private static final int CH_FP_RRX = 26;
    private static final int CH_FP_RRY = 27;
    private static final int CH_FP_RRZ = 28;
    private static final int CH_FP_LX = 29;
    private static final int CH_FP_LY = 30;
    private static final int CH_FP_LZ = 31;
    private static final int CH_FP_LRX = 32;
    private static final int CH_FP_LRY = 33;
    private static final int CH_FP_LRZ = 34;
    private static final int CH_CAM_PITCH = 35;
    private static final int CH_CAM_YAW = 36;
    private static final int CH_CAM_ROLL = 37;
    private static final int CH_SPIN_DEG = 38;
    private static final int CHANNEL_COUNT = 39;

    private static final float[] OMEGA = new float[CHANNEL_COUNT];
    private static final float[] ZETA = new float[CHANNEL_COUNT];

    static {
        setSpring(CH_WEIGHT, 16.0F, 0.96F);
        setSpring(CH_BODY_Y, 15.0F, 0.94F);
        setSpring(CH_BODY_PITCH, 14.0F, 0.90F);
        setSpring(CH_BODY_YAW, 14.5F, 0.90F);
        setSpring(CH_BODY_ROLL, 14.0F, 0.90F);
        setSpring(CH_TORSO_BEND, 15.0F, 0.88F);
        setSpring(CH_HEAD_PITCH, 13.5F, 0.84F);
        setSpring(CH_HEAD_YAW, 13.5F, 0.85F);
        setSpring(CH_HEAD_ROLL, 13.5F, 0.84F);
        for (int i = CH_R_PITCH; i <= CH_L_BEND; i++) {
            setSpring(i, 18.0F, 0.86F);
        }
        for (int i = CH_RL_PITCH; i <= CH_LL_BEND; i++) {
            setSpring(i, 16.0F, 0.92F);
        }
        for (int i = CH_FP_RX; i <= CH_FP_LRZ; i++) {
            setSpring(i, 17.5F, 0.88F);
        }
        setSpring(CH_CAM_PITCH, 11.5F, 0.92F);
        setSpring(CH_CAM_YAW, 11.5F, 0.92F);
        setSpring(CH_CAM_ROLL, 12.0F, 0.90F);
        setSpring(CH_SPIN_DEG, 10.5F, 0.96F);
    }

    private static void setSpring(int ch, float omega, float zeta) {
        OMEGA[ch] = omega;
        ZETA[ch] = zeta;
    }

    /** Per-player fixed-tick spring state; survives first/third-person camera switches. */
    public static final class State {
        private Kind kind;
        private int ageTicks;
        private int prevAgeTicks;
        private boolean carouselDischarged;
        private boolean leftGround;
        private boolean landed;
        private int landTicks;
        private int airborneTicks;
        private float fallIntensity;
        private float prevFallIntensity;
        private float tremorEnv;
        private float prevTremorEnv;
        private final float[] prev = new float[CHANNEL_COUNT];
        private final float[] curr = new float[CHANNEL_COUNT];
        private final float[] vel = new float[CHANNEL_COUNT];
        private final float[] target = new float[CHANNEL_COUNT];
        private VfxPose prevVfx = VfxPose.ZERO;
        private VfxPose currVfx = VfxPose.ZERO;
        private int firedCueMask;

        public State() {
            reset();
        }

        public void reset() {
            kind = null;
            ageTicks = 0;
            prevAgeTicks = 0;
            carouselDischarged = false;
            leftGround = false;
            landed = false;
            landTicks = 0;
            airborneTicks = 0;
            fallIntensity = 0.0F;
            prevFallIntensity = 0.0F;
            tremorEnv = 0.0F;
            prevTremorEnv = 0.0F;
            firedCueMask = 0;
            prevVfx = VfxPose.ZERO;
            currVfx = VfxPose.ZERO;
            for (int i = 0; i < CHANNEL_COUNT; i++) {
                prev[i] = 0.0F;
                curr[i] = 0.0F;
                vel[i] = 0.0F;
                target[i] = 0.0F;
            }
            // Park first-person arms cleanly below corners with natural forward forearm orientation.
            prev[CH_FP_RX] = curr[CH_FP_RX] = 0.44F;
            prev[CH_FP_RY] = curr[CH_FP_RY] = -0.98F;
            prev[CH_FP_RZ] = curr[CH_FP_RZ] = -0.68F;
            prev[CH_FP_RRX] = curr[CH_FP_RRX] = -68.0F;
            prev[CH_FP_RRY] = curr[CH_FP_RRY] = 10.0F;
            prev[CH_FP_RRZ] = curr[CH_FP_RRZ] = 28.0F;
            prev[CH_FP_LX] = curr[CH_FP_LX] = -0.44F;
            prev[CH_FP_LY] = curr[CH_FP_LY] = -0.98F;
            prev[CH_FP_LZ] = curr[CH_FP_LZ] = -0.68F;
            prev[CH_FP_LRX] = curr[CH_FP_LRX] = -68.0F;
            prev[CH_FP_LRY] = curr[CH_FP_LRY] = -10.0F;
            prev[CH_FP_LRZ] = curr[CH_FP_LRZ] = -28.0F;
        }

        public boolean isActive() {
            return kind != null || curr[CH_WEIGHT] > 0.004F || prev[CH_WEIGHT] > 0.004F;
        }

        public Kind kind() {
            return kind;
        }

        public int ageTicks() {
            return ageTicks;
        }

        public boolean hasLanded() {
            return landed;
        }

        /**
         * Starts or transitions into an anomaly reaction, preserving current spring positions
         * and velocities so overlapping hits never snap or teleport joints.
         */
        public void trigger(Kind nextKind, byte phaseCode) {
            if (nextKind == null) {
                return;
            }
            if (nextKind == Kind.CAROUSEL && phaseCode == PHASE_DISCHARGE && kind == Kind.CAROUSEL) {
                carouselDischarged = true;
                if (ageTicks < 32) {
                    ageTicks = 32;
                }
                landed = false;
                landTicks = 0;
                return;
            }
            boolean fresh = (kind == null && curr[CH_WEIGHT] <= 0.005F);
            kind = nextKind;
            ageTicks = (nextKind == Kind.CAROUSEL && phaseCode == PHASE_DISCHARGE) ? 32 : 0;
            prevAgeTicks = ageTicks;
            carouselDischarged = (nextKind == Kind.CAROUSEL && phaseCode == PHASE_DISCHARGE);
            leftGround = false;
            landed = false;
            landTicks = 0;
            airborneTicks = 0;
            fallIntensity = 0.0F;
            prevFallIntensity = 0.0F;
            firedCueMask = 0;
            if (fresh) {
                prev[CH_SPIN_DEG] = curr[CH_SPIN_DEG] = 0.0F;
                vel[CH_SPIN_DEG] = 0.0F;
                prev[CH_FP_RX] = curr[CH_FP_RX] = 0.44F;
                prev[CH_FP_RY] = curr[CH_FP_RY] = -0.98F;
                prev[CH_FP_RZ] = curr[CH_FP_RZ] = -0.68F;
                prev[CH_FP_RRX] = curr[CH_FP_RRX] = -68.0F;
                prev[CH_FP_RRY] = curr[CH_FP_RRY] = 10.0F;
                prev[CH_FP_RRZ] = curr[CH_FP_RRZ] = 28.0F;
                prev[CH_FP_LX] = curr[CH_FP_LX] = -0.44F;
                prev[CH_FP_LY] = curr[CH_FP_LY] = -0.98F;
                prev[CH_FP_LZ] = curr[CH_FP_LZ] = -0.68F;
                prev[CH_FP_LRX] = curr[CH_FP_LRX] = -68.0F;
                prev[CH_FP_LRY] = curr[CH_FP_LRY] = -10.0F;
                prev[CH_FP_LRZ] = curr[CH_FP_LRZ] = -28.0F;
            } else if (nextKind != Kind.CAROUSEL) {
                float wrapped = wrapDegrees(curr[CH_SPIN_DEG]);
                prev[CH_SPIN_DEG] = curr[CH_SPIN_DEG] = wrapped;
                vel[CH_SPIN_DEG] *= 0.25F;
            }
        }

        /** Advances simulation by one 20 Hz tick and returns any single-fire particle cue. */
        public Cue tick(boolean grounded, double verticalVelocity, boolean alive) {
            if (!alive) {
                reset();
                return Cue.NONE;
            }
            System.arraycopy(curr, 0, prev, 0, CHANNEL_COUNT);
            prevAgeTicks = ageTicks;
            prevFallIntensity = fallIntensity;
            prevTremorEnv = tremorEnv;
            prevVfx = currVfx;

            Cue cue = Cue.NONE;
            if (kind == null) {
                fillNeutralTarget(target);
                // Keep completed full turns (e.g. 720 deg) modulo 360 during the entire fade-out tail.
                target[CH_SPIN_DEG] = Math.round(curr[CH_SPIN_DEG] / 360.0F) * 360.0F;
                currVfx = VfxPose.ZERO;
                tremorEnv = 0.0F;
                stepSprings();
                return Cue.NONE;
            }

            ageTicks++;
            float t = ageTicks * SECONDS_PER_TICK;

            if (kind.usesAirborneLanding()) {
                cue = advanceAirborneState(grounded, verticalVelocity, t);
            } else {
                cue = checkTimedCue(kind, t);
                if (ageTicks >= kind.baseDurationTicks()) {
                    kind = null;
                }
            }

            if (kind == null) {
                fillNeutralTarget(target);
                // Keep completed full turns (e.g. 720 deg) modulo 360 so the spring never unwinds backward!
                target[CH_SPIN_DEG] = Math.round(curr[CH_SPIN_DEG] / 360.0F) * 360.0F;
                currVfx = VfxPose.ZERO;
                tremorEnv = 0.0F;
            } else {
                currVfx = evaluateTarget(kind, t, carouselDischarged, landed, landTicks, fallIntensity, target);
                tremorEnv = (kind == Kind.ELECTRA) ? electraTremorEnv(t) : 0.0F;
            }
            stepSprings();
            return cue;
        }

        private Cue advanceAirborneState(boolean grounded, double vy, float t) {
            boolean inFlightStage = (kind == Kind.TRAMPOLINE && ageTicks >= 2)
                    || (kind == Kind.CAROUSEL && (carouselDischarged || ageTicks >= 32));

            if (!grounded) {
                leftGround = true;
                airborneTicks++;
            }

            if (inFlightStage && !landed) {
                if (leftGround && grounded) {
                    landed = true;
                    landTicks = 0;
                    fallIntensity = 0.0F;
                    return fireOnce(6, Cue.LANDING_DUST);
                }
                // Detect falling downward (or synthetic fallback if player never moved vertically, e.g. creative/debug command)
                boolean realFall = !grounded && vy < -0.06D;
                float syntheticFall = !leftGround
                        ? (kind == Kind.TRAMPOLINE ? smoothstep(0.95F, 1.45F, t) : smoothstep(1.75F, 2.20F, t))
                        : 0.0F;
                float wantFall = realFall ? clamp((float) (-vy * 1.85D), 0.35F, 1.0F) : syntheticFall;
                fallIntensity += (wantFall - fallIntensity) * 0.32F;

                // Synthetic touchdown when previewed without actual air launch (or safety timeout)
                int fallbackEnd = kind == Kind.TRAMPOLINE ? 38 : 52;
                if ((!leftGround && ageTicks >= fallbackEnd) || airborneTicks >= MAX_AIRBORNE_HOLD_TICKS) {
                    landed = true;
                    landTicks = 0;
                    fallIntensity = 0.0F;
                    return fireOnce(6, Cue.LANDING_DUST);
                }
            } else if (landed) {
                landTicks++;
                fallIntensity *= 0.65F;
                if (landTicks >= LANDING_TICKS) {
                    kind = null;
                }
            }
            return Cue.NONE;
        }

        private Cue checkTimedCue(Kind k, float t) {
            if (k == Kind.ZHARKA) {
                if (t >= 0.62F && (firedCueMask & 1) == 0) return fireOnce(0, Cue.ZHARKA_SLAP_RIGHT_CHEST);
                if (t >= 0.94F && (firedCueMask & 2) == 0) return fireOnce(1, Cue.ZHARKA_SLAP_RIGHT_CHEST);
                if (t >= 1.22F && (firedCueMask & 4) == 0) return fireOnce(2, Cue.ZHARKA_SLAP_RIGHT_CHEST);
                if (t >= 1.54F && (firedCueMask & 8) == 0) return fireOnce(3, Cue.ZHARKA_SLAP_LEFT_ARM);
                if (t >= 1.80F && (firedCueMask & 16) == 0) return fireOnce(4, Cue.ZHARKA_SLAP_LEFT_ARM);
                if (t >= 2.06F && (firedCueMask & 32) == 0) return fireOnce(5, Cue.ZHARKA_SLAP_THIGHS);
            } else if (k == Kind.KISSEL) {
                if (t >= 0.84F && (firedCueMask & 1) == 0) return fireOnce(0, Cue.KISSEL_FLING_LEFT);
                if (t >= 1.28F && (firedCueMask & 2) == 0) return fireOnce(1, Cue.KISSEL_FLING_LEFT);
                if (t >= 1.84F && (firedCueMask & 4) == 0) return fireOnce(2, Cue.KISSEL_FLING_RIGHT);
                if (t >= 2.14F && (firedCueMask & 8) == 0) return fireOnce(3, Cue.KISSEL_FLING_BOTH);
                if (t >= 2.34F && (firedCueMask & 16) == 0) return fireOnce(4, Cue.KISSEL_FLING_BOTH);
            }
            return Cue.NONE;
        }

        private Cue fireOnce(int bit, Cue cue) {
            firedCueMask |= (1 << bit);
            return cue;
        }

        private void stepSprings() {
            for (int step = 0; step < SPRING_SUBSTEPS; step++) {
                for (int i = 0; i < CHANNEL_COUNT; i++) {
                    float w = OMEGA[i];
                    float z = ZETA[i];
                    float acc = (target[i] - curr[i]) * (w * w) - vel[i] * (2.0F * z * w);
                    vel[i] += acc * SUBSTEP_DT;
                    curr[i] += vel[i] * SUBSTEP_DT;
                }
            }
            curr[CH_WEIGHT] = clamp(curr[CH_WEIGHT], 0.0F, 1.0F);
        }

        /** Samples an interpolated render frame without mutating simulation state. */
        public Frame sample(float partialTick) {
            float p = clamp(partialTick, 0.0F, 1.0F);
            float weight = clamp(lerp(p, prev[CH_WEIGHT], curr[CH_WEIGHT]), 0.0F, 1.0F);
            float elapsed = lerp(p, prevAgeTicks, ageTicks) * SECONDS_PER_TICK;

            // Layer Electra's high-frequency organic neuromuscular buzz on top of smooth springs
            float tremor = lerp(p, prevTremorEnv, tremorEnv);
            float jA = 0.0F, jB = 0.0F, jC = 0.0F;
            if (tremor > 0.01F) {
                jA = ((float) Math.sin(elapsed * 126.0F) * 0.55F + smoothNoise(elapsed * 36.0F) * 0.45F) * tremor;
                jB = ((float) Math.cos(elapsed * 141.0F + 1.1F) * 0.55F + smoothNoise(elapsed * 33.0F + 19.0F) * 0.45F) * tremor;
                jC = ((float) Math.sin(elapsed * 114.0F + 2.3F) * 0.50F + smoothNoise(elapsed * 41.0F + 37.0F) * 0.50F) * tremor;
            }

            float spinDeg = lerp(p, prev[CH_SPIN_DEG], curr[CH_SPIN_DEG]);
            float spinRad = spinDeg * (PI / 180.0F);
            BodyPose body = new BodyPose(
                    weight,
                    lerp(p, prev[CH_BODY_Y], curr[CH_BODY_Y]),
                    lerp(p, prev[CH_BODY_PITCH], curr[CH_BODY_PITCH]) + jB * 0.032F,
                    lerp(p, prev[CH_BODY_YAW], curr[CH_BODY_YAW]) + jA * 0.042F,
                    lerp(p, prev[CH_BODY_ROLL], curr[CH_BODY_ROLL]) + jC * 0.032F,
                    spinRad,
                    lerp(p, prev[CH_TORSO_BEND], curr[CH_TORSO_BEND]),
                    lerp(p, prev[CH_HEAD_PITCH], curr[CH_HEAD_PITCH]) + jB * 0.055F,
                    lerp(p, prev[CH_HEAD_YAW], curr[CH_HEAD_YAW]) + jA * 0.065F,
                    lerp(p, prev[CH_HEAD_ROLL], curr[CH_HEAD_ROLL]) + jC * 0.050F,
                    new ArmPose(
                            lerp(p, prev[CH_R_PITCH], curr[CH_R_PITCH]) + jA * 0.055F,
                            lerp(p, prev[CH_R_YAW], curr[CH_R_YAW]) + jB * 0.045F,
                            lerp(p, prev[CH_R_ROLL], curr[CH_R_ROLL]) + jC * 0.055F,
                            lerp(p, prev[CH_R_BEND], curr[CH_R_BEND]) - jB * 0.065F),
                    new ArmPose(
                            lerp(p, prev[CH_L_PITCH], curr[CH_L_PITCH]) + jB * 0.060F,
                            lerp(p, prev[CH_L_YAW], curr[CH_L_YAW]) + jC * 0.045F,
                            lerp(p, prev[CH_L_ROLL], curr[CH_L_ROLL]) + jA * 0.055F,
                            lerp(p, prev[CH_L_BEND], curr[CH_L_BEND]) - jC * 0.070F),
                    new LegPose(
                            lerp(p, prev[CH_RL_PITCH], curr[CH_RL_PITCH]),
                            lerp(p, prev[CH_RL_ROLL], curr[CH_RL_ROLL]),
                            lerp(p, prev[CH_RL_BEND], curr[CH_RL_BEND])),
                    new LegPose(
                            lerp(p, prev[CH_LL_PITCH], curr[CH_LL_PITCH]),
                            lerp(p, prev[CH_LL_ROLL], curr[CH_LL_ROLL]),
                            lerp(p, prev[CH_LL_BEND], curr[CH_LL_BEND])));

            FirstPersonArm rightHand = new FirstPersonArm(
                    lerp(p, prev[CH_FP_RX], curr[CH_FP_RX]) + jA * 0.018F,
                    lerp(p, prev[CH_FP_RY], curr[CH_FP_RY]) + jB * 0.016F,
                    lerp(p, prev[CH_FP_RZ], curr[CH_FP_RZ]) + jC * 0.012F,
                    lerp(p, prev[CH_FP_RRX], curr[CH_FP_RRX]) + jB * 4.5F,
                    lerp(p, prev[CH_FP_RRY], curr[CH_FP_RRY]) + jA * 4.0F,
                    lerp(p, prev[CH_FP_RRZ], curr[CH_FP_RRZ]) + jC * 5.0F);

            FirstPersonArm leftHand = new FirstPersonArm(
                    lerp(p, prev[CH_FP_LX], curr[CH_FP_LX]) + jB * 0.018F,
                    lerp(p, prev[CH_FP_LY], curr[CH_FP_LY]) + jC * 0.016F,
                    lerp(p, prev[CH_FP_LZ], curr[CH_FP_LZ]) + jA * 0.012F,
                    lerp(p, prev[CH_FP_LRX], curr[CH_FP_LRX]) + jC * 4.5F,
                    lerp(p, prev[CH_FP_LRY], curr[CH_FP_LRY]) + jB * 4.0F,
                    lerp(p, prev[CH_FP_LRZ], curr[CH_FP_LRZ]) + jA * 5.0F);

            CameraPose camera = new CameraPose(
                    lerp(p, prev[CH_CAM_PITCH], curr[CH_CAM_PITCH]) + jB * 1.4F,
                    lerp(p, prev[CH_CAM_YAW], curr[CH_CAM_YAW]) + jA * 1.2F,
                    lerp(p, prev[CH_CAM_ROLL], curr[CH_CAM_ROLL]) + jC * 1.5F,
                    spinDeg,
                    weight);

            VfxPose vfx = lerpVfx(p, prevVfx, currVfx);
            return new Frame(kind, elapsed, body, rightHand, leftHand, camera, vfx);
        }
    }

    private static void fillNeutralTarget(float[] out) {
        for (int i = 0; i < CHANNEL_COUNT; i++) {
            out[i] = 0.0F;
        }
        // Rest park below camera frustum with shoulders oriented cleanly toward bottom-left / bottom-right.
        out[CH_FP_RX] = 0.44F;
        out[CH_FP_RY] = -0.98F;
        out[CH_FP_RZ] = -0.68F;
        out[CH_FP_RRX] = -68.0F;
        out[CH_FP_RRY] = 10.0F;
        out[CH_FP_RRZ] = 28.0F;
        out[CH_FP_LX] = -0.44F;
        out[CH_FP_LY] = -0.98F;
        out[CH_FP_LZ] = -0.68F;
        out[CH_FP_LRX] = -68.0F;
        out[CH_FP_LRY] = -10.0F;
        out[CH_FP_LRZ] = -28.0F;
    }

    private static float electraTremorEnv(float t) {
        float enter = smootherstep(0.0F, 0.12F, t);
        float t01 = smootherstep(0.22F, 0.40F, t);
        float t12 = smootherstep(1.16F, 1.40F, t);
        float hit = enter * (1.0F - t01);
        float lock = t01 * (1.0F - t12);
        float surge = Math.max(pulse(t, 0.62F, 0.09F, 0.16F), pulse(t, 1.00F, 0.09F, 0.16F));
        return clamp(hit * 0.85F + lock * (0.62F + 0.38F * surge), 0.0F, 1.0F);
    }

    private static VfxPose evaluateTarget(Kind kind, float t, boolean carouselDischarged,
                                          boolean landed, int landTicks, float fallIntensity,
                                          float[] out) {
        fillNeutralTarget(out);
        return switch (kind) {
            case ELECTRA -> targetElectra(t, out);
            case ZHARKA -> targetZharka(t, out);
            case KISSEL -> targetKissel(t, out);
            case CAROUSEL -> targetCarousel(t, carouselDischarged, landed, landTicks, fallIntensity, out);
            case TRAMPOLINE -> targetTrampoline(t, landed, landTicks, fallIntensity, out);
        };
    }

    // =========================================================================
    // 1. ELECTRA — Taser lock-up convulsion + post-shock "затуп" daze
    // =========================================================================
    private static VfxPose targetElectra(float t, float[] o) {
        float enter = smootherstep(0.0F, 0.12F, t);
        float t01 = smootherstep(0.22F, 0.40F, t);
        float t12 = smootherstep(1.16F, 1.40F, t);
        float exit = 1.0F - smootherstep(1.92F, 2.35F, t);

        float hit = enter * (1.0F - t01);
        float lock = t01 * (1.0F - t12);
        float daze = t12 * exit;
        float surge = Math.max(pulse(t, 0.62F, 0.09F, 0.16F), pulse(t, 1.00F, 0.09F, 0.16F));

        o[CH_WEIGHT] = clamp(hit + lock + daze, 0.0F, 1.0F);
        o[CH_BODY_Y] = -0.04F * lock - 0.16F * daze;
        o[CH_BODY_PITCH] = -0.30F * hit + (0.20F - 0.18F * surge) * lock + 0.36F * daze;
        o[CH_BODY_YAW] = -0.10F * hit + (0.24F + 0.08F * surge) * lock - 0.14F * sin((t - 1.25F) * 3.5F) * daze;
        o[CH_BODY_ROLL] = 0.08F * hit + (0.16F + 0.05F * surge) * lock + 0.10F * sin((t - 1.25F) * 2.8F) * daze;
        o[CH_TORSO_BEND] = -0.18F * hit + 0.22F * lock + 0.32F * daze;

        o[CH_HEAD_PITCH] = -0.44F * hit + (0.12F - 0.24F * surge) * lock + (0.48F + 0.07F * sin((t - 1.25F) * 5.0F)) * daze;
        o[CH_HEAD_YAW] = -0.18F * hit - 0.32F * lock + 0.24F * sin((t - 1.25F) * 4.2F) * daze;
        o[CH_HEAD_ROLL] = 0.18F * hit + 0.34F * lock - 0.20F * cos((t - 1.25F) * 3.4F) * daze;

        // Right arm: tight bicep flexion pulling forearm across chest, then heavy limp drop in daze
        o[CH_R_PITCH] = -0.88F * hit + (-0.78F - 0.16F * surge) * lock + 0.12F * daze;
        o[CH_R_YAW] = 0.22F * hit + (-0.42F - 0.10F * surge) * lock - 0.06F * daze;
        o[CH_R_ROLL] = 0.52F * hit + (0.34F + 0.14F * surge) * lock + 0.14F * daze;
        o[CH_R_BEND] = -(1.10F * hit + (1.42F + 0.14F * surge) * lock + 0.24F * daze);

        // Left arm: asymmetric abducted taser lock, then limp droop
        o[CH_L_PITCH] = -0.94F * hit + (-0.90F - 0.20F * surge) * lock + 0.08F * daze;
        o[CH_L_YAW] = -0.26F * hit + (0.30F + 0.08F * surge) * lock + 0.08F * daze;
        o[CH_L_ROLL] = -0.58F * hit + (-0.54F - 0.14F * surge) * lock - 0.14F * daze;
        o[CH_L_BEND] = -(1.02F * hit + (1.28F + 0.16F * surge) * lock + 0.22F * daze);

        // Legs: stiff wide lock, then knee-buckle sag in daze
        o[CH_RL_PITCH] = 0.20F * hit + 0.18F * lock - 0.24F * daze;
        o[CH_RL_ROLL] = 0.12F * (hit + lock) + 0.10F * daze;
        o[CH_RL_BEND] = 0.18F * lock + 0.56F * daze;
        o[CH_LL_PITCH] = -0.18F * hit - 0.22F * lock + 0.28F * daze;
        o[CH_LL_ROLL] = -0.12F * (hit + lock) - 0.10F * daze;
        o[CH_LL_BEND] = 0.16F * lock + 0.52F * daze;

        // First-person arms (wrist-anchored: rx < 0 points forearm forward from shoulder behind camera;
        // rz > 0 tilts right shoulder right/down, rz < 0 tilts left shoulder left/down).
        // Electra: asymmetric taser lock-up right in view with surges, then heavy limp slump in daze!
        float w = o[CH_WEIGHT];
        o[CH_FP_RX] = lerp(w, 0.44F, 0.24F * hit + (0.18F - 0.03F * surge) * lock + 0.34F * daze);
        o[CH_FP_RY] = lerp(w, -0.98F, -0.18F * hit + (-0.16F + 0.03F * surge) * lock - 0.54F * daze);
        o[CH_FP_RZ] = lerp(w, -0.68F, -0.64F * hit - 0.66F * lock - 0.72F * daze);
        o[CH_FP_RRX] = lerp(w, -68.0F, -56.0F * hit + (-54.0F + 6.0F * surge) * lock - 78.0F * daze);
        o[CH_FP_RRY] = lerp(w, 10.0F, 22.0F * hit + (34.0F + 8.0F * surge) * lock + 10.0F * daze);
        o[CH_FP_RRZ] = lerp(w, 28.0F, 34.0F * hit + (42.0F + 6.0F * surge) * lock + 22.0F * daze);

        o[CH_FP_LX] = lerp(w, -0.44F, -0.28F * hit + (-0.24F + 0.03F * surge) * lock - 0.36F * daze);
        o[CH_FP_LY] = lerp(w, -0.98F, -0.14F * hit + (-0.22F + 0.04F * surge) * lock - 0.58F * daze);
        o[CH_FP_LZ] = lerp(w, -0.68F, -0.66F * hit - 0.70F * lock - 0.74F * daze);
        o[CH_FP_LRX] = lerp(w, -68.0F, -52.0F * hit + (-60.0F + 8.0F * surge) * lock - 80.0F * daze);
        o[CH_FP_LRY] = lerp(w, -10.0F, -18.0F * hit + (-26.0F - 8.0F * surge) * lock - 8.0F * daze);
        o[CH_FP_LRZ] = lerp(w, -28.0F, -32.0F * hit + (-38.0F - 6.0F * surge) * lock - 24.0F * daze);

        o[CH_CAM_PITCH] = -3.8F * hit + (1.8F - 2.0F * surge) * lock + (4.2F + 1.1F * sin(t * 4.2F)) * daze;
        o[CH_CAM_YAW] = -1.6F * lock + 2.2F * sin((t - 1.25F) * 3.8F) * daze;
        o[CH_CAM_ROLL] = 3.2F * lock + 3.0F * sin((t - 1.25F) * 2.9F) * daze;

        float residualSpark = daze * (float) Math.pow(Math.max(0.0F, sin(t * 17.0F)), 6.0D) * 0.58F;
        float arc = clamp(hit * 1.15F + lock * (0.78F + 0.32F * surge) + residualSpark, 0.0F, 1.15F);
        return new VfxPose(arc, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    // =========================================================================
    // 2. ZHARKA — Beat flames off right shoulder/chest, left sleeve, and thighs
    // =========================================================================
    private static VfxPose targetZharka(float t, float[] o) {
        float enter = smootherstep(0.0F, 0.14F, t);
        float t01 = smootherstep(0.32F, 0.48F, t);
        float t12 = smootherstep(1.30F, 1.46F, t);
        float t23 = smootherstep(2.18F, 2.34F, t);
        float exit = 1.0F - smootherstep(2.46F, 2.75F, t);

        float recoil = enter * (1.0F - t01);
        float beatChest = t01 * (1.0F - t12);
        float beatLower = t12 * (1.0F - t23);
        float coolShake = t23 * exit;

        float leftSlap = max3(pulse(t, 0.64F, 0.13F, 0.16F), pulse(t, 0.96F, 0.12F, 0.15F), pulse(t, 1.24F, 0.11F, 0.14F));
        float leftWind = max3(pulse(t, 0.50F, 0.10F, 0.11F), pulse(t, 0.82F, 0.10F, 0.11F), pulse(t, 1.12F, 0.09F, 0.10F));
        float rightSlap = Math.max(pulse(t, 1.56F, 0.12F, 0.15F), pulse(t, 1.82F, 0.11F, 0.14F));
        float rightWind = Math.max(pulse(t, 1.44F, 0.09F, 0.10F), pulse(t, 1.70F, 0.09F, 0.10F));
        float crouchPat = pulse(t, 2.08F, 0.18F, 0.22F);

        o[CH_WEIGHT] = clamp(recoil + beatChest + beatLower + coolShake, 0.0F, 1.0F);
        o[CH_BODY_Y] = -0.05F * recoil - 0.06F * (leftSlap + rightSlap) - 0.18F * crouchPat;
        o[CH_BODY_PITCH] = -0.24F * recoil + (0.16F + 0.08F * leftSlap) * beatChest
                + (0.18F + 0.07F * rightSlap + 0.34F * crouchPat) * beatLower + 0.05F * coolShake;
        o[CH_BODY_YAW] = -0.16F * recoil + (-0.28F - 0.10F * leftSlap + 0.08F * leftWind) * beatChest
                + ((0.28F + 0.10F * rightSlap - 0.08F * rightWind) * (1.0F - crouchPat)) * beatLower;
        o[CH_BODY_ROLL] = 0.08F * recoil - 0.08F * leftSlap * beatChest + 0.08F * rightSlap * beatLower;
        o[CH_TORSO_BEND] = -0.14F * recoil + 0.18F * beatChest + (0.20F + 0.32F * crouchPat) * beatLower;

        o[CH_HEAD_PITCH] = -0.26F * recoil + (0.36F + 0.05F * leftSlap) * beatChest
                + (0.40F + 0.14F * crouchPat) * beatLower + 0.08F * coolShake;
        o[CH_HEAD_YAW] = 0.28F * recoil - 0.28F * beatChest + (0.26F * (1.0F - crouchPat)) * beatLower;
        o[CH_HEAD_ROLL] = -0.10F * recoil - 0.08F * beatChest + 0.08F * beatLower * (1.0F - crouchPat);

        // Left arm slaps right chest/shoulder (leftArm inward yaw is POSITIVE in MC!)
        float lP1Pitch = lerp(leftSlap, -0.85F, -1.20F) + 0.22F * leftWind;
        float lP1Yaw = lerp(leftSlap, 0.20F, 0.84F) - 0.30F * leftWind;
        float lP1Roll = lerp(leftSlap, -0.32F, 0.06F) - 0.18F * leftWind;
        float lP1Bend = -(lerp(leftSlap, 1.12F, 1.48F) - 0.36F * leftWind);

        float lP2Pitch = lerp(crouchPat, -0.78F + 0.08F * rightSlap, -0.52F);
        float lP2Yaw = lerp(crouchPat, 0.24F, 0.14F);
        float lP2Roll = lerp(crouchPat, -0.24F, -0.04F);
        float lP2Bend = -lerp(crouchPat, 1.00F, 0.50F);

        o[CH_L_PITCH] = -1.36F * recoil + lP1Pitch * beatChest + lP2Pitch * beatLower;
        o[CH_L_YAW] = 0.36F * recoil + lP1Yaw * beatChest + lP2Yaw * beatLower;
        o[CH_L_ROLL] = -0.34F * recoil + lP1Roll * beatChest + lP2Roll * beatLower;
        o[CH_L_BEND] = -1.44F * recoil + lP1Bend * beatChest + lP2Bend * beatLower;

        // Right arm: holds burning sleeve then slaps left sleeve/chest (rightArm inward yaw is NEGATIVE in MC!)
        float rP1Pitch = -0.68F + 0.14F * sin(t * 13.0F);
        float rP2Pitch = lerp(crouchPat, lerp(rightSlap, -0.84F, -1.18F) + 0.22F * rightWind, -0.52F);
        float rP2Yaw = lerp(crouchPat, lerp(rightSlap, -0.20F, -0.84F) + 0.30F * rightWind, -0.14F);
        float rP2Roll = lerp(crouchPat, lerp(rightSlap, 0.32F, -0.06F) + 0.18F * rightWind, 0.04F);
        float rP2Bend = -lerp(crouchPat, lerp(rightSlap, 1.12F, 1.48F) - 0.36F * rightWind, 0.50F);

        float shakeWave = sin((t - 2.18F) * 20.0F);
        o[CH_R_PITCH] = -1.28F * recoil + rP1Pitch * beatChest + rP2Pitch * beatLower + (-0.64F + 0.12F * shakeWave) * coolShake;
        o[CH_R_YAW] = -0.36F * recoil + 0.12F * beatChest + rP2Yaw * beatLower - 0.10F * coolShake;
        o[CH_R_ROLL] = 0.34F * recoil + 0.34F * beatChest + rP2Roll * beatLower + (0.26F - 0.16F * shakeWave) * coolShake;
        o[CH_R_BEND] = -1.40F * recoil + (-0.90F - 0.14F * cos(t * 13.0F)) * beatChest + rP2Bend * beatLower
                + (-0.90F - 0.28F * cos((t - 2.18F) * 20.0F)) * coolShake;

        // Legs: recoil step back + crouch knee bend
        float shift = sin(t * 7.0F) * (beatChest + beatLower) * 0.12F;
        o[CH_RL_PITCH] = -0.26F * recoil + shift - 0.30F * crouchPat;
        o[CH_LL_PITCH] = 0.22F * recoil - shift + 0.24F * crouchPat;
        o[CH_RL_ROLL] = 0.08F * (beatChest + beatLower);
        o[CH_LL_ROLL] = -0.08F * (beatChest + beatLower);
        o[CH_RL_BEND] = 0.22F * recoil + 0.22F * (beatChest + beatLower) + 0.62F * crouchPat;
        o[CH_LL_BEND] = 0.20F * recoil + 0.20F * (beatChest + beatLower) + 0.58F * crouchPat;

        // First-person hands: shield face -> left hand slaps right burning sleeve 3x -> right slaps left 2x -> thighs -> sting shake
        float w = o[CH_WEIGHT];
        float rFpX = 0.22F * recoil + 0.14F * beatChest
                + lerp(crouchPat, lerp(rightSlap, 0.38F + 0.08F * rightWind, -0.10F), 0.28F) * beatLower
                + (0.28F + 0.05F * shakeWave) * coolShake;
        float rFpY = -0.10F * recoil - 0.26F * beatChest
                + lerp(crouchPat, lerp(rightSlap, -0.18F, -0.24F), -0.62F) * beatLower
                + (-0.28F + 0.06F * cos((t - 2.18F) * 20.0F)) * coolShake;
        float rFpZ = -0.62F * recoil - 0.72F * beatChest
                + lerp(crouchPat, lerp(rightSlap, -0.66F, -0.62F), -0.74F) * beatLower - 0.68F * coolShake;
        float rFpRx = -52.0F * recoil - 68.0F * beatChest
                + lerp(crouchPat, lerp(rightSlap, -60.0F, -52.0F), -82.0F) * beatLower + (-64.0F + 12.0F * shakeWave) * coolShake;
        float rFpRy = 34.0F * recoil + 42.0F * beatChest
                + lerp(crouchPat, lerp(rightSlap, 16.0F, 52.0F), 14.0F) * beatLower + (18.0F + 14.0F * shakeWave) * coolShake;
        float rFpRz = 38.0F * recoil + 44.0F * beatChest
                + lerp(crouchPat, lerp(rightSlap, 28.0F, 48.0F), 20.0F) * beatLower + (28.0F + 16.0F * shakeWave) * coolShake;

        float lFpX = -0.24F * recoil + lerp(leftSlap, -0.38F - 0.08F * leftWind, 0.10F) * beatChest
                + lerp(crouchPat, -0.14F, -0.28F) * beatLower - 0.42F * coolShake;
        float lFpY = -0.08F * recoil + lerp(leftSlap, -0.18F, -0.24F) * beatChest
                + lerp(crouchPat, -0.26F, -0.62F) * beatLower - 0.74F * coolShake;
        float lFpZ = -0.62F * recoil + lerp(leftSlap, -0.66F, -0.62F) * beatChest - 0.72F * beatLower - 0.70F * coolShake;
        float lFpRx = -52.0F * recoil + lerp(leftSlap, -60.0F, -52.0F) * beatChest
                + lerp(crouchPat, -68.0F, -82.0F) * beatLower - 74.0F * coolShake;
        float lFpRy = -34.0F * recoil + lerp(leftSlap, -16.0F, -52.0F) * beatChest
                + lerp(crouchPat, -42.0F, -14.0F) * beatLower - 10.0F * coolShake;
        float lFpRz = -38.0F * recoil + lerp(leftSlap, -28.0F, -48.0F) * beatChest
                + lerp(crouchPat, -44.0F, -20.0F) * beatLower - 26.0F * coolShake;

        o[CH_FP_RX] = lerp(w, 0.44F, rFpX);
        o[CH_FP_RY] = lerp(w, -0.98F, rFpY);
        o[CH_FP_RZ] = lerp(w, -0.68F, rFpZ);
        o[CH_FP_RRX] = lerp(w, -68.0F, rFpRx);
        o[CH_FP_RRY] = lerp(w, 10.0F, rFpRy);
        o[CH_FP_RRZ] = lerp(w, 28.0F, rFpRz);

        o[CH_FP_LX] = lerp(w, -0.44F, lFpX);
        o[CH_FP_LY] = lerp(w, -0.98F, lFpY);
        o[CH_FP_LZ] = lerp(w, -0.68F, lFpZ);
        o[CH_FP_LRX] = lerp(w, -68.0F, lFpRx);
        o[CH_FP_LRY] = lerp(w, -10.0F, lFpRy);
        o[CH_FP_LRZ] = lerp(w, -28.0F, lFpRz);

        o[CH_CAM_PITCH] = -3.6F * recoil + (2.4F + 1.4F * leftSlap) * beatChest + (2.6F + 1.4F * rightSlap + 3.6F * crouchPat) * beatLower;
        o[CH_CAM_YAW] = 1.6F * recoil - 2.0F * beatChest + 2.0F * beatLower * (1.0F - crouchPat);
        o[CH_CAM_ROLL] = -2.2F * leftSlap * beatChest + 2.2F * rightSlap * beatLower;

        float fRS = clamp(smoothstep(0.0F, 0.16F, t) * (1.0F - smoothstep(0.60F, 1.32F, t) * 0.86F) * (1.0F - smoothstep(2.10F, 2.55F, t)), 0.0F, 1.0F);
        float fCh = clamp(smoothstep(0.0F, 0.16F, t) * (1.0F - smoothstep(0.92F, 1.65F, t) * 0.82F) * (1.0F - smoothstep(2.10F, 2.55F, t)), 0.0F, 1.0F);
        float fLA = clamp(smoothstep(0.02F, 0.18F, t) * (1.0F - smoothstep(1.52F, 1.98F, t) * 0.88F) * (1.0F - smoothstep(2.15F, 2.55F, t)), 0.0F, 1.0F);
        float fLg = clamp(smoothstep(0.0F, 0.14F, t) * (1.0F - smoothstep(2.02F, 2.38F, t) * 0.92F), 0.0F, 1.0F);
        return new VfxPose(0, fRS, fCh, fLA, fLg, 0, 0, 0, 0, 0, 0);
    }

    // =========================================================================
    // 3. KISSEL — Scrape thick burning acid off sleeves/chest & double flick
    // =========================================================================
    private static VfxPose targetKissel(float t, float[] o) {
        float enter = smootherstep(0.0F, 0.16F, t);
        float t01 = smootherstep(0.38F, 0.54F, t);
        float t12 = smootherstep(1.36F, 1.52F, t);
        float t23 = smootherstep(1.94F, 2.08F, t);
        float exit = 1.0F - smootherstep(2.44F, 2.85F, t);

        float wince = enter * (1.0F - t01);
        float scrapeR = t01 * (1.0F - t12);
        float scrapeL = t12 * (1.0F - t23);
        float flick = t23 * exit;

        float wipeR = t < 0.95F ? smootherstep(0.54F, 0.84F, t) : smootherstep(0.98F, 1.28F, t);
        float resetMid = pulse(t, 0.94F, 0.08F, 0.08F);
        float flickR = Math.max(pulse(t, 0.86F, 0.07F, 0.10F), pulse(t, 1.30F, 0.07F, 0.11F));
        float wipeL = smootherstep(1.50F, 1.84F, t);
        float flickL = pulse(t, 1.86F, 0.07F, 0.11F);
        float whipBoth = Math.max(pulse(t, 2.16F, 0.08F, 0.11F), pulse(t, 2.36F, 0.08F, 0.13F));

        o[CH_WEIGHT] = clamp(wince + scrapeR + scrapeL + flick, 0.0F, 1.0F);
        o[CH_BODY_Y] = -0.07F * wince - 0.08F * (scrapeR + scrapeL) - 0.06F * whipBoth * flick;
        o[CH_BODY_PITCH] = 0.20F * wince + 0.22F * scrapeR + 0.24F * scrapeL + (0.14F + 0.10F * whipBoth) * flick;
        o[CH_BODY_YAW] = -0.18F * wince + (-0.22F + 0.12F * flickR) * scrapeR + (0.24F - 0.12F * flickL) * scrapeL;
        o[CH_BODY_ROLL] = 0.08F * wince - 0.06F * scrapeR + 0.06F * scrapeL;
        o[CH_TORSO_BEND] = 0.20F * wince + 0.22F * (scrapeR + scrapeL) + 0.14F * flick;

        o[CH_HEAD_PITCH] = 0.34F * wince + 0.40F * scrapeR + 0.42F * scrapeL + 0.22F * flick;
        o[CH_HEAD_YAW] = -0.16F * scrapeR + 0.20F * scrapeL + 0.16F * flickR - 0.16F * flickL;
        o[CH_HEAD_ROLL] = -0.12F * wince - 0.08F * scrapeR + 0.08F * scrapeL;

        // Right arm: held out for scraping -> crosses to scrape chest & left forearm -> double elbow whip
        float rScrapeLPitch = lerp(wipeL, -1.14F, -0.58F) + 0.18F * flickL;
        float rScrapeLYaw = lerp(wipeL, -0.86F, -0.34F) + 0.62F * flickL;
        float rScrapeLRoll = lerp(wipeL, -0.06F, 0.26F) + 0.28F * flickL;
        float rScrapeLBend = -(lerp(wipeL, 1.44F, 0.88F) - 0.56F * flickL);

        float rFlickPitch = lerp(whipBoth, -0.84F, -0.34F);
        float rFlickYaw = lerp(whipBoth, -0.04F, 0.24F);
        float rFlickRoll = lerp(whipBoth, 0.26F, 0.54F);
        float rFlickBend = -lerp(whipBoth, 1.32F, 0.20F);

        o[CH_R_PITCH] = -0.62F * wince + (-0.72F + 0.06F * flickR) * scrapeR + rScrapeLPitch * scrapeL + rFlickPitch * flick;
        o[CH_R_YAW] = 0.34F * wince - 0.22F * scrapeR + rScrapeLYaw * scrapeL + rFlickYaw * flick;
        o[CH_R_ROLL] = 0.44F * wince + 0.24F * scrapeR + rScrapeLRoll * scrapeL + rFlickRoll * flick;
        o[CH_R_BEND] = -1.02F * wince - 1.08F * scrapeR + rScrapeLBend * scrapeL + rFlickBend * flick;

        // Left arm: scrapes firmly down right forearm + outward flick -> held out -> double elbow whip
        float lScrapeRPitch = lerp(wipeR, -1.18F, -0.60F) + 0.20F * flickR - 0.24F * resetMid;
        float lScrapeRYaw = lerp(wipeR, 0.88F, 0.34F) - 0.64F * flickR;
        float lScrapeRRoll = lerp(wipeR, 0.06F, -0.28F) - 0.30F * flickR;
        float lScrapeRBend = -(lerp(wipeR, 1.46F, 0.88F) - 0.56F * flickR);

        float lFlickPitch = lerp(whipBoth, -0.84F, -0.34F);
        float lFlickYaw = lerp(whipBoth, 0.04F, -0.24F);
        float lFlickRoll = lerp(whipBoth, -0.26F, -0.54F);
        float lFlickBend = -lerp(whipBoth, 1.32F, 0.20F);

        o[CH_L_PITCH] = -0.68F * wince + lScrapeRPitch * scrapeR + (-0.72F + 0.06F * flickL) * scrapeL + lFlickPitch * flick;
        o[CH_L_YAW] = -0.34F * wince + lScrapeRYaw * scrapeR + 0.22F * scrapeL + lFlickYaw * flick;
        o[CH_L_ROLL] = -0.46F * wince + lScrapeRRoll * scrapeR - 0.24F * scrapeL + lFlickRoll * flick;
        o[CH_L_BEND] = -1.06F * wince + lScrapeRBend * scrapeR - 1.08F * scrapeL + lFlickBend * flick;

        // Legs: lift right foot from acid burn, wide tense stance
        o[CH_RL_PITCH] = -0.42F * wince + 0.14F * (scrapeR + scrapeL);
        o[CH_LL_PITCH] = 0.16F * wince - 0.12F * (scrapeR + scrapeL);
        o[CH_RL_ROLL] = 0.10F * (wince + scrapeR + scrapeL);
        o[CH_LL_ROLL] = -0.10F * (wince + scrapeR + scrapeL);
        o[CH_RL_BEND] = 0.52F * wince + 0.24F * (scrapeR + scrapeL);
        o[CH_LL_BEND] = 0.24F * (wince + scrapeR + scrapeL);

        // First-person hands: left visibly drags forward along glowing acid-coated right sleeve & flings left -> swap -> double whip
        float w = o[CH_WEIGHT];
        float rFpX = 0.34F * wince + 0.12F * scrapeR
                + (lerp(wipeL, -0.06F, -0.18F) + 0.34F * flickL) * scrapeL
                + lerp(whipBoth, 0.28F, 0.44F) * flick;
        float rFpY = -0.26F * wince - 0.26F * scrapeR
                + lerp(wipeL, -0.16F, -0.28F) * scrapeL
                + lerp(whipBoth, -0.20F, -0.52F) * flick;
        float rFpZ = -0.70F * wince - 0.74F * scrapeR
                + lerp(wipeL, -0.58F, -0.78F) * scrapeL
                + lerp(whipBoth, -0.66F, -0.78F) * flick;
        float rFpRx = -66.0F * wince - 70.0F * scrapeR
                + lerp(wipeL, -54.0F, -72.0F) * scrapeL
                + lerp(whipBoth, -52.0F, -84.0F) * flick;
        float rFpRy = 10.0F * wince + 42.0F * scrapeR
                + (lerp(wipeL, 48.0F, 34.0F) - 36.0F * flickL) * scrapeL
                + lerp(whipBoth, 16.0F, -10.0F) * flick;
        float rFpRz = 32.0F * wince + 44.0F * scrapeR
                + lerp(wipeL, 42.0F, 26.0F) * scrapeL
                + lerp(whipBoth, 24.0F, 44.0F) * flick;

        float lFpX = -0.34F * wince
                + (lerp(wipeR, 0.06F, 0.18F) - 0.34F * flickR) * scrapeR
                - 0.12F * scrapeL
                + lerp(whipBoth, -0.28F, -0.44F) * flick;
        float lFpY = -0.26F * wince
                + (lerp(wipeR, -0.16F, -0.28F) + 0.06F * resetMid) * scrapeR
                - 0.26F * scrapeL
                + lerp(whipBoth, -0.20F, -0.52F) * flick;
        float lFpZ = -0.70F * wince
                + lerp(wipeR, -0.58F, -0.78F) * scrapeR
                - 0.74F * scrapeL
                + lerp(whipBoth, -0.66F, -0.78F) * flick;
        float lFpRx = -66.0F * wince
                + lerp(wipeR, -54.0F, -72.0F) * scrapeR
                - 70.0F * scrapeL
                + lerp(whipBoth, -52.0F, -84.0F) * flick;
        float lFpRy = -10.0F * wince
                + (lerp(wipeR, -48.0F, -34.0F) + 36.0F * flickR) * scrapeR
                - 42.0F * scrapeL
                + lerp(whipBoth, -16.0F, 10.0F) * flick;
        float lFpRz = -32.0F * wince
                + lerp(wipeR, -42.0F, -26.0F) * scrapeR
                - 44.0F * scrapeL
                + lerp(whipBoth, -24.0F, -44.0F) * flick;

        o[CH_FP_RX] = lerp(w, 0.44F, rFpX);
        o[CH_FP_RY] = lerp(w, -0.98F, rFpY);
        o[CH_FP_RZ] = lerp(w, -0.68F, rFpZ);
        o[CH_FP_RRX] = lerp(w, -68.0F, rFpRx);
        o[CH_FP_RRY] = lerp(w, 10.0F, rFpRy);
        o[CH_FP_RRZ] = lerp(w, 28.0F, rFpRz);

        o[CH_FP_LX] = lerp(w, -0.44F, lFpX);
        o[CH_FP_LY] = lerp(w, -0.98F, lFpY);
        o[CH_FP_LZ] = lerp(w, -0.68F, lFpZ);
        o[CH_FP_LRX] = lerp(w, -68.0F, lFpRx);
        o[CH_FP_LRY] = lerp(w, -10.0F, lFpRy);
        o[CH_FP_LRZ] = lerp(w, -28.0F, lFpRz);

        o[CH_CAM_PITCH] = 2.4F * wince + 2.6F * (scrapeR + scrapeL) + (1.8F + 1.8F * whipBoth) * flick;
        o[CH_CAM_YAW] = -1.6F * scrapeR + 1.6F * scrapeL;
        o[CH_CAM_ROLL] = -1.4F * wince + 2.0F * flickR - 2.0F * flickL;

        float aRA = clamp(smoothstep(0.0F, 0.14F, t) * (1.0F - smoothstep(0.76F, 1.34F, t) * 0.82F) * (1.0F - smoothstep(2.18F, 2.65F, t)), 0.0F, 1.0F);
        float aCh = clamp(smoothstep(0.0F, 0.16F, t) * (1.0F - smoothstep(1.52F, 1.88F, t) * 0.82F) * (1.0F - smoothstep(2.18F, 2.65F, t)), 0.0F, 1.0F);
        float aLA = clamp(smoothstep(0.0F, 0.16F, t) * (1.0F - smoothstep(1.58F, 1.98F, t) * 0.80F) * (1.0F - smoothstep(2.18F, 2.65F, t)), 0.0F, 1.0F);
        return new VfxPose(0, 0, 0, 0, 0, aRA, aCh, aLA, 0, 0, 0);
    }

    // =========================================================================
    // 4. CAROUSEL — Vortex capture/spin -> Throw & falling outstretched arms -> Landing
    // =========================================================================
    private static VfxPose targetCarousel(float t, boolean discharged, boolean landed, int landTicks,
                                          float fallIntensity, float[] o) {
        float enter = smootherstep(0.0F, 0.16F, t);
        boolean inFlight = discharged || t >= 1.60F;
        float landFrac = landed ? clamp(landTicks / (float) LANDING_TICKS, 0.0F, 1.0F) : 0.0F;
        float landExit = landed ? (1.0F - smootherstep(0.45F, 1.0F, landFrac)) : 1.0F;
        float landSquat = landed ? pulse(landFrac, 0.24F, 0.22F, 0.56F) : 0.0F;

        float spinPhase = (!inFlight && !landed) ? enter : 0.0F;
        float fallPhase = (inFlight && !landed) ? 1.0F : 0.0F;
        float landPhase = landed ? landExit : 0.0F;
        float fp = clamp(fallIntensity, 0.0F, 1.0F);

        float sway = sin(t * 7.2F);
        float airWobble = sin(t * 11.0F) * (1.0F - fp * 0.40F);

        // Spectacular continuous 720° (2 full revolutions) vortex spin:
        // accelerates smoothly from 0° -> 540° during the 1.6s capture, then coasts to 720°
        // (= 0° mod 360°) as the player gets ejected into the fall!
        float spinTargetDeg;
        if (!inFlight && !landed) {
            float u = clamp(t / 1.60F, 0.0F, 1.0F);
            // Smooth acceleration curve (starts gently, whips rapidly toward discharge)
            spinTargetDeg = 540.0F * (0.28F * u + 0.72F * u * u);
        } else if (!landed) {
            float post = clamp((t - 1.60F) / 0.55F, 0.0F, 1.0F);
            spinTargetDeg = 540.0F + 180.0F * smootherstep(0.0F, 1.0F, post);
        } else {
            spinTargetDeg = 720.0F;
        }

        o[CH_WEIGHT] = clamp(spinPhase + fallPhase + landPhase, 0.0F, 1.0F);
        o[CH_SPIN_DEG] = spinTargetDeg;
        o[CH_BODY_Y] = -0.22F * landSquat;
        o[CH_BODY_PITCH] = (-0.28F + 0.14F * sway) * spinPhase
                + lerp(fp, -0.14F, 0.34F) * fallPhase
                + 0.36F * landSquat;
        o[CH_BODY_YAW] = (0.18F * sin(t * 5.6F)) * spinPhase + (0.08F * sin(t * 7.0F)) * fallPhase;
        o[CH_BODY_ROLL] = (0.32F + 0.14F * cos(t * 5.0F)) * spinPhase - 0.08F * fp * fallPhase;
        o[CH_TORSO_BEND] = -0.10F * spinPhase + lerp(fp, -0.06F, 0.28F) * fallPhase + 0.32F * landSquat;

        o[CH_HEAD_PITCH] = 0.16F * sin(t * 6.0F) * spinPhase + lerp(fp, 0.12F, 0.48F) * fallPhase + 0.20F * landSquat;
        o[CH_HEAD_YAW] = -0.24F * cos(t * 5.4F) * spinPhase + 0.14F * sin(landFrac * 7.0F) * landPhase;
        o[CH_HEAD_ROLL] = -0.20F * sin(t * 5.0F) * spinPhase + 0.12F * cos(landFrac * 6.0F) * landPhase;

        // Arms: flailing in vortex -> OUTSTRETCHED FORWARD-DOWN WHILE FALLING -> brace on landing
        o[CH_R_PITCH] = (-1.45F + 0.26F * sway) * spinPhase
                + (lerp(fp, -1.52F, -1.08F) + 0.08F * airWobble) * fallPhase
                + (-0.82F * landSquat) * landPhase;
        o[CH_R_YAW] = (0.26F - 0.18F * cos(t * 7.0F)) * spinPhase
                + lerp(fp, 0.12F, -0.14F) * fallPhase
                - 0.12F * landSquat * landPhase;
        o[CH_R_ROLL] = (0.86F + 0.20F * sway) * spinPhase
                + lerp(fp, 0.62F, 0.28F) * fallPhase
                + 0.26F * landSquat * landPhase;
        o[CH_R_BEND] = -(0.92F + 0.32F * cos(t * 7.5F)) * spinPhase
                - lerp(fp, 0.56F, 0.26F) * fallPhase // stretched out!
                - (0.92F * landSquat + 0.18F) * landPhase;

        o[CH_L_PITCH] = (-1.58F - 0.26F * sway) * spinPhase
                + (lerp(fp, -1.40F, -1.16F) - 0.08F * airWobble) * fallPhase
                + (-0.78F * landSquat) * landPhase;
        o[CH_L_YAW] = (-0.26F + 0.18F * cos(t * 7.0F)) * spinPhase
                + lerp(fp, -0.12F, 0.14F) * fallPhase
                + 0.12F * landSquat * landPhase;
        o[CH_L_ROLL] = (-0.90F - 0.20F * sway) * spinPhase
                + lerp(fp, -0.66F, -0.32F) * fallPhase
                - 0.26F * landSquat * landPhase;
        o[CH_L_BEND] = -(1.00F - 0.32F * cos(t * 7.5F)) * spinPhase
                - lerp(fp, 0.62F, 0.30F) * fallPhase
                - (0.92F * landSquat + 0.18F) * landPhase;

        // Legs: dangling loosely in vortex -> staggered fall anticipation -> deep knee landing shock
        float dangle = sin(t * 6.8F) * 0.36F;
        o[CH_RL_PITCH] = (-0.32F + dangle) * spinPhase + lerp(fp, -0.26F, 0.22F) * fallPhase - 0.36F * landSquat;
        o[CH_LL_PITCH] = (0.28F - dangle) * spinPhase + lerp(fp, 0.24F, -0.18F) * fallPhase + 0.30F * landSquat;
        o[CH_RL_ROLL] = 0.14F * (spinPhase + fallPhase) + 0.14F * landSquat;
        o[CH_LL_ROLL] = -0.14F * (spinPhase + fallPhase) - 0.14F * landSquat;
        o[CH_RL_BEND] = (0.45F + 0.20F * cos(t * 6.8F)) * spinPhase + lerp(fp, 0.42F, 0.28F) * fallPhase + 0.78F * landSquat;
        o[CH_LL_BEND] = (0.48F - 0.20F * cos(t * 6.8F)) * spinPhase + lerp(fp, 0.50F, 0.34F) * fallPhase + 0.74F * landSquat;

        // First-person hands: grasping air in vortex -> CLEARLY OUTSTRETCHED FORWARD-DOWN WHILE FALLING -> brace on landing!
        float w = o[CH_WEIGHT];
        float rFpX = (0.36F + 0.06F * sway) * spinPhase + lerp(fp, 0.36F, 0.24F) * fallPhase + 0.28F * landPhase;
        float rFpY = (-0.22F + 0.06F * cos(t * 6.5F)) * spinPhase + (lerp(fp, -0.22F, -0.14F) + 0.03F * airWobble) * fallPhase + (-0.34F - 0.22F * landSquat) * landPhase;
        float rFpZ = -0.68F * spinPhase + lerp(fp, -0.74F, -0.86F) * fallPhase - 0.72F * landPhase;
        float rFpRx = -60.0F * spinPhase + (lerp(fp, -68.0F, -78.0F) + 4.0F * airWobble) * fallPhase + (-74.0F - 10.0F * landSquat) * landPhase;
        float rFpRy = (12.0F + 8.0F * sway) * spinPhase + lerp(fp, 10.0F, 18.0F) * fallPhase + 16.0F * landPhase;
        float rFpRz = 32.0F * spinPhase + lerp(fp, 30.0F, 20.0F) * fallPhase + 24.0F * landPhase;

        float lFpX = (-0.36F - 0.06F * sway) * spinPhase + lerp(fp, -0.36F, -0.24F) * fallPhase - 0.28F * landPhase;
        float lFpY = (-0.20F - 0.06F * cos(t * 6.5F)) * spinPhase + (lerp(fp, -0.20F, -0.16F) - 0.03F * airWobble) * fallPhase + (-0.34F - 0.22F * landSquat) * landPhase;
        float lFpZ = -0.68F * spinPhase + lerp(fp, -0.74F, -0.86F) * fallPhase - 0.72F * landPhase;
        float lFpRx = -60.0F * spinPhase + (lerp(fp, -66.0F, -76.0F) - 4.0F * airWobble) * fallPhase + (-74.0F - 10.0F * landSquat) * landPhase;
        float lFpRy = (-12.0F - 8.0F * sway) * spinPhase + lerp(fp, -10.0F, -18.0F) * fallPhase - 16.0F * landPhase;
        float lFpRz = -32.0F * spinPhase + lerp(fp, -30.0F, -20.0F) * fallPhase - 24.0F * landPhase;

        o[CH_FP_RX] = lerp(w, 0.44F, rFpX);
        o[CH_FP_RY] = lerp(w, -0.98F, rFpY);
        o[CH_FP_RZ] = lerp(w, -0.68F, rFpZ);
        o[CH_FP_RRX] = lerp(w, -68.0F, rFpRx);
        o[CH_FP_RRY] = lerp(w, 10.0F, rFpRy);
        o[CH_FP_RRZ] = lerp(w, 28.0F, rFpRz);

        o[CH_FP_LX] = lerp(w, -0.44F, lFpX);
        o[CH_FP_LY] = lerp(w, -0.98F, lFpY);
        o[CH_FP_LZ] = lerp(w, -0.68F, lFpZ);
        o[CH_FP_LRX] = lerp(w, -68.0F, lFpRx);
        o[CH_FP_LRY] = lerp(w, -10.0F, lFpRy);
        o[CH_FP_LRZ] = lerp(w, -28.0F, lFpRz);

        o[CH_CAM_PITCH] = (-2.2F + 2.4F * sin(t * 5.0F)) * spinPhase + lerp(fp, 1.4F, 4.4F) * fallPhase + 3.6F * landSquat;
        o[CH_CAM_YAW] = 0.0F;
        o[CH_CAM_ROLL] = (8.5F + 2.0F * sin(t * 5.2F)) * spinPhase + 1.4F * fallPhase + 2.2F * cos(landFrac * 5.5F) * landPhase;

        float vortex = clamp(spinPhase * 1.1F + pulse(t, 1.62F, 0.08F, 0.25F) * 0.85F, 0.0F, 1.15F);
        float wind = clamp(fp * fallPhase + spinPhase * 0.4F, 0.0F, 1.0F);
        return new VfxPose(0, 0, 0, 0, 0, 0, 0, 0, vortex, 0, wind);
    }

    // =========================================================================
    // 5. TRAMPOLINE — Shock launch -> Apex -> Falling outstretched arms -> Landing
    // =========================================================================
    private static VfxPose targetTrampoline(float t, boolean landed, int landTicks,
                                            float fallIntensity, float[] o) {
        float enter = smootherstep(0.0F, 0.09F, t);
        float t01 = smootherstep(0.32F, 0.48F, t);
        float landFrac = landed ? clamp(landTicks / (float) LANDING_TICKS, 0.0F, 1.0F) : 0.0F;
        float landExit = landed ? (1.0F - smootherstep(0.45F, 1.0F, landFrac)) : 1.0F;
        float landSquat = landed ? pulse(landFrac, 0.24F, 0.22F, 0.56F) : 0.0F;

        float launch = (!landed) ? enter * (1.0F - t01) : 0.0F;
        float airPhase = (!landed) ? t01 : 0.0F;
        float landPhase = landed ? landExit : 0.0F;
        float fp = clamp(fallIntensity, 0.0F, 1.0F);
        float wobble = sin(t * 10.5F) * (1.0F - fp * 0.35F);

        o[CH_WEIGHT] = clamp(launch + airPhase + landPhase, 0.0F, 1.0F);
        o[CH_BODY_Y] = -0.24F * landSquat;
        o[CH_BODY_PITCH] = -0.24F * launch + lerp(fp, 0.10F, 0.38F) * airPhase + 0.40F * landSquat;
        o[CH_BODY_YAW] = -0.10F * launch + 0.08F * sin(t * 7.5F) * airPhase;
        o[CH_BODY_ROLL] = 0.06F * launch + 0.06F * cos(t * 6.8F) * airPhase;
        o[CH_TORSO_BEND] = -0.16F * launch + lerp(fp, 0.08F, 0.30F) * airPhase + 0.36F * landSquat;

        o[CH_HEAD_PITCH] = -0.34F * launch + lerp(fp, 0.24F, 0.54F) * airPhase + 0.24F * landSquat;
        o[CH_HEAD_YAW] = 0.06F * sin(t * 6.0F) * airPhase;
        o[CH_HEAD_ROLL] = 0.08F * launch - 0.05F * airPhase;

        // Arms: thrown down/wide on blast -> sweep wide at apex -> CLEARLY OUTSTRETCHED FORWARD-DOWN IN FALL!
        o[CH_R_PITCH] = 0.22F * launch + (lerp(fp, -1.00F, -1.06F) + 0.08F * wobble) * airPhase + (-0.86F * landSquat) * landPhase;
        o[CH_R_YAW] = 0.18F * launch + lerp(fp, 0.22F, -0.16F) * airPhase - 0.14F * landSquat * landPhase;
        o[CH_R_ROLL] = 0.66F * launch + lerp(fp, 0.72F, 0.24F) * airPhase + 0.28F * landSquat * landPhase;
        o[CH_R_BEND] = -0.34F * launch - lerp(fp, 0.76F, 0.22F) * airPhase - (0.98F * landSquat + 0.18F) * landPhase;

        o[CH_L_PITCH] = 0.16F * launch + (lerp(fp, -1.12F, -1.14F) - 0.08F * wobble) * airPhase + (-0.80F * landSquat) * landPhase;
        o[CH_L_YAW] = -0.18F * launch + lerp(fp, -0.22F, 0.16F) * airPhase + 0.14F * landSquat * landPhase;
        o[CH_L_ROLL] = -0.70F * launch + lerp(fp, -0.76F, -0.26F) * airPhase - 0.28F * landSquat * landPhase;
        o[CH_L_BEND] = -0.38F * launch - lerp(fp, 0.84F, 0.26F) * airPhase - (0.98F * landSquat + 0.18F) * landPhase;

        // Legs: stretched down on upward blast -> tucked at apex -> staggered for touchdown -> deep landing squat
        o[CH_RL_PITCH] = 0.18F * launch + lerp(fp, -0.32F, 0.20F) * airPhase - 0.38F * landSquat;
        o[CH_LL_PITCH] = 0.24F * launch + lerp(fp, 0.20F, -0.16F) * airPhase + 0.32F * landSquat;
        o[CH_RL_ROLL] = 0.12F * airPhase + 0.15F * landSquat;
        o[CH_LL_ROLL] = -0.12F * airPhase - 0.15F * landSquat;
        o[CH_RL_BEND] = 0.14F * launch + lerp(fp, 0.54F, 0.24F) * airPhase + 0.82F * landSquat;
        o[CH_LL_BEND] = 0.18F * launch + lerp(fp, 0.62F, 0.32F) * airPhase + 0.78F * landSquat;

        // First-person hands: drop away on upward blast -> REACH OUT CLEARLY IN FRONT OF CAMERA WHILE FALLING -> brace on landing!
        float w = o[CH_WEIGHT];
        float rFpX = 0.42F * launch + lerp(fp, 0.36F, 0.22F) * airPhase + 0.28F * landPhase;
        float rFpY = -0.50F * launch + (lerp(fp, -0.28F, -0.14F) + 0.03F * wobble) * airPhase + (-0.34F - 0.24F * landSquat) * landPhase;
        float rFpZ = -0.66F * launch + lerp(fp, -0.74F, -0.88F) * airPhase - 0.72F * landPhase;
        float rFpRx = -80.0F * launch + (lerp(fp, -66.0F, -78.0F) + 4.0F * wobble) * airPhase + (-74.0F - 10.0F * landSquat) * landPhase;
        float rFpRy = 4.0F * launch + lerp(fp, 8.0F, 18.0F) * airPhase + 16.0F * landPhase;
        float rFpRz = 34.0F * launch + lerp(fp, 30.0F, 18.0F) * airPhase + 24.0F * landPhase;

        float lFpX = -0.42F * launch + lerp(fp, -0.36F, -0.22F) * airPhase - 0.28F * landPhase;
        float lFpY = -0.52F * launch + (lerp(fp, -0.26F, -0.16F) - 0.03F * wobble) * airPhase + (-0.34F - 0.24F * landSquat) * landPhase;
        float lFpZ = -0.66F * launch + lerp(fp, -0.74F, -0.88F) * airPhase - 0.72F * landPhase;
        float lFpRx = -80.0F * launch + (lerp(fp, -64.0F, -76.0F) - 4.0F * wobble) * airPhase + (-74.0F - 10.0F * landSquat) * landPhase;
        float lFpRy = -4.0F * launch + lerp(fp, -8.0F, -18.0F) * airPhase - 16.0F * landPhase;
        float lFpRz = -34.0F * launch + lerp(fp, -30.0F, -18.0F) * airPhase - 24.0F * landPhase;

        o[CH_FP_RX] = lerp(w, 0.44F, rFpX);
        o[CH_FP_RY] = lerp(w, -0.98F, rFpY);
        o[CH_FP_RZ] = lerp(w, -0.68F, rFpZ);
        o[CH_FP_RRX] = lerp(w, -68.0F, rFpRx);
        o[CH_FP_RRY] = lerp(w, 10.0F, rFpRy);
        o[CH_FP_RRZ] = lerp(w, 28.0F, rFpRz);

        o[CH_FP_LX] = lerp(w, -0.44F, lFpX);
        o[CH_FP_LY] = lerp(w, -0.98F, lFpY);
        o[CH_FP_LZ] = lerp(w, -0.68F, lFpZ);
        o[CH_FP_LRX] = lerp(w, -68.0F, lFpRx);
        o[CH_FP_LRY] = lerp(w, -10.0F, lFpRy);
        o[CH_FP_LRZ] = lerp(w, -28.0F, lFpRz);

        o[CH_CAM_PITCH] = -4.2F * launch + lerp(fp, 1.8F, 4.8F) * airPhase + 4.2F * landSquat;
        o[CH_CAM_YAW] = 0.8F * sin(t * 5.0F) * airPhase;
        o[CH_CAM_ROLL] = 1.6F * launch + 1.2F * wobble * airPhase;

        float shock = clamp(pulse(t, 0.12F, 0.08F, 0.30F) * 1.15F + landSquat * 0.70F, 0.0F, 1.15F);
        float wind = clamp(launch * 0.85F + fp * airPhase * 1.15F, 0.0F, 1.15F);
        return new VfxPose(0, 0, 0, 0, 0, 0, 0, 0, 0, shock, wind);
    }

    private static VfxPose lerpVfx(float t, VfxPose a, VfxPose b) {
        return new VfxPose(
                lerp(t, a.arcIntensity(), b.arcIntensity()),
                lerp(t, a.fireRightShoulder(), b.fireRightShoulder()),
                lerp(t, a.fireChest(), b.fireChest()),
                lerp(t, a.fireLeftArm(), b.fireLeftArm()),
                lerp(t, a.fireLegs(), b.fireLegs()),
                lerp(t, a.acidRightArm(), b.acidRightArm()),
                lerp(t, a.acidChest(), b.acidChest()),
                lerp(t, a.acidLeftArm(), b.acidLeftArm()),
                lerp(t, a.vortexIntensity(), b.vortexIntensity()),
                lerp(t, a.shockIntensity(), b.shockIntensity()),
                lerp(t, a.windIntensity(), b.windIntensity()));
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static float wrapDegrees(float deg) {
        float w = deg % 360.0F;
        if (w >= 180.0F) w -= 360.0F;
        if (w < -180.0F) w += 360.0F;
        return w;
    }

    private static float lerp(float t, float a, float b) {
        return a + (b - a) * t;
    }

    private static float smoothstep(float e0, float e1, float x) {
        float u = clamp((x - e0) / (e1 - e0), 0.0F, 1.0F);
        return u * u * (3.0F - 2.0F * u);
    }

    private static float smootherstep(float e0, float e1, float x) {
        float u = clamp((x - e0) / (e1 - e0), 0.0F, 1.0F);
        return u * u * u * (u * (u * 6.0F - 15.0F) + 10.0F);
    }

    private static float pulse(float t, float center, float rise, float fall) {
        if (t <= center - rise || t >= center + fall) {
            return 0.0F;
        }
        if (t <= center) {
            return smootherstep(center - rise, center, t);
        }
        return 1.0F - smootherstep(center, center + fall, t);
    }

    private static float sin(float x) {
        return (float) Math.sin(x);
    }

    private static float cos(float x) {
        return (float) Math.cos(x);
    }

    private static float max3(float a, float b, float c) {
        return Math.max(a, Math.max(b, c));
    }

    private static float hash1(float n) {
        double s = Math.sin(n * 127.1D + 311.7D) * 43758.5453D;
        return (float) (s - Math.floor(s));
    }

    private static float smoothNoise(float x) {
        float i = (float) Math.floor(x);
        float f = x - i;
        float u = f * f * (3.0F - 2.0F * f);
        return lerp(u, hash1(i), hash1(i + 1.0F)) * 2.0F - 1.0F;
    }
}
