package com.example.examplemod.client.watch;

import com.example.examplemod.content.watch.WatchInspectMotion;

/** Checks the handoff between the viewmodel and the character's right arm. */
public final class WatchHandsTest {
    public static void main(String[] args) {
        WatchInspectMotion motion = new WatchInspectMotion();
        check(!motion.sample(1).showsRightBodyArm(), "Idle leaves the body under FPM control");
        for (int tick = 0; tick < 25; tick++) {
            motion.tick(true);
            checkTransition(motion);
        }
        check(motion.sample(1).showsRightBodyArm(), "Reading the watch shows the right body arm");
        for (int tick = 0; tick < 25; tick++) {
            motion.tick(false);
            checkTransition(motion);
        }
        check(!motion.sample(1).showsRightBodyArm(), "Returning the native grip releases the body arm");
        System.out.println("Right body arm is shown between lowering and returning the native grip.");
    }

    private static void checkTransition(WatchInspectMotion motion) {
        for (int sample = 0; sample <= 64; sample++) {
            var frame = motion.sample(sample / 64F);
            check(!frame.showsRightBodyArm() || frame.lowered() == 1F,
                    "The right body arm must never overlap the raised native grip");
            check(frame.wrist() == 0F || frame.showsRightBodyArm(),
                    "The right body arm must be present while the wrist is raised");
        }
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
