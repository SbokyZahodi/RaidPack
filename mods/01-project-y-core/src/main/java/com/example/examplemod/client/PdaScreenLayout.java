package com.example.examplemod.client;

/**
 * Shared design-space mapping for the field PDA.
 *
 * <p>The interface no longer fills the whole window: the outer margin is
 * reserved for the 3D device held in the player's hands. {@link #SCREEN_FILL}
 * is the fraction of the shorter window axis the device display may use and
 * {@link #SCREEN_CENTER_Y} shifts the display down so the hands have room
 * below it. Both the screen and {@link PdaDeviceScene} read this class, so the
 * flat interface and the 3D screen plane always agree.</p>
 */
public record PdaScreenLayout(float scale, float originX, float originY) {
    /** Logical design space of the existing PDA interface. */
    public static final int DESIGN_WIDTH = 960;
    public static final int DESIGN_HEIGHT = 540;

    /** Active UI bounds; the unused design-canvas gutters are not device glass. */
    public static final int DISPLAY_LEFT = 32;
    public static final int DISPLAY_TOP = 36;
    public static final int DISPLAY_RIGHT = 928;
    public static final int DISPLAY_BOTTOM = 514;
    public static final int DISPLAY_WIDTH = DISPLAY_RIGHT - DISPLAY_LEFT;
    public static final int DISPLAY_HEIGHT = DISPLAY_BOTTOM - DISPLAY_TOP;

    /** Display size as a fraction of the shorter window axis. */
    public static final float SCREEN_FILL = 0.82F;
    /** Display centre measured from the top of the window. */
    public static final float SCREEN_CENTER_Y = 0.46F;

    public static PdaScreenLayout compute(float width, float height) {
        float safeWidth = Math.max(1.0F, width);
        float safeHeight = Math.max(1.0F, height);
        float scale = Math.min(safeWidth * SCREEN_FILL / DESIGN_WIDTH,
                safeHeight * SCREEN_FILL / DESIGN_HEIGHT);
        float originX = (safeWidth - DESIGN_WIDTH * scale) * 0.5F;
        float originY = safeHeight * SCREEN_CENTER_Y - DESIGN_HEIGHT * scale * 0.5F;
        return new PdaScreenLayout(scale, originX, originY);
    }

    public float screenWidth() {
        return DESIGN_WIDTH * scale;
    }

    public float screenHeight() {
        return DESIGN_HEIGHT * scale;
    }

    public float screenRight() {
        return originX + screenWidth();
    }

    public float screenBottom() {
        return originY + screenHeight();
    }

    public float displayLeft() { return originX + DISPLAY_LEFT * scale; }
    public float displayTop() { return originY + DISPLAY_TOP * scale; }
    public float displayRight() { return originX + DISPLAY_RIGHT * scale; }
    public float displayBottom() { return originY + DISPLAY_BOTTOM * scale; }
    public float displayWidth() { return DISPLAY_WIDTH * scale; }
    public float displayHeight() { return DISPLAY_HEIGHT * scale; }
}
