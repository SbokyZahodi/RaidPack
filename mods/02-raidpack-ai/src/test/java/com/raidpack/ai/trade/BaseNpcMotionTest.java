package com.raidpack.ai.trade;

import java.util.List;

/** Headless verification of Trader and Fence gaze attention, continuous smooth turning, and grounded legs. */
public final class BaseNpcMotionTest {
    public static void main(String[] args) {
        testGazeAttentionAndHysteresis();
        testContinuousSmoothTurnWithoutStaircaseStops();
        testAngleWrapAcross180();
        testCompactGroundedLegsAndSubtleLift();
        testGestureLifecycleAndSmoothInterrupt();
        testTraderAndFenceDistinctSilhouettes();
        testIdleRoutinesAndWalkingBlendOut();
        testCloseColumnHoldsPriorFacing();
        System.out.println("BaseNpcMotionTest passed.");
    }

    private static void testGazeAttentionAndHysteresis() {
        double directDot = BaseNpcAttention.gazeDot(0, 1.62, 6, 0, 0, -1, 0, 1.62, 0);
        check(directDot > 0.99D, "direct gaze dot should be ~1.0, got " + directDot);

        var cDirect = new BaseNpcAttention.Candidate(7, 6.0D, directDot, true, false);
        var d1 = BaseNpcAttention.evaluate(List.of(cDirect), -1, BaseNpcBehavior.AttentionMode.IDLE, 0, true);
        check(d1.mode() == BaseNpcBehavior.AttentionMode.ENGAGED, "direct gaze must engage");
        check(d1.playerId() == 7, "engaged player id");
        check(d1.greet(), "fresh contact should trigger greeting nod");

        double awayDot = BaseNpcAttention.gazeDot(0, 1.62, 6, 1, 0, 0, 0, 1.62, 0);
        check(Math.abs(awayDot) < 0.05D, "perpendicular gaze dot should be ~0, got " + awayDot);
        var cAway = new BaseNpcAttention.Candidate(7, 6.0D, awayDot, true, false);
        var dGlance = BaseNpcAttention.evaluate(List.of(cAway), -1, BaseNpcBehavior.AttentionMode.IDLE, 0, true);
        check(dGlance.mode() == BaseNpcBehavior.AttentionMode.GLANCE, "passerby looking away should only glance");
        check(!dGlance.greet(), "passerby glance should not greet");

        var dLinger = BaseNpcAttention.evaluate(List.of(cAway), 7, BaseNpcBehavior.AttentionMode.ENGAGED, 10, true);
        check(dLinger.mode() == BaseNpcBehavior.AttentionMode.ENGAGED, "linger holds engaged");
        check(dLinger.nextLingerTicks() == 9, "linger decrements by 1");
        var dAfterLinger = BaseNpcAttention.evaluate(List.of(cAway), 7, BaseNpcBehavior.AttentionMode.ENGAGED, 0, true);
        check(dAfterLinger.mode() == BaseNpcBehavior.AttentionMode.GLANCE, "after linger drops to glance");

        var cTrading = new BaseNpcAttention.Candidate(3, 4.0D, 0.9D, true, true);
        var dTrade = BaseNpcAttention.evaluate(List.of(cDirect, cTrading), 7,
                BaseNpcBehavior.AttentionMode.ENGAGED, 20, true);
        check(dTrade.mode() == BaseNpcBehavior.AttentionMode.TRADING && dTrade.playerId() == 3,
                "trading player takes priority");
    }

    private static void testContinuousSmoothTurnWithoutStaircaseStops() {
        var state = new BaseNpcPose.State(12345L);
        var idle = new BaseNpcPose.Input(
                BaseNpcBehavior.Role.TRADER, BaseNpcBehavior.AttentionMode.IDLE,
                BaseNpcBehavior.IdleRoutine.RELAXED_LEFT, 0.0F, true, 0.0F, 0.0F, 0.0F,
                BaseNpcBehavior.Gesture.NONE, 0, true, 0.0F);
        for (int i = 0; i < 10; i++) {
            state.tick(idle);
        }

        // Player appears 110 degrees to the right and looks at the trader.
        var engaged = new BaseNpcPose.Input(
                BaseNpcBehavior.Role.TRADER, BaseNpcBehavior.AttentionMode.ENGAGED,
                BaseNpcBehavior.IdleRoutine.RELAXED_LEFT, 0.0F, true, 110.0F, -4.0F, 0.0F,
                BaseNpcBehavior.Gesture.NONE, 0, true, 0.0F);

        boolean headLedPelvis = false;
        boolean sawTurnActivity = false;
        float prevBodyYaw = state.sample(1.0F).bodyYaw();
        float prevStepDelta = 0.0F;
        for (int t = 0; t < 60; t++) {
            state.tick(engaged);
            if (state.turnActivity() > 0.35F) {
                sawTurnActivity = true;
            }
            BaseNpcPose.Frame f0 = state.sample(0.0F);
            BaseNpcPose.Frame fMid = state.sample(0.5F);
            BaseNpcPose.Frame f1 = state.sample(1.0F);
            checkFinite(fMid);
            float seamJump = Math.abs(BaseNpcAttention.wrapDegrees(f0.bodyYaw() - prevBodyYaw));
            check(seamJump < 0.05F, "tick seam continuity broken: jump=" + seamJump);
            float tickDelta = BaseNpcAttention.wrapDegrees(f1.bodyYaw() - f0.bodyYaw());
            // Smooth acceleration: no abrupt velocity spike or mid-turn stop-and-go staircase.
            check(Math.abs(tickDelta) < 7.5F, "pelvis turn too abrupt in one tick: " + tickDelta);
            if (t >= 3 && t <= 22) {
                check(tickDelta > 0.5F, "pelvis stalled mid-turn (staircase stop) at tick " + t + ": delta=" + tickDelta);
                check(Math.abs(tickDelta - prevStepDelta) < 2.2F,
                        "pelvis acceleration too jerky at tick " + t + ": " + prevStepDelta + " -> " + tickDelta);
            }
            if (t == 3) {
                float headWorldOffset = f1.angles()[4] * (float) (180.0D / Math.PI);
                if (headWorldOffset > 12.0F) {
                    headLedPelvis = true;
                }
            }
            prevBodyYaw = f1.bodyYaw();
            prevStepDelta = tickDelta;
        }
        check(sawTurnActivity, "110 degree turn must engage continuous turn-stepping");
        check(headLedPelvis, "head must lead pelvis smoothly into the turn");
        float finalYaw = state.sample(1.0F).bodyYaw();
        check(Math.abs(BaseNpcAttention.wrapDegrees(110.0F - finalYaw)) <= 4.0F,
                "trader should finish facing player smoothly, finalYaw=" + finalYaw);
    }

    private static void testAngleWrapAcross180() {
        var state = new BaseNpcPose.State(77L);
        var start = new BaseNpcPose.Input(
                BaseNpcBehavior.Role.FENCE, BaseNpcBehavior.AttentionMode.ENGAGED,
                BaseNpcBehavior.IdleRoutine.RELAXED_RIGHT, 170.0F, true, 170.0F, 0.0F, 0.0F,
                BaseNpcBehavior.Gesture.NONE, 0, true, 170.0F);
        for (int i = 0; i < 6; i++) {
            state.tick(start);
        }
        var across = new BaseNpcPose.Input(
                BaseNpcBehavior.Role.FENCE, BaseNpcBehavior.AttentionMode.ENGAGED,
                BaseNpcBehavior.IdleRoutine.RELAXED_RIGHT, 170.0F, true, -160.0F, 0.0F, 0.0F,
                BaseNpcBehavior.Gesture.NONE, 0, true, 170.0F);
        float prev = state.sample(1.0F).bodyYaw();
        for (int t = 0; t < 35; t++) {
            state.tick(across);
            for (float p : new float[]{0.0F, 0.25F, 0.5F, 0.75F, 1.0F}) {
                float cur = state.sample(p).bodyYaw();
                float step = Math.abs(BaseNpcAttention.wrapDegrees(cur - prev));
                check(step < 5.0F, "angle wrap spike across +/-180: step=" + step);
                check(Math.abs(cur) > 130.0F, "wrapped the long way through 0 deg: cur=" + cur);
                prev = cur;
            }
        }
    }

    private static void testCompactGroundedLegsAndSubtleLift() {
        var state = new BaseNpcPose.State(999L);
        var stand = new BaseNpcPose.Input(
                BaseNpcBehavior.Role.TRADER, BaseNpcBehavior.AttentionMode.IDLE,
                BaseNpcBehavior.IdleRoutine.RELAXED_LEFT, 0.0F, true, 0.0F, 0.0F, 0.0F,
                BaseNpcBehavior.Gesture.NONE, 0, true, 0.0F);
        for (int i = 0; i < 15; i++) {
            state.tick(stand);
        }
        BaseNpcPose.Frame still = state.sample(0.5F);
        float rBottom = BaseNpcPose.LEG_LENGTH + still.rightLegYOffset()
                + BaseNpcPose.bootReach(still.angles()[12], still.angles()[14]);
        float lBottom = BaseNpcPose.LEG_LENGTH + still.leftLegYOffset()
                + BaseNpcPose.bootReach(still.angles()[15], still.angles()[17]);
        check(Math.abs(rBottom - 24.0F) < 0.01F, "right boot not flush with ground: " + rBottom);
        check(Math.abs(lBottom - 24.0F) < 0.01F, "left boot not flush with ground: " + lBottom);
        // Legs must stay compact (no wide A-frame splay).
        check(Math.abs(still.angles()[14]) < 0.04F && Math.abs(still.angles()[17]) < 0.04F,
                "legs splayed too wide in stance");

        var turn = new BaseNpcPose.Input(
                BaseNpcBehavior.Role.TRADER, BaseNpcBehavior.AttentionMode.ENGAGED,
                BaseNpcBehavior.IdleRoutine.RELAXED_LEFT, 0.0F, true, 90.0F, 0.0F, 0.0F,
                BaseNpcBehavior.Gesture.NONE, 0, true, 0.0F);
        float minBootY = 24.0F;
        for (int t = 0; t < 30; t++) {
            state.tick(turn);
            BaseNpcPose.Frame f = state.sample(0.5F);
            float rb = BaseNpcPose.LEG_LENGTH + f.rightLegYOffset()
                    + BaseNpcPose.bootReach(f.angles()[12], f.angles()[14]);
            float lb = BaseNpcPose.LEG_LENGTH + f.leftLegYOffset()
                    + BaseNpcPose.bootReach(f.angles()[15], f.angles()[17]);
            check(rb <= 24.02F && lb <= 24.02F, "boot clipped below ground: rb=" + rb + " lb=" + lb);
            // At least one boot stays firmly planted while the other lifts subtly.
            check(Math.max(rb, lb) >= 23.98F, "both boots floated simultaneously: rb=" + rb + " lb=" + lb);
            // Compact natural pitch/roll during turn (no wooden pendulum leg kick).
            check(Math.abs(f.angles()[12]) < 0.16F && Math.abs(f.angles()[15]) < 0.16F,
                    "leg pitch too wide during turn: r=" + f.angles()[12] + " l=" + f.angles()[15]);
            check(Math.abs(f.angles()[14]) < 0.045F && Math.abs(f.angles()[17]) < 0.045F,
                    "leg roll too splayed during turn");
            minBootY = Math.min(minBootY, Math.min(rb, lb));
        }
        check(minBootY < 23.85F && minBootY > 23.45F,
                "turn lift should be grounded and subtle: minBootY=" + minBootY);
    }

    private static void testGestureLifecycleAndSmoothInterrupt() {
        var state = new BaseNpcPose.State(42L);
        var base = new BaseNpcPose.Input(
                BaseNpcBehavior.Role.TRADER, BaseNpcBehavior.AttentionMode.ENGAGED,
                BaseNpcBehavior.IdleRoutine.RELAXED_LEFT, 0.0F, true, 0.0F, 0.0F, 0.0F,
                BaseNpcBehavior.Gesture.NONE, 0, true, 0.0F);
        for (int i = 0; i < 15; i++) {
            state.tick(base);
        }
        float baselineHeadPitch = state.sample(1.0F).angles()[3];

        var greet = new BaseNpcPose.Input(
                BaseNpcBehavior.Role.TRADER, BaseNpcBehavior.AttentionMode.ENGAGED,
                BaseNpcBehavior.IdleRoutine.RELAXED_LEFT, 0.0F, true, 0.0F, 0.0F, 0.0F,
                BaseNpcBehavior.Gesture.GREET_NOD, 1, true, 0.0F);
        float maxDip = -10.0F;
        for (int t = 0; t < 10; t++) {
            state.tick(greet);
            maxDip = Math.max(maxDip, state.sample(0.5F).angles()[3] - baselineHeadPitch);
        }
        check(maxDip > 0.11F, "greet nod must produce readable chin dip, maxDip=" + maxDip);

        float beforeInterruptArm = state.sample(1.0F).angles()[6];
        var deal = new BaseNpcPose.Input(
                BaseNpcBehavior.Role.TRADER, BaseNpcBehavior.AttentionMode.TRADING,
                BaseNpcBehavior.IdleRoutine.RELAXED_LEFT, 0.0F, true, 0.0F, 0.0F, 0.0F,
                BaseNpcBehavior.Gesture.DEAL_COMPLETE, 2, true, 0.0F);
        state.tick(deal);
        float atSeamArm = state.sample(0.0F).angles()[6];
        check(Math.abs(atSeamArm - beforeInterruptArm) < 0.05F,
                "interrupting a gesture must fade smoothly without jump: delta="
                        + Math.abs(atSeamArm - beforeInterruptArm));
        for (int t = 0; t < 35; t++) {
            state.tick(deal);
            checkFinite(state.sample(0.5F));
        }
    }

    private static void testTraderAndFenceDistinctSilhouettes() {
        var traderState = new BaseNpcPose.State(10L);
        var fenceState = new BaseNpcPose.State(10L);
        var tIn = new BaseNpcPose.Input(
                BaseNpcBehavior.Role.TRADER, BaseNpcBehavior.AttentionMode.IDLE,
                BaseNpcBehavior.IdleRoutine.RELAXED_LEFT, 0.0F, true, 0.0F, 0.0F, 0.0F,
                BaseNpcBehavior.Gesture.NONE, 0, true, 0.0F);
        var fIn = new BaseNpcPose.Input(
                BaseNpcBehavior.Role.FENCE, BaseNpcBehavior.AttentionMode.IDLE,
                BaseNpcBehavior.IdleRoutine.RELAXED_LEFT, 0.0F, true, 0.0F, 0.0F, 0.0F,
                BaseNpcBehavior.Gesture.NONE, 0, true, 0.0F);
        for (int i = 0; i < 20; i++) {
            traderState.tick(tIn);
            fenceState.tick(fIn);
        }
        BaseNpcPose.Frame tf = traderState.sample(0.5F);
        BaseNpcPose.Frame ff = fenceState.sample(0.5F);
        check(ff.angles()[0] > tf.angles()[0] + 0.04F,
                "fence should have a more hunched posture than trader");
        check(Math.abs(tf.angles()[6] - tf.angles()[9]) > 0.04F, "trader arms must be asymmetric");
        check(Math.abs(tf.angles()[12] - tf.angles()[15]) > 0.05F, "trader legs must have subtle contrapposto");
        check(Math.abs(ff.angles()[12] - ff.angles()[15]) > 0.07F, "fence legs must have subtle contrapposto");
    }

    private static void testIdleRoutinesAndWalkingBlendOut() {
        var state = new BaseNpcPose.State(33L);
        for (BaseNpcBehavior.IdleRoutine routine : BaseNpcBehavior.IdleRoutine.values()) {
            var input = new BaseNpcPose.Input(
                    BaseNpcBehavior.Role.TRADER, BaseNpcBehavior.AttentionMode.IDLE,
                    routine, 0.0F, true, 0.0F, 0.0F, 0.0F,
                    BaseNpcBehavior.Gesture.NONE, 0, true, 0.0F);
            for (int t = 0; t < 25; t++) {
                state.tick(input);
                checkFinite(state.sample(0.5F));
            }
        }
        var walking = new BaseNpcPose.Input(
                BaseNpcBehavior.Role.TRADER, BaseNpcBehavior.AttentionMode.IDLE,
                BaseNpcBehavior.IdleRoutine.RELAXED_LEFT, 0.0F, true, 0.0F, 0.0F, 0.5F,
                BaseNpcBehavior.Gesture.NONE, 0, false, 15.0F);
        for (int t = 0; t < 20; t++) {
            state.tick(walking);
        }
        check(state.sample(1.0F).stationaryWeight() < 0.05F,
                "walking NPC must blend out stationary posture");
    }

    private static void testCloseColumnHoldsPriorFacing() {
        var state = new BaseNpcPose.State(5L);
        var facingRight = new BaseNpcPose.Input(
                BaseNpcBehavior.Role.TRADER, BaseNpcBehavior.AttentionMode.ENGAGED,
                BaseNpcBehavior.IdleRoutine.RELAXED_LEFT, 0.0F, true, 75.0F, 0.0F, 0.0F,
                BaseNpcBehavior.Gesture.NONE, 0, true, 0.0F);
        for (int i = 0; i < 40; i++) {
            state.tick(facingRight);
        }
        float before = state.sample(1.0F).bodyYaw();
        // Player enters NPC column -> hasLookTarget=false while still ENGAGED -> must hold ~75 deg, not snap to 0.
        var insideColumn = new BaseNpcPose.Input(
                BaseNpcBehavior.Role.TRADER, BaseNpcBehavior.AttentionMode.ENGAGED,
                BaseNpcBehavior.IdleRoutine.RELAXED_LEFT, 0.0F, false, 0.0F, 0.0F, 0.0F,
                BaseNpcBehavior.Gesture.NONE, 0, true, 0.0F);
        for (int i = 0; i < 15; i++) {
            state.tick(insideColumn);
        }
        float after = state.sample(1.0F).bodyYaw();
        check(Math.abs(BaseNpcAttention.wrapDegrees(after - before)) < 5.0F,
                "close column lost facing: before=" + before + " after=" + after);
    }

    private static void checkFinite(BaseNpcPose.Frame f) {
        check(Float.isFinite(f.bodyYaw()) && Float.isFinite(f.hipShift()) && Float.isFinite(f.hipDrop()),
                "non-finite scalar in frame");
        for (int i = 0; i < f.angles().length; i++) {
            check(Float.isFinite(f.angles()[i]), "non-finite angle at index " + i);
            check(Math.abs(f.angles()[i]) < 2.2F, "angle out of realistic range at index " + i + ": " + f.angles()[i]);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
