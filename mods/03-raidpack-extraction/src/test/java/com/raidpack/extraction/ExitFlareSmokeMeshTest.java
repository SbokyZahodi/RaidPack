package com.raidpack.extraction;

import java.util.List;

/** Offline verification for extraction flare smoke plume geometry, sorting, wrap continuity and fog/range fade. */
public final class ExitFlareSmokeMeshTest {
    public static void main(String[] args) {
        testHeightAndSorting();
        testDistanceFadeAndFogAttenuation();
        testWrapContinuityAt1200Seconds();
        testNearCameraFade();
        testBeyondMaxRangeProducesNoPuffs();
        System.out.println("Exit flare smoke mesh tests passed (height, sorting, distance/fog attenuation, wrap continuity, near-camera fade); no game started.");
    }

    private static void testHeightAndSorting() {
        List<ExitFlareSmokeMesh.Puff> puffs = ExitFlareSmokeMesh.buildPuffs(
                18.0, 2.0, 24.0, 42.5, 12345L, ExitFlareSmokeMesh.MAX_RANGE);
        require(puffs.size() >= 25, "Expected rich overlapping plume, got " + puffs.size());

        double maxY = 0.0;
        double prevDistSq = Double.POSITIVE_INFINITY;
        boolean hasCore = false;
        for (ExitFlareSmokeMesh.Puff puff : puffs) {
            require(puff.halfWidth() > 0.0 && puff.halfHeight() > 0.0, "Non-positive puff dimensions");
            require(puff.alpha() > 0 && puff.alpha() <= 255, "Alpha out of byte bounds: " + puff.alpha());
            require(puff.distSq() <= prevDistSq + 1e-6, "Puffs are not sorted back-to-front");
            prevDistSq = puff.distSq();
            if (puff.y() > maxY) maxY = puff.y();
            if (puff.variant() == 0) hasCore = true;
        }
        require(hasCore, "Missing hot burning canister core puff");
        require(maxY >= 24.0, "Plume too short to clear forest canopy: maxY=" + maxY);
    }

    private static void testDistanceFadeAndFogAttenuation() {
        List<ExitFlareSmokeMesh.Puff> near = ExitFlareSmokeMesh.buildPuffs(
                20.0, 2.0, 0.0, 15.0, 777L, ExitFlareSmokeMesh.MAX_RANGE);
        List<ExitFlareSmokeMesh.Puff> mid = ExitFlareSmokeMesh.buildPuffs(
                84.0, 4.0, 0.0, 15.0, 777L, ExitFlareSmokeMesh.MAX_RANGE);
        List<ExitFlareSmokeMesh.Puff> far = ExitFlareSmokeMesh.buildPuffs(
                160.0, 10.0, 0.0, 15.0, 777L, ExitFlareSmokeMesh.MAX_RANGE);
        require(!mid.isEmpty(), "Flare smoke vanished too early at 84 blocks");
        require(far.isEmpty(), "Flare smoke should not remain visible across the map at 160 blocks");

        boolean midHasCore = mid.stream().anyMatch(p -> p.variant() == 0);
        require(!midHasCore, "Burning nozzle core should fade out before 84 blocks");

        double avgNearAlpha = near.stream().mapToInt(ExitFlareSmokeMesh.Puff::alpha).average().orElse(0.0);
        double avgMidAlpha = mid.stream().mapToInt(ExitFlareSmokeMesh.Puff::alpha).average().orElse(0.0);
        require(avgMidAlpha < avgNearAlpha * 0.65,
                "Expected distant smoke to fade smoothly: nearAlpha=" + avgNearAlpha + ", midAlpha=" + avgMidAlpha);

        double clearRange = ExitFlareSmokeMesh.effectiveMaxRange(12, 192.0F, 0.0F);
        double rainRange = ExitFlareSmokeMesh.effectiveMaxRange(12, 192.0F, 1.0F);
        double denseFogRange = ExitFlareSmokeMesh.effectiveMaxRange(12, 48.0F, 0.0F);
        require(rainRange < clearRange * 0.8,
                "Expected rain to shorten visibility: clear=" + clearRange + ", rain=" + rainRange);
        require(denseFogRange < 46.0,
                "Expected dense fog to cap flare range: denseFogRange=" + denseFogRange);

        float nearHaze = ExitFlareSmokeMesh.hazeStrength(20.0, clearRange, 0.0F);
        float farHaze = ExitFlareSmokeMesh.hazeStrength(95.0, clearRange, 0.0F);
        float rainHaze = ExitFlareSmokeMesh.hazeStrength(55.0, rainRange, 1.0F);
        require(nearHaze < 0.05F, "Unexpected near haze: " + nearHaze);
        require(farHaze > 0.55F && farHaze <= 0.88F, "Unexpected far haze blend: " + farHaze);
        require(rainHaze > 0.50F, "Expected stronger haze in heavy rain: " + rainHaze);
    }

    private static void testWrapContinuityAt1200Seconds() {
        List<ExitFlareSmokeMesh.Puff> start = ExitFlareSmokeMesh.buildPuffs(
                35.0, 4.0, -25.0, 0.0, 9999L, ExitFlareSmokeMesh.MAX_RANGE);
        List<ExitFlareSmokeMesh.Puff> wrap = ExitFlareSmokeMesh.buildPuffs(
                35.0, 4.0, -25.0, 1200.0, 9999L, ExitFlareSmokeMesh.MAX_RANGE);
        require(start.size() == wrap.size(), "Puff count changed across 1200s time wrap");
        for (int i = 0; i < start.size(); i++) {
            ExitFlareSmokeMesh.Puff a = start.get(i);
            ExitFlareSmokeMesh.Puff b = wrap.get(i);
            require(a.variant() == b.variant(), "Variant mismatch across wrap at index " + i);
            require(Math.abs(a.x() - b.x()) < 1e-6 && Math.abs(a.y() - b.y()) < 1e-6 && Math.abs(a.z() - b.z()) < 1e-6,
                    "Position discontinuity across 1200s wrap at variant " + a.variant());
            require(Math.abs(a.alpha() - b.alpha()) <= 1, "Alpha discontinuity across 1200s wrap");
        }
    }

    private static void testNearCameraFade() {
        // Standing right on top of the canister should fade the immediate core puff to avoid blinding the player.
        List<ExitFlareSmokeMesh.Puff> inside = ExitFlareSmokeMesh.buildPuffs(
                0.0, 0.20, 0.0, 5.0, 42L, ExitFlareSmokeMesh.MAX_RANGE);
        for (ExitFlareSmokeMesh.Puff puff : inside) {
            if (puff.variant() == 0) {
                throw new AssertionError("Core puff did not fade out when camera is inside it: alpha=" + puff.alpha());
            }
        }
    }

    private static void testBeyondMaxRangeProducesNoPuffs() {
        List<ExitFlareSmokeMesh.Puff> tooFar = ExitFlareSmokeMesh.buildPuffs(
                600.0, 0.0, 0.0, 10.0, 1L, ExitFlareSmokeMesh.MAX_RANGE);
        require(tooFar.isEmpty(), "Expected no puffs beyond max range");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
