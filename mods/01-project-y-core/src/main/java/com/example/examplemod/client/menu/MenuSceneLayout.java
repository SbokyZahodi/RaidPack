package com.example.examplemod.client.menu;

/** Shared physical bounds for the decorative geometry and its rain, in metres. No game world is loaded. */
final class MenuSceneLayout {
    static final Roof CANOPY = new Roof(-9, 10, 3, 13, 3.8F);
    static final Roof WAREHOUSE = new Roof(-25, -10, -48, 2, 5.4F);
    static final Roof WORKSHOP = new Roof(-7, 21, -43, -32, 5.8F);
    static final Roof CONTAINER = new Roof(12, 18, -20, -8, 2.8F);
    static final Roof[] ROOFS = {CANOPY, WAREHOUSE, WORKSHOP, CONTAINER};
    static final float RAIN_TOP = 19;

    private MenuSceneLayout() { }

    static float roofAt(float x, float z) {
        float height = 0;
        for (Roof roof : ROOFS) {
            if (roof.contains(x, z)) height = Math.max(height, roof.height);
        }
        return height;
    }

    /** Absolute time avoids simulation catch-up after a slow frame or returning from another screen. */
    static float rainTip(float x, float z, double seconds, float phase, float speed) {
        // Include the tilted streak's other end in the shelter test.
        float floor = Math.max(roofAt(x, z), roofAt(x + 0.08F, z + 0.025F)) + 0.025F;
        float span = RAIN_TOP - floor;
        return floor + span * (float) wrap(phase - seconds * speed / span);
    }

    static double wrap(double value) {
        return value - Math.floor(value);
    }

    /** Fit to a bounded framebuffer without changing the window's aspect ratio. */
    static Size targetSize(int width, int height) {
        width = Math.max(1, width);
        height = Math.max(1, height);
        double scale = Math.min(1, Math.min(1600.0 / width, 900.0 / height));
        return new Size(Math.max(1, (int) Math.round(width * scale)),
                Math.max(1, (int) Math.round(height * scale)));
    }

    record Roof(float minX, float maxX, float minZ, float maxZ, float height) {
        boolean contains(float x, float z) {
            return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
        }
    }

    record Size(int width, int height) { }
}
