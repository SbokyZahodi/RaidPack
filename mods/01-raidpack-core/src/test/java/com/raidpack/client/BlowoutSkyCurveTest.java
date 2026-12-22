package com.raidpack.client;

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
        check(BlowoutSkyCurve.flashOverlayAlpha(0.8F, 0.9F, true) == 0.0F,
                "sheltered player gets no bright fullscreen flash");
        check(BlowoutSkyCurve.flashOverlayAlpha(0.8F, 0.9F, false) > 0.10F,
                "outdoors keeps bright flash");
        check(BlowoutSkyCurve.gradeIntensity(0.95F, 1.0F, true) == 0.95F,
                "sheltered interior lighting stays steady during outdoor bolts");
        check(BlowoutSkyCurve.gradeIntensity(0.95F, 1.0F, false) < BlowoutSkyCurve.gradeIntensity(0.95F, 0.0F, false),
                "outdoor lightning flash temporarily lifts the dark red grade");

        check(BlowoutSkyCurve.overcastCover(com.raidpack.blowout.BlowoutPhase.IDLE, 0.0F, 0.0F) == 0.0F,
                "idle has no overcast blowout cover");
        check(BlowoutSkyCurve.overcastCover(com.raidpack.blowout.BlowoutPhase.WARNING, 0.25F, 0.0F) > 0.85F,
                "early warning quickly draws stormy overcast clouds even before red glow");
        check(BlowoutSkyCurve.overcastCover(com.raidpack.blowout.BlowoutPhase.STRIKE, 0.5F, 1.0F) >= 0.96F,
                "strike holds full storm cover");
        check(BlowoutSkyCurve.overcastCover(com.raidpack.blowout.BlowoutPhase.FADING, 1.0F, 0.0F) == 0.0F,
                "fading clears storm cover smoothly");
        check(BlowoutSkyCurve.overcastLightMultiplier(0.9F, 0.0F, 0) < 0.85F
                && BlowoutSkyCurve.overcastLightMultiplier(0.9F, 0.0F, 2) > BlowoutSkyCurve.overcastLightMultiplier(0.9F, 0.0F, 0),
                "early warning applies cool neutral overcast gloom rather than red");

        check(BlowoutEffectsMath.boltFlicker(-0.1F) == 0.0F && BlowoutEffectsMath.boltFlicker(1.0F) == 0.0F,
                "bolt flicker stays zero outside lifetime");
        check(BlowoutEffectsMath.boltFlicker(0.05F) == 1.0F, "bolt starts with instant blaze");
        check(BlowoutEffectsMath.boltFlicker(0.28F) < 0.35F
                && BlowoutEffectsMath.boltFlicker(0.42F) > 0.80F, "bolt reproduces realistic double-pulse restrike");
        var segments = BlowoutEffectsMath.buildBolt(10.0F, 170.0F, 20.0F, 15.0F, 65.0F, 25.0F, 1.8F,
                new java.util.Random(42L));
        check(segments.size() > 18, "bolt generates main trunk plus branches");
        check(segments.get(0).y0() == 170.0F && segments.get(13).y1() == 65.0F,
                "main trunk spans cloud origin to ground target");
        for (var seg : segments) {
            check(Float.isFinite(seg.x0() + seg.y0() + seg.z0() + seg.x1() + seg.y1() + seg.z1())
                    && seg.width() > 0.0F && seg.brightness() > 0.0F, "bolt segment stays finite and visible");
        }
        // Branches must never punch below the bolt's strike surface (e.g. through roofs or into labs).
        for (long seed = 1L; seed <= 40L; seed++) {
            var seeded = BlowoutEffectsMath.buildBolt(0.0F, 130.0F, 0.0F, 5.0F, 68.0F, 5.0F, 2.0F,
                    new java.util.Random(seed));
            for (var seg : seeded) {
                check(seg.y0() >= 67.99F && seg.y1() >= 67.99F,
                        "no bolt trunk or branch segment dips below strike surface");
            }
        }
        // Outdoor segment filtering rejects indoor/subterranean and unloaded columns while keeping open-sky bolts.
        var undergroundSegments = BlowoutEffectsMath.buildBolt(0.0F, 72.0F, 0.0F, 0.0F, 20.0F, 0.0F, 1.8F,
                new java.util.Random(7L));
        var keptUnderground = BlowoutEffectsMath.filterOutdoorSegments(undergroundSegments, (bx, bz) -> 75, 0.25F);
        check(keptUnderground.isEmpty(), "segments beneath terrain/roof surface are rejected");
        var keptOutdoor = BlowoutEffectsMath.filterOutdoorSegments(segments, (bx, bz) -> 65, 0.25F);
        check(keptOutdoor.size() == segments.size(), "segments above open ground are kept");
        var keptUnloaded = BlowoutEffectsMath.filterOutdoorSegments(segments, (bx, bz) -> Integer.MIN_VALUE, 0.25F);
        check(keptUnloaded.isEmpty(), "segments in unloaded chunks are rejected");
        var buildingClipped = BlowoutEffectsMath.filterOutdoorSegments(
                java.util.List.of(
                        new BlowoutEffectsMath.Segment(0.0F, 80.0F, 0.0F, 0.0F, 70.0F, 0.0F, 1.5F, 1.0F),
                        new BlowoutEffectsMath.Segment(10.0F, 80.0F, 0.0F, 10.0F, 70.0F, 0.0F, 1.5F, 1.0F)),
                (bx, bz) -> bx >= 8 ? 90 : 65,
                0.25F);
        check(buildingClipped.size() == 1 && buildingClipped.get(0).x0() == 0.0F,
                "segments entering a taller building roof volume are clipped");
        check(BlowoutEffectsMath.boltSoundDelayTicks(42.0D) < BlowoutEffectsMath.boltSoundDelayTicks(130.0D),
                "distant lightning thunder arrives later than close lightning");
        check(BlowoutEffectsMath.boltSoundVolume(45.0D, 0.9F, true)
                < BlowoutEffectsMath.boltSoundVolume(45.0D, 0.9F, false),
                "sheltered lightning crack is softer than outdoor strike");
        check(BlowoutEffectsMath.boltSoundVolume(45.0D, 0.9F, false)
                > BlowoutEffectsMath.boltSoundVolume(130.0D, 0.9F, false),
                "close lightning strikes are louder than distant ones");
        check(BlowoutEffectsMath.boltSoundPitch(42.0D, 0.5F) > BlowoutEffectsMath.boltSoundPitch(130.0D, 0.5F),
                "close lightning cracks higher while distant bolts roll deeper");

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
