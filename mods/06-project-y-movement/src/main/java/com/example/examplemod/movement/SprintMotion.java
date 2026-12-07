package com.example.examplemod.movement;

/**
 * Pure kinematic model and critically damped tick state for player sprinting,
 * shared between first-person hands and third-person body/arms.
 *
 * <p>All state advances strictly once per client tick inside {@link State#tick}
 * and is sampled analytically via {@link State#sample(float)} so frame-rate
 * changes and single-player pauses never alter timing or overshoot.</p>
 */
public final class SprintMotion {
    private static final float PI = (float) Math.PI;
    public static final float FIRST_PERSON_CYCLE_SCALE = 0.53F;
    private static final float THIRD_PERSON_CYCLE_SCALE = 0.6662F;

    private SprintMotion() {
    }

    /** Sampled sprint envelope and inertial lags for one render frame. */
    public record Frame(
            float sprint,
            float gait,
            float ground,
            float mainItem,
            float offItem,
            float yawLag,
            float pitchLag
    ) {
    }

    /** Camera-space offset (blocks) and Euler rotations (degrees, Y -> X -> Z). */
    public record HandPose(float x, float y, float z, float pitch, float yaw, float roll) {
        public static final HandPose ZERO = new HandPose(0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F);
    }

    /** Model-space Euler rotations (radians) for one arm. */
    public record ArmPose(float pitch, float yaw, float roll) {
    }

    /** Complete third-person sprint pose offsets/targets. */
    public record BodyPose(
            float bodyPosY,
            float bodyPitch,
            float bodyYaw,
            float bodyRoll,
            float headPitchOffset,
            float headYawOffset,
            float rightLegPitch,
            float rightLegRoll,
            float leftLegPitch,
            float leftLegRoll,
            ArmPose rightArm,
            ArmPose leftArm
    ) {
    }

    /** Fixed-tick spring state per player; survives camera switches. */
    public static final class State {
        private final Spring sprint = new Spring(0.42F);
        private final Spring gait = new Spring(0.46F);
        private final Spring ground = new Spring(0.45F);
        private final Spring mainItem = new Spring(0.50F);
        private final Spring offItem = new Spring(0.50F);
        private final Spring yawLag = new Spring(0.45F);
        private final Spring pitchLag = new Spring(0.45F);

        public void reset() {
            sprint.reset(0.0F);
            gait.reset(0.0F);
            ground.reset(1.0F);
            mainItem.reset(0.0F);
            offItem.reset(0.0F);
            yawLag.reset(0.0F);
            pitchLag.reset(0.0F);
        }

        public void tick(boolean sprinting, float walkSpeed, boolean grounded,
                         boolean hasMainItem, boolean hasOffItem,
                         float yawDelta, float pitchDelta) {
            sprint.tick(sprinting ? 1.0F : 0.0F);
            gait.tick(clamp(walkSpeed * 2.2F, 0.0F, 1.0F));
            ground.tick(grounded ? 1.0F : 0.0F);
            mainItem.tick(hasMainItem ? 1.0F : 0.0F);
            offItem.tick(hasOffItem ? 1.0F : 0.0F);
            yawLag.tick(clamp(yawDelta, -12.0F, 12.0F));
            pitchLag.tick(clamp(pitchDelta, -10.0F, 10.0F));
        }

        public Frame sample(float partial) {
            float t = clamp(partial, 0.0F, 1.0F);
            return new Frame(
                    clamp(sprint.sample(t), 0.0F, 1.0F),
                    clamp(gait.sample(t), 0.0F, 1.0F),
                    clamp(ground.sample(t), 0.0F, 1.0F),
                    clamp(mainItem.sample(t), 0.0F, 1.0F),
                    clamp(offItem.sample(t), 0.0F, 1.0F),
                    clamp(yawLag.sample(t), -12.0F, 12.0F),
                    clamp(pitchLag.sample(t), -10.0F, 10.0F));
        }
    }

    /**
     * First-person hand transform delta around the vanilla pivot.
     *
     * <p>Returns {@link HandPose#ZERO} when {@code frame.sprint() == 0} so the
     * vanilla idle hand/item poses transition in and out without any seam.</p>
     */
    public static HandPose firstPersonHand(Frame frame, float walkPosition,
                                           boolean rightSide, boolean isMainHand,
                                           float itemWeight) {
        float sprint = clamp(frame.sprint(), 0.0F, 1.0F);
        if (sprint <= 0.0001F) {
            return HandPose.ZERO;
        }
        float side = rightSide ? 1.0F : -1.0F;
        float item = clamp(itemWeight, 0.0F, 1.0F);
        float stride = sprint * frame.gait();
        float phase = walkPosition * FIRST_PERSON_CYCLE_SCALE + (isMainHand ? 0.0F : PI);
        float pump = (float) Math.cos(phase);
        float swing = (float) Math.sin(phase);
        float doubleStep = (float) Math.cos(phase * 2.0F);
        float bounce = doubleStep * stride * frame.ground();

        float yawInertia = frame.yawLag() * sprint;
        float pitchInertia = frame.pitchLag() * sprint;

        // Empty-handed running arm: balanced between center and outer screen edge,
        // close to camera, sweeping forward/upward on drive without rising too high, dropping on backswing.
        float emptyX = side * (0.07F * sprint - 0.10F * pump * stride) - yawInertia * 0.0014F;
        float emptyY = (0.14F * sprint + 0.115F * pump * stride + 0.012F * bounce) - pitchInertia * 0.0010F;
        float emptyZ = 0.52F * sprint - 0.11F * pump * stride;
        float emptyPitch = -17.0F * sprint + 5.0F * pump * stride + pitchInertia * 0.16F;
        float emptyYaw = side * (26.0F * sprint + 14.0F * pump * stride) - yawInertia * 0.20F;
        float emptyRoll = side * (11.0F * sprint - 8.0F * pump * stride);

        // Item-carrying arm: lowered slightly and tucked inward so item stays readable, restrained pump.
        float carryX = -side * (0.085F * sprint - 0.014F * pump * stride) - yawInertia * 0.0014F;
        float carryY = (-0.075F * sprint + 0.016F * bounce + 0.014F * pump * stride) - pitchInertia * 0.0010F;
        float carryZ = 0.060F * sprint - 0.020F * pump * stride;
        float carryPitch = -14.0F * sprint + 4.5F * pump * stride + pitchInertia * 0.15F;
        float carryYaw = side * (24.0F * sprint + 4.0F * pump * stride) - yawInertia * 0.18F;
        float carryRoll = side * (11.0F * sprint + 4.5F * swing * stride);

        return new HandPose(
                lerp(item, emptyX, carryX),
                lerp(item, emptyY, carryY),
                lerp(item, emptyZ, carryZ),
                lerp(item, emptyPitch, carryPitch),
                lerp(item, emptyYaw, carryYaw),
                lerp(item, emptyRoll, carryRoll));
    }

    /**
     * Third-person full-body sprint pose. Arms adapt smoothly to whether each
     * hand holds a non-weapon item or is free.
     */
    public static BodyPose thirdPersonBody(Frame frame, float walkPosition, boolean rightHanded) {
        float sprint = clamp(frame.sprint(), 0.0F, 1.0F);
        float gait = clamp(frame.gait(), 0.0F, 1.0F);
        float ground = clamp(frame.ground(), 0.0F, 1.0F);
        float stride = sprint * gait;
        float phase = walkPosition * THIRD_PERSON_CYCLE_SCALE;
        float cos = (float) Math.cos(phase);
        float doubleCos = (float) Math.cos(phase * 2.0F);

        float bodyPitch = 0.18F * sprint * (0.35F + 0.65F * gait);
        float bodyYaw = 0.08F * cos * stride;
        float bodyRoll = -0.025F * cos * stride;
        float bodyPosY = (0.024F * doubleCos * ground - 0.014F) * stride;

        float headPitchOffset = -bodyPitch * 0.72F;
        float headYawOffset = -0.06F * cos * stride;

        // Airborne sprint legs settle softly into a mid-stride tuck instead of windmilling.
        float legStrideAmp = 1.15F * gait * (0.35F + 0.65F * ground);
        float legCenter = -0.18F * (0.35F + 0.65F * gait) * 0.85F + 0.06F;
        float rightLegPitch = legCenter + cos * legStrideAmp;
        float leftLegPitch = legCenter - cos * legStrideAmp;
        float rightLegRoll = 0.03F;
        float leftLegRoll = -0.03F;

        float rightItemWeight = rightHanded ? frame.mainItem() : frame.offItem();
        float leftItemWeight = rightHanded ? frame.offItem() : frame.mainItem();

        ArmPose rightArm = armPose(1.0F, cos, gait, rightItemWeight);
        ArmPose leftArm = armPose(-1.0F, -cos, gait, leftItemWeight);

        return new BodyPose(
                bodyPosY,
                bodyPitch,
                bodyYaw,
                bodyRoll,
                headPitchOffset,
                headYawOffset,
                rightLegPitch,
                rightLegRoll,
                leftLegPitch,
                leftLegRoll,
                rightArm,
                leftArm);
    }

    private static ArmPose armPose(float side, float swing, float gait, float itemWeight) {
        // Empty running arm: forward-biased athletic pump with outward elbow clearance.
        float emptyPitch = -0.38F - swing * 0.86F * gait;
        float emptyYaw = side * (-0.18F - 0.13F * swing * gait);
        float emptyRoll = side * (0.14F + 0.05F * Math.max(0.0F, swing) * gait);

        // Carrying arm: tucked forward and inward to stabilize the carried item.
        float carryPitch = -0.78F - swing * 0.24F * gait;
        float carryYaw = side * (-0.28F - 0.05F * swing * gait);
        float carryRoll = side * (0.18F + 0.04F * swing * gait);

        return new ArmPose(
                lerp(itemWeight, emptyPitch, carryPitch),
                lerp(itemWeight, emptyYaw, carryYaw),
                lerp(itemWeight, emptyRoll, carryRoll));
    }

    /** Exact critically damped spring per tick; reversals retain velocity without snapping. */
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

        private void reset(float initial) {
            value = initial;
            previous = initial;
            target = initial;
            velocity = 0.0F;
            previousVelocity = 0.0F;
        }

        private void tick(float nextTarget) {
            previous = value;
            previousVelocity = velocity;
            target = nextTarget;
            float displacement = value - nextTarget;
            float impulse = velocity + frequency * displacement;
            float decay = (float) Math.exp(-frequency);
            value = nextTarget + (displacement + impulse) * decay;
            velocity = (velocity - frequency * impulse) * decay;
        }

        private float sample(float t) {
            float displacement = previous - target;
            float impulse = previousVelocity + frequency * displacement;
            return target + (displacement + impulse * t) * (float) Math.exp(-frequency * t);
        }
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float lerp(float t, float a, float b) {
        return a + (b - a) * t;
    }
}
