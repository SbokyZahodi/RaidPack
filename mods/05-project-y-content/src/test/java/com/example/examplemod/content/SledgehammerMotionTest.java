package com.example.examplemod.content;

import com.example.examplemod.client.tools.SledgehammerGripRig;
import com.google.gson.JsonParser;
import org.joml.Vector3f;

/** Offline timing and kinematic checks; never creates a client, renderer, world or GL context. */
public final class SledgehammerMotionTest {
    public static void main(String[] args) throws Exception {
        transitions();
        clock();
        trajectory();
        clearance();
        System.out.println("Sledgehammer: damped sprint/reversals, independent clock, retrigger immunity, continuous velocity, grip pivot, mirrored arc and model camera clearance passed; no game or renderer started.");
    }

    private static void transitions() {
        var state = new SledgehammerAnimation();
        float previous = 0;
        for (int tick = 0; tick < 25; tick++) {
            state.tick(true, true, .3F, 0, 0, false, 0);
            require(close(state.sample(0).lowered(), previous, .00001F), "tick interpolation retains the previous sprint pose");
            float current = state.sample(1).lowered();
            require(current >= previous && current - previous < .16F, "sprint starts progressively without a one-tick pose switch");
            previous = current;
        }
        require(previous > .99F, "carry reaches its running pose");
        float lastVelocity = (state.sample(1).lowered() - state.sample(.999F).lowered()) * 1000;
        for (int tick = 0; tick < 60; tick++) {
            state.tick(true, tick < 30 && tick % 4 < 2, .3F, 12, -10, false, 0);
            float velocity = (state.sample(.001F).lowered() - state.sample(0).lowered()) * 1000;
            require(Math.abs(velocity - lastVelocity) < .002F, "run reversals retain velocity across tick boundaries at render time");
            float current = state.sample(1).lowered();
            require(close(state.sample(0).lowered(), previous, .00001F), "changing direction retains the sampled pose");
            require(current >= -.001F && current <= 1.001F && Math.abs(current - previous) < .16F,
                    "rapid sprint taps stay bounded without snaps");
            previous = current;
            lastVelocity = (state.sample(1).lowered() - state.sample(.999F).lowered()) * 1000;
        }
        require(previous < .001F, "carry smoothly returns to idle after running");
    }

    private static void clock() {
        var state = new SledgehammerAnimation();
        state.tick(true, false, 0, 0, 0, true, 0);
        require(state.sample(.5F).progress() == 0, "new strike starts at its first pose, never interpolates backwards from idle");
        for (int tick = 1; tick <= SledgehammerMotion.STRIKE_TICKS; tick++) {
            state.tick(true, tick >= 8, 0, 0, 0, tick % 6 < 5, tick % 6);
            require(close(state.sample(1).progress(), tick / SledgehammerMotion.STRIKE_TICKS, .00001F),
                    "six-tick swings and sprint changes do not truncate or rewind the hammer strike");
            require(state.sample(.3F).equals(state.sample(.3F)), "camera/render sampling does not advance the clock");
        }
        state.tick(true, false, 0, 0, 0, true, 0);
        require(state.sample(1).progress() == 0, "next strike can start after recovery");
    }

    private static void trajectory() {
        require(pose(0, 0, true).equals(pose(1, 0, true)), "strike ends in the exact same hold pose");
        require(SledgehammerMotion.STRIKE_TICKS == 14, "compact hammer uses a 0.7-second one-handed strike");
        require(pose(.30F, 0, true).pitch() > 20 && pose(.68F, 0, true).pitch() < -60,
                "hammer lifts at the wrist, then swings forward and down");
        require(pose(1, 0, true).x() > .4F, "idle wrist stays beside the central view");
        float lastPitch = pose(0, 0, true).pitch();
        for (int step = 1; step <= 2000; step++) {
            float t = step / 2000F;
            var right = pose(t, .5F, true);
            var left = pose(t, .5F, false);
            require(Float.isFinite(right.pitch()) && right.x() == -left.x() && right.roll() == -left.roll() && right.yaw() == -left.yaw(),
                    "finite mirrored first-person strike");
            require(right.y() == left.y() && right.z() == left.z() && right.pitch() == left.pitch(), "mirror preserves timing and depth");
            float pitch = pose(t, 0, true).pitch();
            float degreesPerSecond = Math.abs(pitch - lastPitch) * 2000 * 20 / SledgehammerMotion.STRIKE_TICKS;
            require(degreesPerSecond < 720, "downstroke must not revert to the old sub-0.1-second whip");
            lastPitch = pitch;
            var body = SledgehammerMotion.body(t, .5F, 0, 0, true);
            require(Float.isFinite(body.holding().pitch()), "third-person striking arm remains finite");
        }
        float epsilon = .0002F;
        for (float knot : new float[]{.12F, .30F, .55F, .68F, .82F}) {
            float a = pose(knot - epsilon, 0, true).pitch(), b = pose(knot, 0, true).pitch(), c = pose(knot + epsilon, 0, true).pitch();
            require(Math.abs((b - a) / epsilon - (c - b) / epsilon) < 5,
                    "continuous angular velocity through authored keyframes");
        }
        require(pose(1, 1, true).y() < pose(1, 0, true).y(), "run carries the tool lower");
    }

    private static void clearance() throws Exception {
        var stream = SledgehammerMotionTest.class.getResourceAsStream("/assets/examplemod/models/item/construction_sledgehammer.json");
        require(stream != null, "actual hammer model is packaged");
        com.google.gson.JsonArray elements;
        try (var reader = new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8)) {
            elements = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("elements");
        }
        for (var element : elements) {
            for (String bound : new String[]{"from", "to"}) for (var value : element.getAsJsonObject().getAsJsonArray(bound)) {
                require(value.getAsFloat() >= 0 && value.getAsFloat() <= 16,
                        "one-handed hammer geometry fits inside one model unit, without the old long shaft");
            }
        }
        for (boolean right : new boolean[]{true, false}) for (int step = 0; step <= 100; step++) {
            for (float run : new float[]{0, .5F, 1}) for (int turn = 0; turn < 5; turn++) {
                float yaw = turn == 0 ? 0 : turn % 2 == 0 ? 12 : -12;
                float pitch = turn == 0 ? 0 : turn <= 2 ? 10 : -10;
                var motion = SledgehammerMotion.sample(0, 0, 0, step / 100F, 0, run, yaw, pitch, right);
                var matrix = SledgehammerGripRig.scene(motion, right);
                Vector3f wrist = matrix.transformPosition(SledgehammerGripRig.holding(right));
                require(wrist.distance(new Vector3f(motion.x(), motion.y(), motion.z())) < .00001F,
                        "the tool rotates around the holding grip, without orbiting the wrist");
                for (var element : elements) {
                    var from = element.getAsJsonObject().getAsJsonArray("from");
                    var to = element.getAsJsonObject().getAsJsonArray("to");
                    for (int corner = 0; corner < 8; corner++) {
                        Vector3f point = new Vector3f();
                        for (int axis = 0; axis < 3; axis++) point.setComponent(axis,
                                ((corner & (1 << axis)) == 0 ? from : to).get(axis).getAsFloat() / 16 - .5F);
                        matrix.transformPosition(point);
                        require(point.isFinite() && point.z < -.12F, "head and handle remain in front of the camera through the arc");
                    }
                }
            }
        }
    }

    private static SledgehammerMotion.Pose pose(float progress, float lower, boolean right) {
        return SledgehammerMotion.sample(0, 0, 0, progress, 0, lower, 0, 0, right);
    }
    private static boolean close(float a, float b, float epsilon) { return Math.abs(a - b) <= epsilon; }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
