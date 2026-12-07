package com.example.examplemod.client;

/** Non-game checks for the tall, thin reticle geometry at different resolutions. */
final class FieldCrosshairTest {
    private FieldCrosshairTest() {
    }

    static void run() {
        for (int width : new int[]{800, 1280, 1920, 2560, 3440, 3840, 7680}) {
            FieldCrosshair.Geometry geometry = FieldCrosshair.geometry(width);
            require(geometry.thickness() >= 2, "Crosshair strokes must stay at least two pixels thick");
            require(geometry.dash() > geometry.thickness(), "Dashes must read as strokes, not dots");
            require(geometry.gap() >= geometry.dash(), "The centre gap must stay wider than a dash");
            require(geometry.span() == 2 * geometry.dash() + geometry.gap(),
                    "Span must match the two dashes and the centre gap");
            float share = geometry.span() / (float) width;
            require(share > 0.012F && share < 0.018F,
                    "Crosshair must keep a small constant share of the screen width");
        }
        FieldCrosshair.Geometry reference = FieldCrosshair.geometry(FieldCrosshair.REFERENCE_WIDTH);
        require(reference.thickness() == 2 && reference.dash() == 8 && reference.gap() == 12,
                "Reference 1920 width must keep the authored 2/8/12 reticle");
        checkProjection();
        System.out.println("Field crosshair: 2 px strokes, 8 px dashes and a 12 px gap at 1920,"
                + " with a small constant screen share up to 7680; no game or GL context.");
    }

    private static void checkProjection() {
        var centered = FieldCrosshair.offset(0, 0, 1, 1920, 1080);
        require(centered.x() == 0 && centered.y() == 0,
                "A forward barrel stays in the centre");
        var rightUp = FieldCrosshair.offset(0.01F, 0.01F, 1, 1920, 1080);
        var leftDown = FieldCrosshair.offset(-0.01F, -0.01F, 1, 1920, 1080);
        require(Math.abs(rightUp.x() - 9.6F) < 0.00001F && Math.abs(rightUp.y() + 5.4F) < 0.00001F,
                "Small barrel movements must be projected exactly without attenuation");
        require(rightUp.x() > 0 && rightUp.y() < 0, "Projection must follow the barrel right/up");
        require(rightUp.x() == -leftDown.x() && rightUp.y() == -leftDown.y(),
                "Both sway directions must have identical amplitude");
        var homogeneous = FieldCrosshair.offset(0.02F, 0.02F, 2, 1920, 1080);
        require(rightUp.equals(homogeneous), "Perspective division must use clip W");
        var fourK = FieldCrosshair.offset(0.01F, 0.01F, 1, 3840, 2160);
        require(fourK.x() == 2 * rightUp.x() && fourK.y() == 2 * rightUp.y(),
                "Sway must keep its screen share at higher resolutions");
        var leftEdge = FieldCrosshair.offset(-1, 0, 1, 1920, 1080);
        var rightEdge = FieldCrosshair.offset(1, 0, 1, 1920, 1080);
        var topEdge = FieldCrosshair.offset(0, 1, 1, 1920, 1080);
        var bottomEdge = FieldCrosshair.offset(0, -1, 1, 1920, 1080);
        require(leftEdge.x() == -960 && rightEdge.x() == 960
                        && topEdge.y() == -540 && bottomEdge.y() == 540,
                "Barrel directions at the four viewport edges must reach those edges");
        var offscreen = FieldCrosshair.offset(-2, 3, 1, 1920, 1080);
        require(offscreen.x() == -1920 && offscreen.y() == -1620,
                "A turned sprinting barrel must carry the reticle off-screen without a radial limit");
        var nearSideways = FieldCrosshair.offset(1, 0, 0.000001F, 1920, 1080);
        require(nearSideways != null && nearSideways.x() > 900_000_000,
                "Approaching a sideways barrel must leave the screen, never ease back to the centre");
        var huge = FieldCrosshair.offset(Float.MAX_VALUE, Float.MAX_VALUE, 0.001F, 1920, 1080);
        require(huge == null, "Overflowing projections must be hidden instead of sent to the GPU");
        for (float bad : new float[]{0, -1, Float.NaN, Float.POSITIVE_INFINITY}) {
            require(FieldCrosshair.offset(1, 1, bad, 1920, 1080) == null,
                    "Invalid/behind-camera directions must hide the reticle without resetting to the centre");
        }
        require(FieldCrosshair.offset(Float.NaN, 1, 1, 1920, 1080) == null
                        && FieldCrosshair.offset(1, Float.NEGATIVE_INFINITY, 1, 1920, 1080) == null
                        && FieldCrosshair.offset(1, 1, 1, 0, 1080) == null,
                "Invalid coordinates or framebuffers must hide the reticle");
        System.out.println("Barrel projection: exact direction/perspective, resolution scaling, four screen edges, off-screen travel and rear-facing rejection OK.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
