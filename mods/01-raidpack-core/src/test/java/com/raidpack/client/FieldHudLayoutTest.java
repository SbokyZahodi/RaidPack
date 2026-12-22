package com.raidpack.client;

/** Non-game checks for HUD placement at different resolutions, aspect ratios and GUI scales. */
public final class FieldHudLayoutTest {
    public static void main(String[] args) {
        FieldHudRingShaderTest.run();
        FieldCrosshairTest.run();
        int[][] resolutions = {{1280, 720}, {1920, 1080}, {2560, 1440}, {3440, 1440},
                {3840, 2160}, {1440, 1080}, {1280, 1024}, {800, 600}};
        for (int[] resolution : resolutions) {
            float previousPixelScale = -1;
            for (int guiScale = 1; guiScale <= 6; guiScale++) {
                int width = (int) Math.ceil(resolution[0] / (double) guiScale);
                int height = (int) Math.ceil(resolution[1] / (double) guiScale);
                float scale = FieldHudLayout.scale(width, height);
                int canvasWidth = Math.round(width / scale);
                int canvasHeight = Math.round(height / scale);
                require(canvasWidth >= FieldHudLayout.VITALS_WIDTH + 2 * FieldHudLayout.MARGIN,
                        "Vitals exceed canvas width");
                int airTop = FieldHudLayout.vitalsTop(canvasHeight, true);
                require(airTop + 77 == canvasHeight - FieldHudLayout.MARGIN,
                        "Air row must keep the vitals baseline");
                int ringBottom = ContaminationRings.rowBottom(canvasHeight, true);
                require(ringBottom <= airTop + 66 - 7,
                        "Contamination rings overlap the air bar");
                require(canvasWidth >= ContaminationRings.rowWidth(ContaminationRings.CHANNEL_COUNT)
                                + 2 * FieldHudLayout.MARGIN,
                        "Four contamination rings exceed canvas width");
                // Contamination rings plus a notification must fit vertically.
                require(ringBottom - ContaminationRings.GAUGE_SIZE - 16 - 66 > 40,
                        "Contamination row leaves no notification space");
                float pixelScale = scale * guiScale;
                if (previousPixelScale > 0) {
                    require(Math.abs(pixelScale - previousPixelScale) < 0.02F,
                            "GUI scale changes the physical HUD size");
                }
                previousPixelScale = pixelScale;
            }
        }
        require(StatusEffectLayout.duration(1, false).equals("00:01"), "Sub-second countdown rounds down");
        require(StatusEffectLayout.duration(1200, false).equals("01:00"), "Minute boundary is incorrect");
        require(StatusEffectLayout.duration(1201, false).equals("01:01"), "Minute rollover is incorrect");
        require(StatusEffectLayout.duration(-1, true).equals("∞"), "Infinite duration is not preserved");
        require(StatusEffectLayout.duration(Integer.MAX_VALUE, false).equals("1789569:43"),
                "Long duration overflows");
        require(ContaminationRings.segmentFraction(0, 0, ContaminationRings.INFECTION_TIERS) == 0.0F,
                "Zero dose must leave first tier empty");
        require(Math.abs(ContaminationRings.segmentFraction(100, 0, ContaminationRings.INFECTION_TIERS) - 0.5F) < 0.001F,
                "Half of safe infection tier must fill half of first segment");
        require(ContaminationRings.segmentFraction(199, 1, ContaminationRings.INFECTION_TIERS) == 0.0F,
                "Below damage threshold must not spill into second segment");
        require(ContaminationRings.segmentFraction(400, 1, ContaminationRings.INFECTION_TIERS) == 1.0F,
                "Tier 2 boundary must fill second segment");
        float smoothed = ContaminationRings.stepSmooth(0.0F, 200.0F, 0.016F);
        require(smoothed > 0.0F && smoothed < 200.0F,
                "Value smoothing must advance smoothly without snapping");
        require(ContaminationRings.stepSmooth(0.4F, 0.0F, 0.016F) == 0.0F,
                "Cleared value below settle epsilon must finish at zero");
        require(StatusEffectHud.isWatchEffectId("effect.raidpack.healing")
                        && StatusEffectHud.isWatchEffectId("effect.raidpack.prophylaxis")
                        && StatusEffectHud.isWatchEffectId("effect.raidpack.meal_hearty")
                        && StatusEffectHud.isWatchEffectId("effect.raidpack.mutagen_mobility")
                        && StatusEffectHud.isWatchEffectId("effect.minecraft.speed"),
                "Watch must show mod effects and stimulant speed");
        require(!StatusEffectHud.isWatchEffectId("effect.minecraft.haste")
                        && !StatusEffectHud.isWatchEffectId("effect.minecraft.mining_fatigue")
                        && !StatusEffectHud.isWatchEffectId("effect.minecraft.weakness")
                        && !StatusEffectHud.isWatchEffectId("effect.minecraft.slowness")
                        && !StatusEffectHud.isWatchEffectId("effect.minecraft.nausea"),
                "Watch must hide vanilla effects like haste, fatigue, weakness, slowness and nausea");
        System.out.println("Field HUD layout: 48 resolution/GUI scale combinations passed");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
