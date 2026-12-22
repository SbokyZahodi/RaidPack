package com.raidpack.client;

public final class UiAnimTest {
    private static final float EPS = 1e-4F;

    private UiAnimTest() {
    }

    public static void main(String[] args) {
        testApproachMonotonicAndSnaps();
        testColorHelpers();
        testDampedShakeAndPulse();
        testCyclicHelpers();
        testFrameClockClampingAndGapReset();
        testSmoothScroll();
        testHoverMapAndArray();
        System.out.println("UiAnimTest: OK");
    }

    private static void testApproachMonotonicAndSnaps() {
        checkNear(0.25F, UiAnim.approach(0.25F, 1.0F, 0.0F, 18.0F), EPS, "zero dt must not move");
        checkNear(0.25F, UiAnim.approach(0.25F, 1.0F, 0.016F, 0.0F), EPS, "zero rate must not move");

        float value = 0.0F;
        for (int i = 0; i < 40; i++) {
            float next = UiAnim.approach(value, 1.0F, 0.016F, 16.0F);
            check(next >= value && next <= 1.0F, "approach must be monotonic and never overshoot");
            value = next;
        }
        checkNear(1.0F, value, 1e-6F, "approach should snap cleanly to exact target");
    }

    private static void testColorHelpers() {
        int a = 0x80102030;
        int b = 0xFF90A0B0;
        check(UiAnim.lerpArgb(a, b, 0.0F) == a, "t=0 returns exact start color");
        check(UiAnim.lerpArgb(a, b, 1.0F) == b, "t=1 returns exact end color");
        int mid = UiAnim.lerpArgb(0x00000000, 0xFF804020, 0.5F);
        check(((mid >>> 24) & 0xFF) == 128, "midpoint alpha");
        check(((mid >>> 16) & 0xFF) == 64, "midpoint red");
        check(((mid >>> 8) & 0xFF) == 32, "midpoint green");
        check((mid & 0xFF) == 16, "midpoint blue");

        check(UiAnim.scaleAlpha(0xFF112233, 1.0F) == 0xFF112233, "full alpha unchanged");
        check(UiAnim.scaleAlpha(0xFF112233, 0.0F) == 0x00112233, "zero alpha preserves rgb");
        int half = UiAnim.scaleAlpha(0x80112233, 0.5F);
        check(((half >>> 24) & 0xFF) == 64 && (half & 0x00FFFFFF) == 0x00112233, "half alpha scales cleanly");
    }

    private static void testDampedShakeAndPulse() {
        checkNear(0.0F, UiAnim.dampedShake(-0.01F, 0.25F, 2.5F, 5.0F), EPS, "shake before start");
        checkNear(0.0F, UiAnim.dampedShake(0.25F, 0.25F, 2.5F, 5.0F), EPS, "shake at end");
        float maxEarly = 0.0F;
        float maxLate = 0.0F;
        for (int i = 1; i < 100; i++) {
            float t = i / 100.0F * 0.25F;
            float s = Math.abs(UiAnim.dampedShake(t, 0.25F, 2.5F, 5.0F));
            check(s <= 5.0F + EPS, "shake must stay within amplitude");
            if (t < 0.10F) maxEarly = Math.max(maxEarly, s);
            if (t > 0.18F) maxLate = Math.max(maxLate, s);
        }
        check(maxEarly > 2.0F && maxEarly > maxLate * 2.0F, "shake must oscillate early and damp down");

        checkNear(0.0F, UiAnim.pulse(-0.1F, 0.30F), EPS, "pulse before start");
        checkNear(0.0F, UiAnim.pulse(0.30F, 0.30F), EPS, "pulse at end");
        float peak = UiAnim.pulse(0.30F * 0.16F, 0.30F);
        float tail = UiAnim.pulse(0.30F * 0.80F, 0.30F);
        check(peak > 0.95F && tail > 0.0F && tail < 0.2F, "pulse rises quickly and decays smoothly");
    }

    private static void testCyclicHelpers() {
        checkNear(-1.0F, UiAnim.shortestCyclicDelta(0.0F, 3.0F, 4), EPS, "wrap backward");
        checkNear(1.0F, UiAnim.shortestCyclicDelta(3.0F, 0.0F, 4), EPS, "wrap forward");
        checkNear(0.0F, UiAnim.shortestCyclicDelta(0.0F, 0.0F, 1), EPS, "single slot");
        checkNear(3.75F, UiAnim.wrapCyclic(-0.25F, 4), EPS, "negative wrap");
        checkNear(0.5F, UiAnim.wrapCyclic(4.5F, 4), EPS, "positive wrap");
    }

    private static void testFrameClockClampingAndGapReset() {
        UiAnim.FrameClock clock = new UiAnim.FrameClock();
        long base = 1_000_000_000L;
        checkNear(0.0F, clock.step(base), EPS, "first sample returns 0");
        checkNear(0.016F, clock.step(base + 16_000_000L), 1e-5F, "normal frame dt");
        checkNear(UiAnim.MAX_DT_SEC, clock.step(base + 216_000_000L), 1e-5F, "200ms hitch clamped to MAX_DT_SEC");
        checkNear(0.0F, clock.step(base + 816_000_000L), EPS, "600ms pause resets gap to 0");
        checkNear(0.0F, clock.step(base + 800_000_000L), EPS, "backwards timestamp returns 0");
    }

    private static void testSmoothScroll() {
        UiAnim.SmoothScroll scroll = new UiAnim.SmoothScroll();
        scroll.setMax(200.0F);
        scroll.scrollBy(80.0F);
        checkNear(80.0F, scroll.target(), EPS, "target advances");
        float prev = scroll.value();
        for (int i = 0; i < 60; i++) {
            float cur = scroll.step(0.016F);
            check(cur >= prev && cur <= 80.0F + EPS, "smooth scroll monotonic toward target");
            prev = cur;
        }
        checkNear(80.0F, scroll.value(), EPS, "smooth scroll settles on target");

        scroll.scrollBy(500.0F);
        checkNear(200.0F, scroll.target(), EPS, "clamps at max");
        scroll.setMax(50.0F);
        checkNear(50.0F, scroll.target(), EPS, "shrinking max clamps target");
        checkNear(50.0F, scroll.value(), EPS, "shrinking max clamps current value");
        scroll.snapTo(24.0F);
        checkNear(24.0F, scroll.value(), EPS, "snapTo sets value immediately");
        checkNear(24.0F, scroll.target(), EPS, "snapTo sets target immediately");
    }

    private static void testHoverMapAndArray() {
        UiAnim.HoverMap<String> map = new UiAnim.HoverMap<>();
        for (int i = 0; i < 30; i++) {
            map.step(0.016F, 18.0F, "alpha");
        }
        check(map.get("alpha") > 0.99F, "active key approaches 1");
        for (int i = 0; i < 40; i++) {
            map.step(0.016F, 18.0F, "beta");
        }
        checkNear(0.0F, map.get("alpha"), EPS, "inactive key decays and prunes");
        check(map.get("beta") > 0.99F, "new active key approaches 1");
        map.clear();
        checkNear(0.0F, map.get("beta"), EPS, "clear removes entries");

        float[] weights = new float[3];
        for (int i = 0; i < 30; i++) {
            UiAnim.stepHoverArray(weights, 1, 0.016F, 18.0F);
        }
        check(weights[1] > 0.99F && weights[0] == 0.0F && weights[2] == 0.0F, "hover array isolates active index");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("UiAnimTest failed: " + message);
        }
    }

    private static void checkNear(float expected, float actual, float eps, String message) {
        if (Math.abs(expected - actual) > eps) {
            throw new AssertionError("UiAnimTest failed (" + message + "): expected " + expected + ", got " + actual);
        }
    }
}
