package com.example.examplemod.client;

/**
 * Screen-pixel geometry of the four-dash field crosshair.
 *
 * <p>Vanilla draws its crosshair sprite in GUI units, so at GUI scale 4 a
 * one-unit stroke is four screen pixels wide and the reticle grows into a fat
 * plus. Project Y draws its own reticle in framebuffer pixels instead: the
 * strokes stay thin at every GUI scale. Sizes scale with the framebuffer width
 * so the reticle keeps the same small share of the screen on other resolutions.
 * </p>
 */
public final class FieldCrosshair {
    /** Framebuffer width the physical sizes below are authored for. */
    public static final int REFERENCE_WIDTH = 1920;
    /** Stroke thickness at the reference width, in screen pixels. */
    public static final int REFERENCE_THICKNESS = 2;
    /** Dash length at the reference width, in screen pixels. */
    public static final int REFERENCE_DASH = 8;
    /** Distance between the inner ends of opposite dashes at the reference width. */
    public static final int REFERENCE_GAP = 12;

    private FieldCrosshair() {
    }

    /** Screen-pixel sizes of one reticle at a given framebuffer width. */
    public record Geometry(int thickness, int dash, int gap) {
        /** Full width from the outer end of one dash to the outer end of the opposite one. */
        public int span() {
            return 2 * dash + gap;
        }
    }

    /** Offset in framebuffer pixels, independent of GUI scale and frame rate. */
    public record Offset(float x, float y) {
    }

    /**
     * Projects the rendered barrel direction without damping or limiting its
     * distance from the screen centre. Off-screen coordinates stay off-screen.
     * Returns null for invalid or rear-facing directions, which must be hidden
     * rather than reflected onto the screen or reset to the centre.
     */
    public static Offset offset(float clipX, float clipY, float clipW, int width, int height) {
        if (width <= 0 || height <= 0 || !Float.isFinite(clipW) || clipW <= 0
                || !Float.isFinite(clipX) || !Float.isFinite(clipY)) {
            return null;
        }
        float x = (float) (clipX / (double) clipW * width * 0.5);
        float y = (float) (-clipY / (double) clipW * height * 0.5);
        return Float.isFinite(x) && Float.isFinite(y) ? new Offset(x, y) : null;
    }

    public static Geometry geometry(int framebufferWidth) {
        float scale = framebufferWidth / (float) REFERENCE_WIDTH;
        int thickness = Math.max(REFERENCE_THICKNESS, Math.round(REFERENCE_THICKNESS * scale));
        int dash = Math.max(thickness + 2, Math.round(REFERENCE_DASH * scale));
        int gap = Math.max(4, Math.round(REFERENCE_GAP * scale));
        return new Geometry(thickness, dash, gap);
    }
}
