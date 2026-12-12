package com.raidpack.client;

/** Offline checks for restrained contamination camera sway and cough/groan spasms. */
public final class ContaminationCameraModelTest {
    public static void main(String[] args) {
        ContaminationCameraModel model = new ContaminationCameraModel();

        // Healthy player has zero camera motion.
        for (int i = 0; i < 40; i++) model.tick(0, 0, 0, 0, 0);
        ContaminationCameraModel.Offsets clean = model.sample(1.0F);
        require(!clean.present(), "Clean player must have zero contamination camera offsets");

        // Trace dose below damage threshold remains calm.
        for (int i = 0; i < 30; i++) model.tick(100, 0, 0, 0, 0);
        require(!model.sample(1.0F).present(), "Low non-damaging contamination must not sway the camera");

        // Severe contamination produces bounded dizzy sway and slight FOV tightening.
        float maxRoll = 0.0F;
        float minFov = 0.0F;
        for (int i = 0; i < 80; i++) {
            model.tick(0, 0, 820, 0, 0);
            ContaminationCameraModel.Offsets o = model.sample(1.0F);
            assertBounded(o);
            maxRoll = Math.max(maxRoll, Math.abs(o.roll()));
            minFov = Math.min(minFov, o.fovDelta());
        }
        require(maxRoll > 0.6F && maxRoll <= 2.8F, "Critical sickness must sway roll visibly within bounds: " + maxRoll);
        require(minFov < -1.2F && minFov >= -5.5F, "Critical sickness must gently tighten FOV: " + minFov);

        // Cough spasm produces a crisp downward pitch heave and recovers to zero.
        model.reset();
        model.triggerSymptom(true, 0.9F);
        float maxCoughPitch = 0.0F;
        float minCoughFov = 0.0F;
        for (int i = 0; i < 20; i++) {
            model.tick(0, 0, 0, 0, 0);
            ContaminationCameraModel.Offsets o = model.sample(1.0F);
            assertBounded(o);
            maxCoughPitch = Math.max(maxCoughPitch, o.pitch());
            minCoughFov = Math.min(minCoughFov, o.fovDelta());
        }
        require(maxCoughPitch > 1.2F, "Cough spasm must dip camera pitch downward: " + maxCoughPitch);
        require(minCoughFov < -1.0F, "Cough spasm must briefly squeeze FOV: " + minCoughFov);
        require(!model.sample(1.0F).present(), "Cough spasm must settle back to zero after finishing");

        // Groan spasm produces a weary slump and resets cleanly.
        model.triggerSymptom(false, 0.8F);
        float maxGroanRoll = 0.0F;
        for (int i = 0; i < 26; i++) {
            model.tick(0, 0, 0, 0, 0);
            ContaminationCameraModel.Offsets o = model.sample(1.0F);
            assertBounded(o);
            maxGroanRoll = Math.max(maxGroanRoll, Math.abs(o.roll()));
        }
        require(maxGroanRoll > 0.4F, "Groan spasm must lean camera roll: " + maxGroanRoll);
        require(!model.sample(1.0F).present(), "Groan spasm must finish cleanly");

        // Reset clears active sickness immediately.
        for (int i = 0; i < 30; i++) model.tick(900, 900, 900, 900, 900);
        model.reset();
        require(!model.sample(1.0F).present(), "Reset must clear all camera offsets immediately");
        System.out.println("Contamination camera model passed: calm baseline, bounded sway, FOV tightening, cough/groan spasms and reset.");
    }

    private static void assertBounded(ContaminationCameraModel.Offsets o) {
        require(o.pitch() >= -3.2001F && o.pitch() <= 4.2001F, "Pitch out of bounds: " + o.pitch());
        require(o.yaw() >= -1.5001F && o.yaw() <= 1.5001F, "Yaw out of bounds: " + o.yaw());
        require(o.roll() >= -2.8001F && o.roll() <= 2.8001F, "Roll out of bounds: " + o.roll());
        require(o.fovDelta() >= -5.5001F && o.fovDelta() <= 0.5001F, "FOV delta out of bounds: " + o.fovDelta());
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
