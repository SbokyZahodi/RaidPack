package com.example.examplemod.movement;

/** Offline timing, continuity and kinematic checks; never creates a client or world. */
public final class SprintMotionTest {
    public static void main(String[] args) {
        transitions();
        firstPersonPoses();
        thirdPersonPoses();
        itemSwapAndAirborne();
        System.out.println("Sprint motion: damped transitions, velocity continuity, mirroring, item-carry separation, bounded camera lag and third-person kinematics passed; no game started.");
    }

    private static void transitions() {
        var state = new SprintMotion.State();
        var idle = state.sample(0.5F);
        require(idle.sprint() == 0.0F, "initial sprint weight must be zero");
        require(SprintMotion.firstPersonHand(idle, 0.0F, true, true, 0.0F)
                .equals(SprintMotion.HandPose.ZERO), "idle hand pose must be exact zero");

        float previous = 0.0F;
        for (int tick = 0; tick < 25; tick++) {
            state.tick(true, 0.45F, true, false, false, 0.0F, 0.0F);
            require(close(state.sample(0.0F).sprint(), previous, 0.00001F),
                    "tick boundary interpolation must retain previous sprint weight");
            float current = state.sample(1.0F).sprint();
            require(current >= previous && current - previous < 0.16F,
                    "sprint entry must ramp progressively without a one-tick jump");
            previous = current;
        }
        require(previous > 0.99F, "sprint blend must reach full weight");

        float lastVelocity = (state.sample(1.0F).sprint() - state.sample(0.999F).sprint()) * 1000.0F;
        for (int tick = 0; tick < 60; tick++) {
            boolean tap = tick < 24 && tick % 4 < 2;
            state.tick(tap, 0.45F, true, false, false, 15.0F, -15.0F);
            float velocity = (state.sample(0.001F).sprint() - state.sample(0.0F).sprint()) * 1000.0F;
            require(Math.abs(velocity - lastVelocity) < 0.003F,
                    "rapid sprint reversals must retain velocity across tick boundaries");
            float current = state.sample(1.0F).sprint();
            require(close(state.sample(0.0F).sprint(), previous, 0.00001F),
                    "reversal must keep continuous position");
            require(current >= 0.0F && current <= 1.0F && Math.abs(current - previous) < 0.16F,
                    "rapid sprint taps must stay bounded");
            previous = current;
            lastVelocity = (state.sample(1.0F).sprint() - state.sample(0.999F).sprint()) * 1000.0F;
        }
        require(previous < 0.001F, "sprint blend must smoothly decay back to zero");
    }

    private static void firstPersonPoses() {
        var frame = new SprintMotion.Frame(1.0F, 1.0F, 1.0F, 0.0F, 0.0F, 0.0F, 0.0F);
        for (int step = 0; step <= 200; step++) {
            float walk = step / 20.0F;
            for (float itemWeight : new float[]{0.0F, 0.5F, 1.0F}) {
                var right = SprintMotion.firstPersonHand(frame, walk, true, true, itemWeight);
                var left = SprintMotion.firstPersonHand(frame, walk, false, true, itemWeight);
                require(finite(right) && finite(left), "first-person pose must stay finite");
                require(close(right.x(), -left.x(), 0.00001F), "left hand must mirror X");
                require(close(right.y(), left.y(), 0.00001F), "left hand must preserve Y");
                require(close(right.z(), left.z(), 0.00001F), "left hand must preserve Z");
                require(close(right.pitch(), left.pitch(), 0.00001F), "left hand must preserve pitch");
                require(close(right.yaw(), -left.yaw(), 0.00001F), "left hand must mirror yaw");
                require(close(right.roll(), -left.roll(), 0.00001F), "left hand must mirror roll");
                require(right.z() < 0.72F && right.y() > -0.25F && right.y() < 0.45F,
                        "first-person hand offsets must stay bounded in front of the camera");
            }
        }

        // Empty main & offhand must pump in counter-phase.
        var mainZero = SprintMotion.firstPersonHand(frame, 0.0F, true, true, 0.0F);
        var offZero = SprintMotion.firstPersonHand(frame, 0.0F, false, false, 0.0F);
        require(mainZero.y() > offZero.y() + 0.20F,
                "main and off empty hands must alternate vertically in counter-phase");

        // Item carry pose must sit lower and farther forward than peripheral empty running arm.
        var emptyAvg = SprintMotion.firstPersonHand(frame,
                (float) (Math.PI / 2.0 / SprintMotion.FIRST_PERSON_CYCLE_SCALE), true, true, 0.0F);
        var carryAvg = SprintMotion.firstPersonHand(frame,
                (float) (Math.PI / 2.0 / SprintMotion.FIRST_PERSON_CYCLE_SCALE), true, true, 1.0F);
        require(carryAvg.y() < emptyAvg.y() - 0.15F && carryAvg.x() < emptyAvg.x() - 0.10F,
                "carried item must tuck inward and lower compared to empty arm");

        // Bounded camera lag even on extreme mouse turns.
        var extreme = new SprintMotion.Frame(1.0F, 1.0F, 1.0F, 1.0F, 0.0F, 12.0F, -10.0F);
        var clipped = new SprintMotion.Frame(1.0F, 1.0F, 1.0F, 1.0F, 0.0F, 12.0F, -10.0F);
        var state = new SprintMotion.State();
        for (int i = 0; i < 40; i++) {
            state.tick(true, 0.5F, true, true, false, 500.0F, -500.0F);
        }
        var sampled = state.sample(1.0F);
        require(Math.abs(sampled.yawLag()) <= 12.0001F && Math.abs(sampled.pitchLag()) <= 10.0001F,
                "turn lag must remain strictly bounded");
        require(SprintMotion.firstPersonHand(extreme, 0.0F, true, true, 1.0F)
                .equals(SprintMotion.firstPersonHand(clipped, 0.0F, true, true, 1.0F)),
                "bounded lag produces deterministic hand output");
    }

    private static void thirdPersonPoses() {
        var emptyFrame = new SprintMotion.Frame(1.0F, 1.0F, 1.0F, 0.0F, 0.0F, 0.0F, 0.0F);
        var body = SprintMotion.thirdPersonBody(emptyFrame, 0.0F, true);
        require(body.bodyPitch() > 0.12F && body.headPitchOffset() < -0.08F,
                "torso must lean forward while head stabilizes toward the horizon");
        require(body.rightArm().pitch() < body.leftArm().pitch() - 0.8F,
                "at cos=1, right arm must swing forward while left arm swings back");
        require(body.rightLegPitch() > body.leftLegPitch() + 1.0F,
                "at cos=1, right leg must oppose right arm in phase");

        // Item in main hand tightens main arm carry swing while keeping free arm pumping.
        var mainItemFrame = new SprintMotion.Frame(1.0F, 1.0F, 1.0F, 1.0F, 0.0F, 0.0F, 0.0F);
        float maxCarriedBackswing = Float.NEGATIVE_INFINITY;
        float maxFreeBackswing = Float.NEGATIVE_INFINITY;
        for (int step = 0; step < 200; step++) {
            var p = SprintMotion.thirdPersonBody(mainItemFrame, step / 20.0F, true);
            maxCarriedBackswing = Math.max(maxCarriedBackswing, p.rightArm().pitch());
            maxFreeBackswing = Math.max(maxFreeBackswing, p.leftArm().pitch());
        }
        require(maxCarriedBackswing < -0.45F && maxFreeBackswing > 0.30F,
                "carried item arm stays tucked forward while free arm swings back naturally");

        // Left-handed player mirrors item-carrying arm to leftArm at the matching gait phase.
        float halfStride = (float) (Math.PI / 0.6662);
        var leftHanded = SprintMotion.thirdPersonBody(mainItemFrame, halfStride, false);
        var rightHanded = SprintMotion.thirdPersonBody(mainItemFrame, 0.0F, true);
        require(close(leftHanded.leftArm().pitch(), rightHanded.rightArm().pitch(), 0.0001F)
                && close(leftHanded.leftArm().yaw(), -rightHanded.rightArm().yaw(), 0.0001F)
                && close(leftHanded.leftArm().roll(), -rightHanded.rightArm().roll(), 0.0001F),
                "left-handed main item carry must mirror right-handed carry");
    }

    private static void itemSwapAndAirborne() {
        var state = new SprintMotion.State();
        for (int i = 0; i < 20; i++) {
            state.tick(true, 0.5F, true, false, false, 0.0F, 0.0F);
        }
        float prevItem = state.sample(1.0F).mainItem();
        for (int i = 0; i < 15; i++) {
            state.tick(true, 0.5F, false, true, false, 0.0F, 0.0F);
            float currItem = state.sample(1.0F).mainItem();
            require(currItem >= prevItem && currItem - prevItem < 0.25F,
                    "picking up an item mid-sprint must transition smoothly");
            prevItem = currItem;
        }
        require(prevItem > 0.95F, "item carry weight reaches 1");
        require(state.sample(1.0F).ground() < 0.05F, "airborne damping settles ground bounce");
    }

    private static boolean finite(SprintMotion.HandPose p) {
        return Float.isFinite(p.x()) && Float.isFinite(p.y()) && Float.isFinite(p.z())
                && Float.isFinite(p.pitch()) && Float.isFinite(p.yaw()) && Float.isFinite(p.roll());
    }

    private static boolean close(float a, float b, float epsilon) {
        return Math.abs(a - b) <= epsilon;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
