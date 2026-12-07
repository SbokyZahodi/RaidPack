package com.example.examplemod.client;

/**
 * Offline checks for the PDA display placement. The screen and the 3D device
 * read the same layout, so these numbers guard against the interface drifting
 * off the device display at another aspect ratio or GUI scale.
 */
public final class PdaScreenLayoutTest {
    private PdaScreenLayoutTest() {
    }

    public static void main(String[] args) {
        PdaScreenLayout widescreen = PdaScreenLayout.compute(1920.0F, 1080.0F);
        requireClose(widescreen.scale(), 1.40F, "16:9 scale reserves space for the authored case");
        requireClose(widescreen.screenWidth(), 1920.0F * PdaScreenLayout.SCREEN_FILL,
                "16:9 display width");
        requireClose(widescreen.screenHeight(), 1080.0F * PdaScreenLayout.SCREEN_FILL,
                "16:9 display height");
        requireClose(widescreen.originX(), 1920.0F * 0.15F, "16:9 side margin");
        requireClose(widescreen.originY(), 1080.0F * 0.13F, "16:9 top margin");
        requireClose(1080.0F - widescreen.screenBottom(), 1080.0F * 0.17F,
                "16:9 display leaves room for the hands");
        requireClose(widescreen.screenWidth() / widescreen.screenHeight(), 16.0F / 9.0F,
                "display always keeps the design aspect");

        PdaScreenLayout ultrawide = PdaScreenLayout.compute(5120.0F, 1440.0F);
        requireClose(ultrawide.scale(), 1440.0F * PdaScreenLayout.SCREEN_FILL / 540.0F,
                "ultrawide is limited by height");
        requireClose(ultrawide.originX(),
                (5120.0F - ultrawide.screenWidth()) * 0.5F, "ultrawide stays centred");
        requireClose(ultrawide.originX() + ultrawide.screenWidth() * 0.5F, 2560.0F,
                "ultrawide centre is the window centre");
        require(ultrawide.originX() > widescreen.originX(), "ultrawide has wider margins");

        PdaScreenLayout narrow = PdaScreenLayout.compute(1024.0F, 768.0F);
        requireClose(narrow.scale(), 1024.0F * PdaScreenLayout.SCREEN_FILL / 960.0F,
                "4:3 is limited by width");
        requireClose(narrow.originX(), 1024.0F * 0.15F, "4:3 side margin");
        require(narrow.originY() > 0.0F, "4:3 keeps the display inside the window");
        require(narrow.screenBottom() < 768.0F, "4:3 display bottom inside the window");
        requireClose(narrow.screenHeight() / narrow.screenWidth(), 9.0F / 16.0F,
                "4:3 display keeps the design aspect");

        require(PdaScreenLayout.compute(0.0F, 0.0F).scale() > 0.0F,
                "degenerate window sizes stay finite");

        requireClose(PdaDeviceProjection.HALF_WIDTH / PdaDeviceProjection.HALF_HEIGHT,
                PdaScreenLayout.DISPLAY_WIDTH / (float) PdaScreenLayout.DISPLAY_HEIGHT,
                "cropped glass preserves the UI aspect ratio, without stretching text");
        for (PdaScreenLayout layout : new PdaScreenLayout[]{widescreen, ultrawide, narrow}) {
            requireClose((layout.displayLeft() - layout.originX()) / layout.scale(), 32,
                    "left empty canvas gutter excluded from the glass");
            requireClose((layout.displayTop() - layout.originY()) / layout.scale(), 36,
                    "top empty canvas gutter excluded from the glass");
            requireClose((layout.screenRight() - layout.displayRight()) / layout.scale(), 32,
                    "right empty canvas gutter excluded from the glass");
            requireClose((layout.screenBottom() - layout.displayBottom()) / layout.scale(), 26,
                    "bottom empty canvas gutter excluded from the glass");
        }

        // Project the actual moving glass, then cast the mouse ray back.
        // Covers perspective division, tilt, handedness and GUI scaling.
        for (float[] size : new float[][]{{1920,1080},{960,540},{640,360},{5120,1440},{1024,768},{800,1200}}) {
            for (boolean right : new boolean[]{true, false}) {
                PdaDeviceMotion motion = new PdaDeviceMotion();
                motion.show();
                for (int tick = 0; tick < 30; tick++, motion.tick()) {
                    PdaDeviceProjection frame = new PdaDeviceProjection(size[0], size[1], motion.sample(.35F), right);
                    for (float[] point : new float[][]{{32,36},{928,514},{480,270},{140,50},{918,454},{40,486}}) {
                        float modelX = (point[0] - PdaScreenLayout.DISPLAY_LEFT) / PdaDeviceProjection.DESIGN_PER_UNIT
                                - PdaDeviceProjection.HALF_WIDTH;
                        float modelY = PdaDeviceProjection.HALF_HEIGHT
                                - (point[1] - PdaScreenLayout.DISPLAY_TOP) / PdaDeviceProjection.DESIGN_PER_UNIT;
                        var projected = new org.joml.Vector4f(modelX,modelY,PdaDeviceProjection.GLASS_Z,1)
                                .mul(frame.model).mul(frame.projection);
                        projected.div(projected.w);
                        float px = (projected.x + 1) * size[0] / 2;
                        float py = (1 - projected.y) * size[1] / 2;
                        var hit = frame.mouse(px, py, size[0], size[1]);
                        requireClose(hit.x, point[0], "cropped glass perspective mouse X");
                        requireClose(hit.y, point[1], "cropped glass perspective mouse Y");
                    }
                }
            }
        }

        System.out.println("PDA screen layout: aspect, margins and 3D alignment verified");
    }

    private static void requireClose(float actual, float expected, String message) {
        require(Math.abs(actual - expected) < 0.05F,
                message + " (expected " + expected + ", got " + actual + ")");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
