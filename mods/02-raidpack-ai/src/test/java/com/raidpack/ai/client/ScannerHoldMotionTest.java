package com.raidpack.ai.client;

/** Pure-Java motion checks for the AS-4M scanner hold and left-right scanning sweep. */
public final class ScannerHoldMotionTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static boolean finite(ScannerHoldMotion.Pose pose) {
        return Float.isFinite(pose.x()) && Float.isFinite(pose.y()) && Float.isFinite(pose.z())
                && Float.isFinite(pose.pitch()) && Float.isFinite(pose.yaw()) && Float.isFinite(pose.roll());
    }

    public static void main(String[] args) {
        // 1. Draw curve rises smoothly without jumps or non-finite values.
        ScannerHoldMotion.Pose prev = null;
        for (int step = 0; step <= 200; step++) {
            float age = step * 0.25F;
            var frame = ScannerHoldMotion.sample(age, age * 1.1F, 0.7F, 0.0F, 90.0F, -90.0F,
                    0.0F, 0.0F, true, 0.0F, 0.0F);
            check(finite(frame), "Hold pose must stay finite");
            if (prev != null) {
                check(Math.abs(frame.x() - prev.x()) < 0.04F && Math.abs(frame.y() - prev.y()) < 0.05F,
                        "Draw transition must remain continuous");
            }
            prev = frame;
        }

        // 2. Extreme inputs stay strictly clamped to the same bounds as nominal limits.
        var extreme = ScannerHoldMotion.sample(60, 0, 50, 50, 1000, -1000, 10, 12, true, 10, 10);
        var bounded = ScannerHoldMotion.sample(60, 0, 1, 1, 12, -10, 1, 12, true, 1, 1);
        check(Math.abs(extreme.x() - bounded.x()) < 1e-5F
                        && Math.abs(extreme.y() - bounded.y()) < 1e-5F
                        && Math.abs(extreme.yaw() - bounded.yaw()) < 1e-5F,
                "Extreme rotation/speed/scan inputs must clamp cleanly");

        // 3. Active scanning visibly sweeps left and right and stays smooth on every step.
        float minX = Float.POSITIVE_INFINITY, maxX = Float.NEGATIVE_INFINITY;
        float minYaw = Float.POSITIVE_INFINITY, maxYaw = Float.NEGATIVE_INFINITY;
        ScannerHoldMotion.Pose prevScan = null;
        for (int t = 0; t <= 120; t++) {
            var p = ScannerHoldMotion.sample(40, 0, 0, 0, 0, 0, 1.0F, t * 0.5F, true, 0, 0);
            check(finite(p), "Scan pose must stay finite");
            minX = Math.min(minX, p.x());
            maxX = Math.max(maxX, p.x());
            minYaw = Math.min(minYaw, p.yaw());
            maxYaw = Math.max(maxYaw, p.yaw());
            if (prevScan != null) {
                check(Math.abs(p.x() - prevScan.x()) < 0.015F && Math.abs(p.yaw() - prevScan.yaw()) < 2.2F,
                        "Scan sweep must move continuously without stepping");
            }
            prevScan = p;
        }
        check(maxX - minX > 0.08F, "Active scan must produce a clear left-right sweep");
        check(maxYaw - minYaw > 14.0F, "Active scan must include natural wrist turn");

        // 4. Left-hand and right-hand rest poses mirror cleanly around X/yaw/roll.
        var rightRest = ScannerHoldMotion.sample(60, 0, 0, 0, 0, 0, 0, 0, true, 0, 0);
        var leftRest = ScannerHoldMotion.sample(60, 0, 0, 0, 0, 0, 0, 0, false, 0, 0);
        check(Math.abs(rightRest.x() + leftRest.x()) < 1e-5F
                        && Math.abs(rightRest.yaw() + leftRest.yaw()) < 1e-5F
                        && Math.abs(rightRest.roll() + leftRest.roll()) < 1e-5F
                        && Math.abs(rightRest.y() - leftRest.y()) < 1e-5F,
                "Left and right hand rest poses must mirror cleanly");

        // 5. Screen warm-up glow and third-person sweep bounds.
        check(ScannerHoldMotion.screenGlow(0.0F) == 0.0F && ScannerHoldMotion.screenGlow(12.0F) == 1.0F,
                "Screen warm-up glow ramps from 0 to 1");
        check(ScannerHoldMotion.thirdPersonScanYaw(10.0F, 0.0F) == 0.0F,
                "Idle third-person pose has zero scan sweep");
        check(Math.abs(ScannerHoldMotion.thirdPersonScanYaw(10.8F, 1.0F)) > 0.15F,
                "Active third-person pose sweeps the holding arm");

        System.out.println("Scanner hold motion checks passed (no game started).");
    }
}
