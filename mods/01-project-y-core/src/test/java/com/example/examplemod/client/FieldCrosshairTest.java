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
        System.out.println("Field crosshair: 2 px strokes, 8 px dashes and a 12 px gap at 1920,"
                + " with a small constant screen share up to 7680; no game or GL context.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
