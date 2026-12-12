package com.raidpack.ai.trade;

/**
 * Pure fixed-tick kinematic animator for stationary base NPCs (Trader and Fence).
 *
 * <p>Uses decoupled world-space critically damped angular springs for head,
 * shoulders, and pelvis so turns have continuous velocity (no start-stop
 * staircase steps) and eye-line remains locked smoothly onto the player while
 * the body turns underneath. Leg motion during turns is driven continuously by
 * actual angular travel, keeping the boots compact, grounded, and natural on
 * rigid humanoid suit meshes.</p>
 */
public final class BaseNpcPose {
    public static final float LEG_LENGTH = 12.0F;
    private static final float BOOT_HALF_SIZE = 2.0F;
    private static final float DEG = (float) (Math.PI / 180.0D);
    /** Angular turn per full alternating left-right pivot-step cycle. */
    private static final float DEGREES_PER_TURN_CYCLE = 76.0F;

    private static final float[] GREET_TIMES = {0.0F, 0.18F, 0.42F, 0.72F, 1.0F};
    private static final float[] GREET_HEAD_PITCH = {0.0F, 4.5F, 11.0F, -1.0F, 0.0F};
    private static final float[] GREET_ARM_PITCH = {0.0F, -3.5F, -9.5F, -3.5F, 0.0F};
    private static final float[] GREET_ARM_ROLL = {0.0F, 1.8F, 4.0F, 1.5F, 0.0F};
    private static final float[] GREET_TORSO_PITCH = {0.0F, 0.8F, 1.8F, 0.4F, 0.0F};

    private static final float[] OPEN_TIMES = {0.0F, 0.22F, 0.52F, 0.80F, 1.0F};
    private static final float[] OPEN_ARM_PITCH = {0.0F, -9.0F, -18.5F, -10.0F, 0.0F};
    private static final float[] OPEN_ARM_YAW = {0.0F, -3.0F, -7.0F, -3.5F, 0.0F};
    private static final float[] OPEN_ARM_ROLL = {0.0F, 3.0F, 6.8F, 3.5F, 0.0F};
    private static final float[] OPEN_TORSO_PITCH = {0.0F, 1.5F, 3.0F, 1.6F, 0.0F};
    private static final float[] OPEN_HEAD_PITCH = {0.0F, 1.8F, 3.2F, 1.0F, 0.0F};

    private static final float[] DEAL_TIMES = {0.0F, 0.16F, 0.36F, 0.56F, 0.78F, 1.0F};
    private static final float[] DEAL_HEAD_PITCH = {0.0F, 9.0F, 3.0F, 10.5F, 1.5F, 0.0F};
    private static final float[] DEAL_ARM_PITCH = {0.0F, -13.0F, -32.0F, -22.0F, -7.0F, 0.0F};
    private static final float[] DEAL_ARM_YAW = {0.0F, -4.5F, -11.0F, -7.5F, -2.5F, 0.0F};
    private static final float[] DEAL_ARM_ROLL = {0.0F, 2.8F, 6.0F, 4.0F, 1.8F, 0.0F};
    private static final float[] DEAL_TORSO_PITCH = {0.0F, 1.4F, 2.8F, 1.8F, 0.4F, 0.0F};

    private BaseNpcPose() {
    }

    /** Per-tick inputs supplied by the client animator (or a headless test). */
    public record Input(
            BaseNpcBehavior.Role role,
            BaseNpcBehavior.AttentionMode mode,
            BaseNpcBehavior.IdleRoutine routine,
            float homeYaw,
            boolean hasLookTarget,
            float lookYaw,
            float lookPitch,
            float walkSpeed,
            BaseNpcBehavior.Gesture gestureType,
            int gestureSeq,
            boolean fullPosture,
            float entityBodyYaw) {
    }

    /**
     * Final interpolated pose for rendering.
     *
     * <p>{@code angles} layout (18 floats, radians):
     * {@code [0..2]} body, {@code [3..5]} head, {@code [6..8]} rightArm,
     * {@code [9..11]} leftArm, {@code [12..14]} rightLeg, {@code [15..17]} leftLeg.</p>
     */
    public record Frame(
            float bodyYaw,
            float hipShift,
            float hipDrop,
            float armYOffset,
            float rightLegYOffset,
            float leftLegYOffset,
            float[] angles,
            float stationaryWeight) {
    }

    /** Per-entity fixed-tick kinematic state. Updated once per tick, sampled with partialTick. */
    public static final class State {
        private final long seed;
        private boolean initialized;
        private BaseNpcBehavior.Role lastRole = BaseNpcBehavior.Role.TRADER;
        private boolean lastFullPosture = true;

        private float prevTime;
        private float time;
        private float lastValidLookYaw;

        // World-space critically damped angular springs: continuous velocity, zero staircase stops.
        private final AngleSpring worldHeadYaw = new AngleSpring(0.24F);
        private final AngleSpring worldTorsoYaw = new AngleSpring(0.15F);
        private final AngleSpring worldPelvisYaw = new AngleSpring(0.11F);
        private float pelvisGoalYaw;

        // Continuous turn-step phase driven by actual pelvis rotation (no start-stop snaps).
        private float prevTurnPhase;
        private float turnPhase;
        private float turnDirection = 1.0F;
        private final Spring turnWeight = new Spring(0.20F);
        private final Spring turnDirSmooth = new Spring(0.22F);

        // Fallback yaw when fullPosture is false (hub/field NPCs).
        private float prevExternalYaw;
        private float externalYaw;

        // Linear critically damped springs for pitch, stance, and routine blending.
        private final Spring headPitch = new Spring(0.24F);
        private final Spring attention = new Spring(0.16F);
        private final Spring trading = new Spring(0.18F);
        private final Spring stanceSide = new Spring(0.12F);
        private final Spring stationary = new Spring(0.26F);
        private final Spring inspectWeight = new Spring(0.13F);
        private final Spring surveyWeight = new Spring(0.13F);
        private final Spring adjustWeight = new Spring(0.14F);

        private float prevInspectAge;
        private float inspectAge;
        private float prevSurveyAge;
        private float surveyAge;
        private float prevAdjustAge;
        private float adjustAge;
        private BaseNpcBehavior.IdleRoutine activeRoutine = BaseNpcBehavior.IdleRoutine.RELAXED_LEFT;

        // Active one-shot gesture plus brief fade-out tail if interrupted.
        private int lastGestureSeq;
        private BaseNpcBehavior.Gesture gesture = BaseNpcBehavior.Gesture.NONE;
        private float prevGestureAge;
        private float gestureAge;
        private BaseNpcBehavior.Gesture fadingGesture = BaseNpcBehavior.Gesture.NONE;
        private float fadingGestureProgress;
        private float prevFadeWeight;
        private float fadeWeight;

        private float preferredSide;

        public State(long seed) {
            this.seed = seed;
            this.preferredSide = (seed & 1L) == 0L ? 1.0F : -1.0F;
        }

        public void tick(Input input) {
            lastRole = input.role();
            lastFullPosture = input.fullPosture();
            float initialYaw = input.fullPosture() ? input.homeYaw() : input.entityBodyYaw();
            if (!initialized) {
                initialized = true;
                prevTime = time = Math.floorMod(seed, 256);
                float wrapped = BaseNpcAttention.wrapDegrees(initialYaw);
                lastValidLookYaw = wrapped;
                pelvisGoalYaw = wrapped;
                worldHeadYaw.snap(wrapped);
                worldTorsoYaw.snap(wrapped);
                worldPelvisYaw.snap(wrapped);
                prevExternalYaw = externalYaw = BaseNpcAttention.wrapDegrees(input.entityBodyYaw());
                if (input.routine() == BaseNpcBehavior.IdleRoutine.RELAXED_LEFT) {
                    preferredSide = -1.0F;
                } else if (input.routine() == BaseNpcBehavior.IdleRoutine.RELAXED_RIGHT) {
                    preferredSide = 1.0F;
                }
                stanceSide.snap(preferredSide);
                stationary.snap(BaseNpcAttention.clamp(1.0F - input.walkSpeed() * 4.5F, 0.0F, 1.0F));
                turnDirSmooth.snap(1.0F);
                lastGestureSeq = input.gestureSeq();
                activeRoutine = input.routine();
            }

            prevTime = time;
            time += 1.0F;
            prevExternalYaw = externalYaw;
            externalYaw = BaseNpcAttention.wrapDegrees(input.entityBodyYaw());

            // 1. One-shot gestures with smooth interruption fade.
            if (input.gestureSeq() != lastGestureSeq) {
                lastGestureSeq = input.gestureSeq();
                if (gesture != BaseNpcBehavior.Gesture.NONE && gesture.durationTicks > 0
                        && gestureAge < gesture.durationTicks) {
                    fadingGesture = gesture;
                    fadingGestureProgress = BaseNpcAttention.clamp(gestureAge / gesture.durationTicks, 0.0F, 1.0F);
                    prevFadeWeight = fadeWeight = 1.0F;
                }
                gesture = input.gestureType();
                prevGestureAge = 0.0F;
                gestureAge = gesture != BaseNpcBehavior.Gesture.NONE && gesture.durationTicks > 0 ? 1.0F : 0.0F;
            } else {
                prevGestureAge = gestureAge;
                if (gesture != BaseNpcBehavior.Gesture.NONE) {
                    gestureAge = Math.min(gesture.durationTicks, gestureAge + 1.0F);
                }
            }
            prevFadeWeight = fadeWeight;
            if (fadeWeight > 0.0F) {
                fadeWeight = Math.max(0.0F, fadeWeight - 0.20F);
                if (fadeWeight <= 0.0F) {
                    fadingGesture = BaseNpcBehavior.Gesture.NONE;
                }
            }

            // 2. Stationary blend (preserves walking legs/arms on moving field traders).
            float statTarget = BaseNpcAttention.clamp(1.0F - input.walkSpeed() * 4.5F, 0.0F, 1.0F);
            stationary.tick(statTarget);

            // 3. Attention & trading weights.
            float attTarget = switch (input.mode()) {
                case IDLE -> 0.0F;
                case GLANCE -> 0.30F;
                case ENGAGED -> 0.88F;
                case TRADING -> 1.0F;
            };
            attention.tick(attTarget);
            trading.tick(input.mode() == BaseNpcBehavior.AttentionMode.TRADING ? 1.0F : 0.0F);

            // 4. Idle routines (keep outgoing routine age intact while weight decays smoothly).
            boolean busyAllowed = input.fullPosture()
                    && (input.mode() == BaseNpcBehavior.AttentionMode.IDLE
                    || input.mode() == BaseNpcBehavior.AttentionMode.GLANCE);
            if (input.routine() != activeRoutine) {
                activeRoutine = input.routine();
                if (activeRoutine == BaseNpcBehavior.IdleRoutine.INSPECT_GEAR) {
                    prevInspectAge = inspectAge = 0.0F;
                } else if (activeRoutine == BaseNpcBehavior.IdleRoutine.SURVEY_ROOM) {
                    prevSurveyAge = surveyAge = 0.0F;
                } else if (activeRoutine == BaseNpcBehavior.IdleRoutine.ADJUST_POSTURE) {
                    prevAdjustAge = adjustAge = 0.0F;
                }
            }
            prevInspectAge = inspectAge;
            if (inspectWeight.value > 0.001F || activeRoutine == BaseNpcBehavior.IdleRoutine.INSPECT_GEAR) {
                inspectAge += 1.0F;
            }
            prevSurveyAge = surveyAge;
            if (surveyWeight.value > 0.001F || activeRoutine == BaseNpcBehavior.IdleRoutine.SURVEY_ROOM) {
                surveyAge += 1.0F;
            }
            prevAdjustAge = adjustAge;
            if (adjustWeight.value > 0.001F || activeRoutine == BaseNpcBehavior.IdleRoutine.ADJUST_POSTURE) {
                adjustAge += 1.0F;
            }
            if (input.routine() == BaseNpcBehavior.IdleRoutine.RELAXED_LEFT) {
                preferredSide = -1.0F;
            } else if (input.routine() == BaseNpcBehavior.IdleRoutine.RELAXED_RIGHT) {
                preferredSide = 1.0F;
            }
            inspectWeight.tick(busyAllowed && input.routine() == BaseNpcBehavior.IdleRoutine.INSPECT_GEAR ? 1.0F : 0.0F);
            surveyWeight.tick(busyAllowed && input.routine() == BaseNpcBehavior.IdleRoutine.SURVEY_ROOM ? 1.0F : 0.0F);
            adjustWeight.tick(busyAllowed && input.routine() == BaseNpcBehavior.IdleRoutine.ADJUST_POSTURE ? 1.0F : 0.0F);

            // 5. Decoupled world-space lead-follow turning (head -> torso -> pelvis).
            if (input.hasLookTarget()) {
                lastValidLookYaw = BaseNpcAttention.wrapDegrees(input.lookYaw());
            }
            boolean engagedOrTrading = input.mode() == BaseNpcBehavior.AttentionMode.ENGAGED
                    || input.mode() == BaseNpcBehavior.AttentionMode.TRADING;
            float lookYawTarget = input.hasLookTarget() || engagedOrTrading
                    ? lastValidLookYaw
                    : BaseNpcAttention.wrapDegrees(input.homeYaw());
            float desiredFacing = engagedOrTrading
                    ? lookYawTarget
                    : BaseNpcAttention.wrapDegrees(input.homeYaw());

            float prevPelvis = worldPelvisYaw.value;
            if (input.fullPosture()) {
                float errFromGoal = BaseNpcAttention.wrapDegrees(desiredFacing - pelvisGoalYaw);
                float errFromCurrent = BaseNpcAttention.wrapDegrees(desiredFacing - worldPelvisYaw.value);
                boolean activelyTurning = Math.abs(worldPelvisYaw.velocity) > 0.35F
                        || Math.abs(errFromCurrent) > 13.0F;
                if (!engagedOrTrading || activelyTurning || Math.abs(errFromGoal) > 13.0F) {
                    pelvisGoalYaw = desiredFacing;
                }
                worldPelvisYaw.tick(pelvisGoalYaw, input.role() == BaseNpcBehavior.Role.FENCE ? 0.10F : 0.115F);
            } else {
                pelvisGoalYaw = externalYaw;
                worldPelvisYaw.snap(externalYaw);
            }

            // Shoulders smoothly lead the pelvis toward the look direction without over-twisting.
            float torsoTargetRel = BaseNpcAttention.clamp(
                    BaseNpcAttention.wrapDegrees(lookYawTarget - worldPelvisYaw.value) * (engagedOrTrading ? 0.52F : 0.30F),
                    -22.0F, 22.0F);
            float torsoTargetWorld = BaseNpcAttention.wrapDegrees(worldPelvisYaw.value + torsoTargetRel);
            worldTorsoYaw.tick(torsoTargetWorld, input.role() == BaseNpcBehavior.Role.FENCE ? 0.145F : 0.16F);

            // Head glides smoothly toward the look target first so eye-contact clearly leads the body.
            float headTargetRel = BaseNpcAttention.clamp(
                    BaseNpcAttention.wrapDegrees(lookYawTarget - worldPelvisYaw.value), -88.0F, 88.0F);
            float headTargetWorld = BaseNpcAttention.wrapDegrees(worldPelvisYaw.value + headTargetRel);
            worldHeadYaw.tick(headTargetWorld, 0.31F);

            float pitchTarget = input.hasLookTarget()
                    ? BaseNpcAttention.clamp(input.lookPitch(), -26.0F, 30.0F)
                    : 0.0F;
            headPitch.tick(pitchTarget);

            // 6. Continuous angular-travel step phase (zero start-stop waddle).
            prevTurnPhase = turnPhase;
            float pelvisStepDelta = input.fullPosture()
                    ? BaseNpcAttention.wrapDegrees(worldPelvisYaw.value - prevPelvis)
                    : 0.0F;
            float absDelta = Math.abs(pelvisStepDelta);
            if (absDelta > 0.08F) {
                turnPhase += absDelta / DEGREES_PER_TURN_CYCLE;
                if (turnPhase >= 1.0F) {
                    turnPhase -= 1.0F;
                    prevTurnPhase -= 1.0F;
                }
                turnDirection = pelvisStepDelta >= 0.0F ? 1.0F : -1.0F;
            }
            float turnActivity = BaseNpcAttention.clamp((absDelta - 0.18F) / 2.2F, 0.0F, 1.0F);
            turnWeight.tick(turnActivity);
            turnDirSmooth.tick(turnDirection);

            // Only shift idle weight leg while calm (never flip-flop side during active turning).
            if (turnWeight.value < 0.20F) {
                stanceSide.tick(preferredSide);
            } else {
                stanceSide.tick(stanceSide.target);
            }
        }

        public Frame sample(float partialTick) {
            float p = BaseNpcAttention.clamp(partialTick, 0.0F, 1.0F);
            float t = prevTime + (time - prevTime) * p;
            float stat = stationary.sample(p);

            float pelvisYaw = lastFullPosture
                    ? worldPelvisYaw.sample(p)
                    : BaseNpcAttention.wrapDegrees(prevExternalYaw
                    + BaseNpcAttention.wrapDegrees(externalYaw - prevExternalYaw) * p);
            float torsoWorld = worldTorsoYaw.sample(p);
            float headWorld = worldHeadYaw.sample(p);
            float torsoVel = lastFullPosture ? worldTorsoYaw.sampleVelocity(p) : 0.0F;

            float twistDeg = BaseNpcAttention.clamp(
                    BaseNpcAttention.wrapDegrees(torsoWorld - pelvisYaw), -24.0F, 24.0F);
            float headFromPelvisDeg = BaseNpcAttention.clamp(
                    BaseNpcAttention.wrapDegrees(headWorld - pelvisYaw), -64.0F, 64.0F);

            float hPitchDeg = headPitch.sample(p);
            float att = attention.sample(p);
            float trade = trading.sample(p);
            float side = stanceSide.sample(p);
            float tWeight = lastFullPosture ? BaseNpcAttention.clamp(turnWeight.sample(p), 0.0F, 1.0F) : 0.0F;
            float tDir = turnDirSmooth.sample(p);
            float tPhase = prevTurnPhase + (turnPhase - prevTurnPhase) * p;

            float inspect = inspectWeight.sample(p);
            float survey = surveyWeight.sample(p);
            float adjust = adjustWeight.sample(p);
            float iAge = prevInspectAge + (inspectAge - prevInspectAge) * p;
            float sAge = prevSurveyAge + (surveyAge - prevSurveyAge) * p;
            float aAge = prevAdjustAge + (adjustAge - prevAdjustAge) * p;
            boolean fence = lastRole == BaseNpcBehavior.Role.FENCE;

            float[] a = new float[18];

            // --- 1. Breathing with overlapping secondary lag (chest leads, shoulders follow ~0.35s later) ---
            float breathPeriod = fence ? 86.0F : 76.0F;
            float basePhase = (float) (2.0D * Math.PI) * (t / breathPeriod) + (seed & 31L) * 0.37F;
            float chestBreath = (float) Math.pow(0.5F - 0.5F * cos(basePhase), 1.6D);
            float armBreath = (float) Math.pow(0.5F - 0.5F * cos(basePhase - 0.45F), 1.5D);
            float microSway = sin(t * 0.017F + (seed & 63L) * 0.21F) * (1.0F - tWeight * 0.7F);

            // --- 2. Base contrapposto stance (compact, grounded, distinct Trader vs Fence) ---
            float hipShift = -side * (fence ? 0.42F : 0.32F) + microSway * 0.12F;
            float stanceBiasYaw = -side * (fence ? 5.0F : 3.8F) * (1.0F - att * 0.45F) * (1.0F - tWeight);
            float bodyPitchDeg = (fence ? 5.8F : 2.0F) - chestBreath * (fence ? 1.5F : 1.3F);
            float bodyRollDeg = side * (fence ? 2.4F : 1.8F) + microSway * 0.9F
                    + BaseNpcAttention.clamp(torsoVel * 0.22F, -2.2F, 2.2F);
            float bodyYawDeg = BaseNpcAttention.clamp(twistDeg + stanceBiasYaw, -24.0F, 24.0F);

            // Head stays eye-locked in world space while counter-stabilizing breathing.
            float headPitchDeg = hPitchDeg + chestBreath * 0.85F + (fence ? -2.4F : -0.5F);
            float headYawDeg = headFromPelvisDeg;
            float headRollDeg = -side * (fence ? 2.0F : 1.1F) - microSway * 0.5F
                    + (fence ? att * 2.8F * (side >= 0.0F ? 1.0F : -1.0F) : 0.0F);

            // Relaxed asymmetric arms with inertial turn lag so suit weight feels fluid.
            float armTurnYawLag = BaseNpcAttention.clamp(-torsoVel * 0.85F, -6.0F, 6.0F);
            float armTurnPitchLag = BaseNpcAttention.clamp(torsoVel * 0.38F, -3.5F, 3.5F);
            float rArmPitchDeg;
            float rArmYawDeg;
            float rArmRollDeg;
            float lArmPitchDeg;
            float lArmYawDeg;
            float lArmRollDeg;
            if (fence) {
                rArmPitchDeg = lerp(0.5F + 0.5F * side, -11.5F, -16.5F) - armBreath * 1.2F + armTurnPitchLag;
                rArmYawDeg = -9.5F + armTurnYawLag;
                rArmRollDeg = 7.8F + armBreath * 1.3F;
                lArmPitchDeg = lerp(0.5F + 0.5F * side, -13.5F, -8.5F) - armBreath * 1.1F - armTurnPitchLag;
                lArmYawDeg = 7.5F + armTurnYawLag;
                lArmRollDeg = -7.4F - armBreath * 1.3F;
            } else {
                rArmPitchDeg = lerp(0.5F + 0.5F * side, -6.5F, -12.0F) - armBreath * 1.3F + armTurnPitchLag;
                rArmYawDeg = -5.5F + armTurnYawLag;
                rArmRollDeg = 6.2F + armBreath * 1.4F;
                lArmPitchDeg = lerp(0.5F + 0.5F * side, -10.5F, 2.5F) - armBreath * 1.2F - armTurnPitchLag;
                lArmYawDeg = 4.8F + armTurnYawLag;
                lArmRollDeg = -5.8F - armBreath * 1.4F;
            }
            float armYOffset = -armBreath * 0.16F;

            // Compact, natural grounded legs (NO wide A-frame splay, NO stiff forward kicks).
            float loadWeightRight = 0.5F + 0.5F * side;
            float stanceFade = 1.0F - tWeight * 0.65F;
            float rLegPitchDeg = lerp(loadWeightRight, fence ? -4.8F : -3.8F, fence ? 1.8F : 1.2F) * stanceFade;
            float rLegYawDeg = lerp(loadWeightRight, fence ? 7.0F : 5.5F, fence ? 3.2F : 2.4F);
            float rLegRollDeg = lerp(loadWeightRight, fence ? 1.8F : 1.5F, fence ? 0.8F : 0.6F);

            float lLegPitchDeg = lerp(loadWeightRight, fence ? 1.8F : 1.2F, fence ? -4.8F : -3.8F) * stanceFade;
            float lLegYawDeg = lerp(loadWeightRight, fence ? -3.2F : -2.4F, fence ? -7.0F : -5.5F);
            float lLegRollDeg = lerp(loadWeightRight, fence ? -0.8F : -0.6F, fence ? -1.8F : -1.5F);

            // --- 3. Idle routines (blended smoothly, never snapping) ---
            if (inspect > 0.001F) {
                float subtle = sin(iAge * 0.10F);
                if (fence) {
                    bodyPitchDeg += inspect * 3.8F;
                    headPitchDeg += inspect * (18.0F + subtle * 1.8F);
                    headRollDeg += inspect * 3.0F;
                    rArmPitchDeg = lerp(inspect, rArmPitchDeg, -32.0F + subtle * 3.0F);
                    rArmYawDeg = lerp(inspect, rArmYawDeg, -16.5F + subtle * 2.0F);
                    rArmRollDeg = lerp(inspect, rArmRollDeg, 9.0F);
                    lArmPitchDeg = lerp(inspect, lArmPitchDeg, -26.0F - subtle * 1.8F);
                    lArmYawDeg = lerp(inspect, lArmYawDeg, 15.0F);
                    lArmRollDeg = lerp(inspect, lArmRollDeg, -9.0F);
                } else {
                    bodyPitchDeg += inspect * 1.6F;
                    headPitchDeg += inspect * (17.5F + subtle * 1.4F);
                    headYawDeg += inspect * -14.5F;
                    headRollDeg += inspect * 3.5F;
                    lArmPitchDeg = lerp(inspect, lArmPitchDeg, -45.0F + subtle * 2.0F);
                    lArmYawDeg = lerp(inspect, lArmYawDeg, 20.5F);
                    lArmRollDeg = lerp(inspect, lArmRollDeg, -10.0F);
                    rArmPitchDeg = lerp(inspect, rArmPitchDeg, -14.0F);
                    rArmRollDeg = lerp(inspect, rArmRollDeg, 7.5F);
                }
            }

            if (survey > 0.001F) {
                float scan = sin(sAge * 0.040F);
                float nod = sin(sAge * 0.080F);
                headYawDeg += survey * scan * (fence ? 13.0F : 10.5F);
                headRollDeg += survey * scan * (fence ? -2.6F : -1.5F);
                headPitchDeg += survey * nod * 2.2F;
                bodyYawDeg += survey * scan * 3.8F;
            }

            if (adjust > 0.001F) {
                float cycle = BaseNpcAttention.clamp(aAge / 74.0F, 0.0F, 1.0F);
                float env = sin((float) Math.PI * cycle);
                float w = adjust * env * env;
                if (fence) {
                    bodyPitchDeg -= w * 4.4F;
                    headRollDeg += adjust * sin((float) (2.0D * Math.PI) * cycle) * 9.5F * env;
                    headPitchDeg += adjust * (-4.0F * env + 4.5F * sin((float) Math.PI * cycle * 2.0F) * 0.38F);
                    armYOffset -= w * 0.28F;
                    rArmRollDeg += w * 4.0F;
                    lArmRollDeg -= w * 4.0F;
                } else {
                    bodyPitchDeg -= w * 2.5F;
                    armYOffset -= w * 0.44F;
                    rArmPitchDeg = lerp(w, rArmPitchDeg, -18.5F);
                    lArmPitchDeg = lerp(w, lArmPitchDeg, -16.5F);
                    rArmRollDeg += w * 5.2F;
                    lArmRollDeg -= w * 5.2F;
                }
            }

            // --- 4. Attentive & Trading postures ---
            if (att > 0.001F) {
                if (fence) {
                    bodyPitchDeg -= att * 1.2F;
                } else {
                    rArmPitchDeg = lerp(att * 0.40F, rArmPitchDeg, -13.0F);
                    rArmRollDeg = lerp(att * 0.40F, rArmRollDeg, 7.2F);
                }
            }
            if (trade > 0.001F) {
                if (fence) {
                    bodyPitchDeg += trade * 4.4F;
                    rArmPitchDeg = lerp(trade, rArmPitchDeg, -25.0F);
                    rArmYawDeg = lerp(trade, rArmYawDeg, -13.0F);
                    rArmRollDeg = lerp(trade, rArmRollDeg, 9.0F);
                    lArmPitchDeg = lerp(trade, lArmPitchDeg, -19.5F);
                    lArmYawDeg = lerp(trade, lArmYawDeg, 11.0F);
                    lArmRollDeg = lerp(trade, lArmRollDeg, -8.5F);
                } else {
                    bodyPitchDeg += trade * 3.0F;
                    rArmPitchDeg = lerp(trade, rArmPitchDeg, -26.0F);
                    rArmYawDeg = lerp(trade, rArmYawDeg, -9.0F);
                    rArmRollDeg = lerp(trade, rArmRollDeg, 10.2F);
                    lArmPitchDeg = lerp(trade, lArmPitchDeg, -12.0F);
                    lArmRollDeg = lerp(trade, lArmRollDeg, -6.8F);
                }
            }

            // --- 5. One-shot Hermite gestures (+ smooth interruption fade) ---
            float[] gOut = new float[5];
            if (gesture != BaseNpcBehavior.Gesture.NONE && gesture.durationTicks > 0) {
                float gAge = prevGestureAge + (gestureAge - prevGestureAge) * p;
                if (gAge < gesture.durationTicks) {
                    sampleGesture(gesture, gAge / gesture.durationTicks, 1.0F, gOut);
                }
            }
            float fWeight = prevFadeWeight + (fadeWeight - prevFadeWeight) * p;
            if (fWeight > 0.001F && fadingGesture != BaseNpcBehavior.Gesture.NONE) {
                sampleGesture(fadingGesture, fadingGestureProgress, fWeight, gOut);
            }
            headPitchDeg += gOut[0];
            bodyPitchDeg += gOut[1];
            rArmPitchDeg += gOut[2];
            rArmYawDeg += gOut[3];
            rArmRollDeg += gOut[4];

            // --- 6. Continuous, compact grounded micro-stepping while turning ---
            float rightLift = 0.0F;
            float leftLift = 0.0F;
            float stepBob = 0.0F;
            if (tWeight > 0.002F) {
                float wave = sin((float) (2.0D * Math.PI) * tPhase);
                float rightSwing = Math.max(0.0F, wave) * tWeight;
                float leftSwing = Math.max(0.0F, -wave) * tWeight;

                // Subtle vertical clearance only on the stepping foot; support boot stays firmly planted.
                rightLift = (float) Math.pow(rightSwing, 1.35D) * 0.42F;
                leftLift = (float) Math.pow(leftSwing, 1.35D) * 0.42F;

                // Compact, understated hip pitch right under the body (no stiff kicking legs).
                rLegPitchDeg += -wave * 4.5F * tWeight;
                lLegPitchDeg += wave * 4.5F * tWeight;

                // Only the lifted boot turns gently into the turn direction.
                rLegYawDeg += tDir * rightSwing * 4.2F;
                lLegYawDeg += tDir * leftSwing * 4.2F;

                // Subtle weight shift toward the planted boot + soft footfall cushion.
                hipShift += wave * 0.24F * tWeight;
                stepBob = (1.0F - Math.abs(wave)) * 0.16F * tWeight;
            }

            // --- 7. Convert degrees -> radians & align arms with torso twist ---
            float bodyYawRad = bodyYawDeg * DEG;
            a[0] = bodyPitchDeg * DEG;
            a[1] = bodyYawRad;
            a[2] = bodyRollDeg * DEG;

            a[3] = BaseNpcAttention.clamp(headPitchDeg, -34.0F, 40.0F) * DEG;
            a[4] = BaseNpcAttention.clamp(headYawDeg, -70.0F, 70.0F) * DEG;
            a[5] = BaseNpcAttention.clamp(headRollDeg, -16.0F, 16.0F) * DEG;

            a[6] = rArmPitchDeg * DEG;
            a[7] = rArmYawDeg * DEG + bodyYawRad;
            a[8] = rArmRollDeg * DEG + a[2] * 0.40F;

            a[9] = lArmPitchDeg * DEG;
            a[10] = lArmYawDeg * DEG + bodyYawRad;
            a[11] = lArmRollDeg * DEG + a[2] * 0.40F;

            a[12] = rLegPitchDeg * DEG;
            a[13] = rLegYawDeg * DEG;
            a[14] = rLegRollDeg * DEG;

            a[15] = lLegPitchDeg * DEG;
            a[16] = lLegYawDeg * DEG;
            a[17] = lLegRollDeg * DEG;

            // --- 8. Exact boot ground contact (no floor clipping, no floating) ---
            float rightReach = bootReach(a[12], a[14]);
            float leftReach = bootReach(a[15], a[17]);
            float stanceDrop = Math.max(0.0F, LEG_LENGTH - Math.min(rightReach, leftReach));
            float hipDrop = BaseNpcAttention.clamp(stanceDrop * 0.55F + stepBob, 0.0F, 0.90F);
            float rightLegYOffset = (LEG_LENGTH - rightReach) - rightLift;
            float leftLegYOffset = (LEG_LENGTH - leftReach) - leftLift;

            return new Frame(pelvisYaw, hipShift, hipDrop, armYOffset,
                    rightLegYOffset, leftLegYOffset, a, stat);
        }

        /** Visible for tests: current continuous turn-step blend weight (0..1). */
        public float turnActivity() {
            return turnWeight.value;
        }

        /** Visible for tests: current pelvis angular velocity in degrees per tick. */
        public float pelvisVelocity() {
            return worldPelvisYaw.velocity;
        }
    }

    /** Lowest vertical extent of a rigid boot below the hip pivot, in model pixels. */
    public static float bootReach(float pitchRad, float rollRad) {
        float vertical = LEG_LENGTH * cos(pitchRad);
        return vertical * cos(rollRad)
                + BOOT_HALF_SIZE * (Math.abs(sin(rollRad)) + Math.abs(sin(pitchRad) * cos(rollRad)));
    }

    private static void sampleGesture(BaseNpcBehavior.Gesture gesture, float u, float weight, float[] out) {
        float t = BaseNpcAttention.clamp(u, 0.0F, 1.0F);
        switch (gesture) {
            case GREET_NOD -> {
                out[0] += track(t, GREET_TIMES, GREET_HEAD_PITCH) * weight;
                out[1] += track(t, GREET_TIMES, GREET_TORSO_PITCH) * weight;
                out[2] += track(t, GREET_TIMES, GREET_ARM_PITCH) * weight;
                out[4] += track(t, GREET_TIMES, GREET_ARM_ROLL) * weight;
            }
            case TRADE_OPEN -> {
                out[0] += track(t, OPEN_TIMES, OPEN_HEAD_PITCH) * weight;
                out[1] += track(t, OPEN_TIMES, OPEN_TORSO_PITCH) * weight;
                out[2] += track(t, OPEN_TIMES, OPEN_ARM_PITCH) * weight;
                out[3] += track(t, OPEN_TIMES, OPEN_ARM_YAW) * weight;
                out[4] += track(t, OPEN_TIMES, OPEN_ARM_ROLL) * weight;
            }
            case DEAL_COMPLETE -> {
                out[0] += track(t, DEAL_TIMES, DEAL_HEAD_PITCH) * weight;
                out[1] += track(t, DEAL_TIMES, DEAL_TORSO_PITCH) * weight;
                out[2] += track(t, DEAL_TIMES, DEAL_ARM_PITCH) * weight;
                out[3] += track(t, DEAL_TIMES, DEAL_ARM_YAW) * weight;
                out[4] += track(t, DEAL_TIMES, DEAL_ARM_ROLL) * weight;
            }
            default -> {
            }
        }
    }

    /** Monotone cubic Hermite spline: continuous velocity through poses, no key overshoot. */
    private static float track(float t, float[] times, float[] values) {
        if (t <= 0.0F) {
            return values[0];
        }
        if (t >= 1.0F) {
            return values[values.length - 1];
        }
        int i = 0;
        while (i + 1 < times.length - 1 && t > times[i + 1]) {
            i++;
        }
        float duration = times[i + 1] - times[i];
        float u = (t - times[i]) / duration;
        float u2 = u * u;
        float u3 = u2 * u;
        return (2.0F * u3 - 3.0F * u2 + 1.0F) * values[i]
                + (u3 - 2.0F * u2 + u) * duration * tangent(i, times, values)
                + (-2.0F * u3 + 3.0F * u2) * values[i + 1]
                + (u3 - u2) * duration * tangent(i + 1, times, values);
    }

    private static float tangent(int i, float[] times, float[] values) {
        if (i == 0 || i == values.length - 1) {
            return 0.0F;
        }
        float a = (values[i] - values[i - 1]) / (times[i] - times[i - 1]);
        float b = (values[i + 1] - values[i]) / (times[i + 1] - times[i]);
        return a * b <= 0.0F ? 0.0F : 2.0F * a * b / (a + b);
    }

    /** Exact analytical critically damped linear spring per tick; preserves velocity on reversals. */
    private static final class Spring {
        private final float frequency;
        private float value;
        private float velocity;
        private float previous;
        private float previousVelocity;
        private float target;

        private Spring(float frequency) {
            this.frequency = frequency;
        }

        private void snap(float v) {
            value = previous = target = v;
            velocity = previousVelocity = 0.0F;
        }

        private void tick(float nextTarget) {
            previous = value;
            previousVelocity = velocity;
            target = nextTarget;
            float displacement = value - target;
            float impulse = velocity + frequency * displacement;
            float decay = (float) Math.exp(-frequency);
            value = target + (displacement + impulse) * decay;
            velocity = (velocity - frequency * impulse) * decay;
        }

        private float sample(float t) {
            float displacement = previous - target;
            float impulse = previousVelocity + frequency * displacement;
            return target + (displacement + impulse * t) * (float) Math.exp(-frequency * t);
        }
    }

    /**
     * Exact analytical critically damped angular spring in degrees.
     * Always takes the shortest wrapped path across +/-180 and maintains
     * C1-continuous position and angular velocity across every tick boundary.
     */
    private static final class AngleSpring {
        private float frequency;
        private float value;
        private float velocity;
        private float previous;
        private float previousVelocity;
        private float resolvedTarget;

        private AngleSpring(float defaultFrequency) {
            this.frequency = defaultFrequency;
        }

        private void snap(float angleDeg) {
            float w = BaseNpcAttention.wrapDegrees(angleDeg);
            value = previous = resolvedTarget = w;
            velocity = previousVelocity = 0.0F;
        }

        private void tick(float targetDeg, float freq) {
            this.frequency = freq;
            previous = value;
            previousVelocity = velocity;
            float delta = BaseNpcAttention.wrapDegrees(targetDeg - value);
            resolvedTarget = value + delta;
            float displacement = -delta;
            float impulse = velocity + freq * displacement;
            float decay = (float) Math.exp(-freq);
            value = BaseNpcAttention.wrapDegrees(resolvedTarget + (displacement + impulse) * decay);
            velocity = (velocity - freq * impulse) * decay;
        }

        private float sample(float t) {
            float displacement = previous - resolvedTarget;
            float impulse = previousVelocity + frequency * displacement;
            float unwrapped = resolvedTarget + (displacement + impulse * t) * (float) Math.exp(-frequency * t);
            return BaseNpcAttention.wrapDegrees(unwrapped);
        }

        private float sampleVelocity(float t) {
            float displacement = previous - resolvedTarget;
            float impulse = previousVelocity + frequency * displacement;
            return (previousVelocity - frequency * impulse * t) * (float) Math.exp(-frequency * t);
        }
    }

    private static float lerp(float t, float a, float b) {
        return a + (b - a) * t;
    }

    private static float sin(float a) {
        return (float) Math.sin(a);
    }

    private static float cos(float a) {
        return (float) Math.cos(a);
    }
}
