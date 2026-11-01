package com.example.examplemod.client;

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
                int barLeft = FieldHudLayout.hotbarLeft(canvasWidth, 9);
                int barRight = barLeft + 9 * FieldHudLayout.SLOT_WIDTH;
                require(barLeft > FieldHudLayout.MARGIN + FieldHudLayout.VITALS_WIDTH + 24,
                        "Vitals overlap the centered slot ribbon");
                require(barRight < canvasWidth - FieldHudLayout.MARGIN,
                        "Slot ribbon crosses the right edge");
                int progressBottom = canvasHeight - FieldHudLayout.PROGRESS_BOTTOM;
                int barTop = canvasHeight - FieldHudLayout.MARGIN - FieldHudLayout.HOTBAR_HEIGHT;
                require(progressBottom <= barTop - 10, "Progress panel overlaps slots");
                int airTop = FieldHudLayout.vitalsTop(canvasHeight, true);
                require(airTop + 77 == canvasHeight - FieldHudLayout.MARGIN,
                        "Air row must keep the vitals baseline");
                // Four simultaneous contamination channels plus a notification must fit.
                require(airTop - (4 * 23 + 3 * 5 + 8) - 16 - 66 > 40,
                        "Contamination stack leaves no notification space");
                float pixelScale = scale * guiScale;
                if (previousPixelScale > 0) {
                    require(Math.abs(pixelScale - previousPixelScale) < 0.02F,
                            "GUI scale changes the physical HUD size");
                }
                previousPixelScale = pixelScale;
                // Effects own the top-right corner (no blowout shelter badge
                // reserves space there); a bottom-anchored column must stay visible
                // with many effects.
                for (int effectTop : new int[]{FieldHudLayout.MARGIN, FieldHudLayout.MARGIN + 32,
                        canvasHeight - 45}) {
                    StatusEffectLayout.Grid grid = StatusEffectLayout.grid(
                            canvasWidth, canvasHeight, effectTop, 60, 33);
                    for (int effect = 0; effect < 33; effect++) {
                        require(grid.right(effect) - 60 >= FieldHudLayout.MARGIN,
                                "Status effects cross the left screen edge");
                        require(grid.right(effect) <= canvasWidth - FieldHudLayout.MARGIN,
                                "Status effects cross the right screen edge");
                        require(grid.top(effect) >= FieldHudLayout.MARGIN,
                                "Status effects cross the top screen edge");
                        require(grid.top(effect) + StatusEffectLayout.ICON_SIZE
                                        <= canvasHeight - FieldHudLayout.PROGRESS_BOTTOM,
                                "Status effects overlap bottom instruments");
                    }
                }
            }
        }
        require(StatusEffectLayout.duration(1, false).equals("00:01"), "Sub-second countdown rounds down");
        require(StatusEffectLayout.duration(1200, false).equals("01:00"), "Minute boundary is incorrect");
        require(StatusEffectLayout.duration(1201, false).equals("01:01"), "Minute rollover is incorrect");
        require(StatusEffectLayout.duration(-1, true).equals("∞"), "Infinite duration is not preserved");
        require(StatusEffectLayout.duration(Integer.MAX_VALUE, false).equals("1789569:43"),
                "Long duration overflows");
        System.out.println("Field HUD layout: 48 resolution/GUI scale combinations passed");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
