package com.example.examplemod.client.detector;

import com.example.examplemod.compat.playeranimator.DetectorPlayerAnimator;
import dev.kosmx.playerAnim.api.TransformType;
import dev.kosmx.playerAnim.api.layered.KeyframeAnimationPlayer;
import dev.kosmx.playerAnim.core.util.Vec3f;

/** Offline camera trajectories and actual PlayerAnimator channel/loop checks. */
public final class DetectorHoldMotionTest {
    public static void main(String[] args) {
        var rest = pose(100, true, 0);
        var start = pose(0, true, 0);
        var low = pose(100, true, 1);
        require(start.y() < rest.y() - .45F, "Draw must start below the settled hold");
        require(low.y() < rest.y() - .15F, "Sprint must lower the device");
        var left = pose(100, false, 0);
        near(rest.x(), -left.x(), "Left hand mirrors the hold position");
        near(rest.roll(), -left.roll(), "Left hand mirrors wrist roll");
        near(rest.yaw(), -left.yaw(), "Left hand mirrors device yaw");
        near(rest.y(), left.y(), "Handedness must not change height");
        DetectorHoldMotion.Pose previous = null;
        for (int i = 0; i <= 40_000; i++) {
            float age = i / 100F;
            var frame = DetectorHoldMotion.sample(age, age * 1.3F, .8F, .4F, 120, -120, 1, true);
            require(Float.isFinite(frame.x()) && Float.isFinite(frame.y()) && Float.isFinite(frame.z())
                    && Float.isFinite(frame.pitch()) && Float.isFinite(frame.yaw()) && Float.isFinite(frame.roll()),
                    "Frame must remain finite");
            require(frame.z() < -.4F && Math.abs(frame.x()) < .55F && frame.y() < -.2F,
                    "Device must stay in front of the camera and below the centre of view");
            if (previous != null) {
                require(Math.abs(frame.y() - previous.y()) < .003F
                        && Math.abs(frame.roll() - previous.roll()) < .12F,
                        "Draw, settling and walking may not snap at sub-tick boundaries");
            }
            previous = frame;
        }
        var extreme = DetectorHoldMotion.sample(100, 0, 100, 100, 1000, -1000, 100, true);
        var bounded = DetectorHoldMotion.sample(100, 0, 1, 1, 12, -10, 1, true);
        near(extreme.x(), bounded.x(), "Fast turns must not fling the detector off screen");
        near(extreme.pitch(), bounded.pitch(), "Pitch lag must be bounded");

        var radarRest = DetectorHoldMotion.sample(100, 0, 0, 0, 0, 0, 0, true, true);
        float minRadarY = radarRest.y(), maxRadarY = radarRest.y();
        for (int step = 0; step < 100; step++) {
            var walk = DetectorHoldMotion.sample(100, step * .2F, 1, 0, 0, 0, 0, true, true);
            near(walk.x(), radarRest.x(), "The radar should not swing side to side while walking");
            near(walk.roll(), radarRest.roll(), "The radar should keep a steady wrist angle while walking");
            minRadarY = Math.min(minRadarY, walk.y());
            maxRadarY = Math.max(maxRadarY, walk.y());
        }
        require(maxRadarY - minRadarY > .001F && maxRadarY - minRadarY < .0025F,
                "The radar should retain a small vertical response to walking");

        var sprintA = DetectorHoldMotion.sample(100, 2.0F, 1.0F, 0.0F, 0.0F, 0.0F, 0.0F, true, true, 1.0F, 1.0F);
        var sprintB = DetectorHoldMotion.sample(100, 6.0F, 1.0F, 0.0F, 0.0F, 0.0F, 0.0F, true, true, 1.0F, 1.0F);
        require(sprintA.y() > rest.y() - .03F && sprintB.y() > rest.y() - .03F,
                "Running may not drop the detector low");
        require(Math.abs(sprintA.roll() - sprintB.roll()) > 1.0F,
                "Running should produce readable hand carry sway");

        for (boolean right : new boolean[]{false, true}) {
            for (boolean lowered : new boolean[]{false, true}) {
                KeyframeAnimationPlayer animation = DetectorPlayerAnimator.createPlayer(right, lowered);
                Vec3f original = new Vec3f(.2F, .3F, .4F);
                String holding = right ? "rightArm" : "leftArm";
                Vec3f first = animation.get3DTransform(holding, TransformType.ROTATION, 0, original);
                require(first.getX() < -.5F, "Third-person holding arm must be raised");
                for (int tick = 0; tick < 240; tick++) {
                    animation.setupAnim(.5F);
                    require(animation.isActive(), "Holding loop must survive multiple cycles");
                    for (String part : new String[]{"body", "head", "leftLeg", "rightLeg", right ? "leftArm" : "rightArm"}) {
                        for (TransformType type : TransformType.values()) {
                            Vec3f untouched = animation.get3DTransform(part, type, .5F, original);
                            near(untouched.getX(), original.getX(), "Hold may not move " + part);
                            near(untouched.getY(), original.getY(), "Hold may not move " + part);
                            near(untouched.getZ(), original.getZ(), "Hold may not move " + part);
                        }
                    }
                    animation.tick();
                }
                Vec3f looped = animation.get3DTransform(holding, TransformType.ROTATION, 0, original);
                require(Math.abs(looped.getX() - first.getX()) < .004F,
                        "Breathing loop must join without a visible seam");
            }
        }
        System.out.println("Detector hold: continuous draw/walk/sprint, mirrored hands, bounded camera lag and arm-only third-person loops passed; no game started.");
    }

    private static DetectorHoldMotion.Pose pose(float age, boolean right, float lowered) {
        return DetectorHoldMotion.sample(age, 0, 0, lowered, 0, 0, 0, right);
    }

    private static void near(float a, float b, String message) { require(Math.abs(a - b) < .00001F, message); }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
