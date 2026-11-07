package com.example.examplemod.client;

/** Non-game checks for the blowout sky alpha, flash and drift curves. */
public final class BlowoutSkyCurveTest {
    public static void main(String[] args) {
        check(BlowoutSkyCurve.skyboxAlpha(0.0F) == 0.0F, "sky starts hidden");
        check(BlowoutSkyCurve.skyboxAlpha(0.45F) > 0.40F
                && BlowoutSkyCurve.skyboxAlpha(0.45F) < 0.60F, "sky fades through the warning ramp");
        check(BlowoutSkyCurve.skyboxAlpha(0.90F) > 0.95F, "strike sky is nearly opaque");
        check(BlowoutSkyCurve.skyboxAlpha(0.60F) > BlowoutSkyCurve.skyboxAlpha(0.30F), "sky alpha is monotonic");

        check(BlowoutSkyCurve.flash(0.0F, 1.0F) == 0.0F, "no flash without a pulse");
        check(BlowoutSkyCurve.flash(1.0F, 0.0F) == 0.0F, "no flash without a blowout");
        check(BlowoutSkyCurve.flash(1.0F, 0.90F) > 0.99F, "full pulse reaches full flash");
        check(BlowoutSkyCurve.flash(0.5F, 0.90F) < BlowoutSkyCurve.flash(1.0F, 0.90F), "flash follows the pulse");

        check(BlowoutSkyCurve.hazeAlpha(0.90F, 0.0F, true)
                < BlowoutSkyCurve.hazeAlpha(0.90F, 0.0F, false), "skybox keeps the old red veil low");
        check(BlowoutSkyCurve.hazeAlpha(1.0F, 1.0F, false) <= 0.92F, "fallback haze stays bounded");
        check(BlowoutSkyCurve.flashOverlayAlpha(1.0F) <= 0.28F, "flash overlay stays bounded");

        float drift = BlowoutSkyCurve.drift(1200.0D, 0.0F);
        check(drift >= 0.0F && drift < (float) (Math.PI * 2.0D), "drift stays wrapped");
        float nextTurn = BlowoutSkyCurve.drift(1200.0D + 52360.0D, 0.0F);
        check(Math.abs(nextTurn - drift) < 1.0E-4F, "drift wraps seamlessly");
        double shimmerPeriodTicks = (Math.PI * 2.0D / 1.35D) * 20.0D;
        float shimmer = BlowoutSkyCurve.shimmerTime(1200.0D, 0.0F);
        check(shimmer >= 0.0F && shimmer < (float) (Math.PI * 2.0D / 1.35D), "shimmer stays wrapped");
        check(Math.abs(BlowoutSkyCurve.shimmerTime(1200.0D + shimmerPeriodTicks, 0.0F) - shimmer)
                < 1.0E-3F, "shimmer wraps seamlessly");

        System.out.println("Blowout sky curves: fade, flash, haze and drift verified; no game started");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
