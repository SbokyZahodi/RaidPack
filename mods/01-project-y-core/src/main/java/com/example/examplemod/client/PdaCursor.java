package com.example.examplemod.client;

/** A pointer on the display itself; device motion never changes its hit position. */
final class PdaCursor {
    static final float MARGIN = 8;
    private double x = (PdaScreenLayout.DISPLAY_LEFT + PdaScreenLayout.DISPLAY_RIGHT) * .5;
    private double y = (PdaScreenLayout.DISPLAY_TOP + PdaScreenLayout.DISPLAY_BOTTOM) * .5;
    private double previousX, previousY;
    private boolean sampled, pressed;

    float x() { return (float) x; }
    float y() { return (float) y; }
    boolean pressed() { return pressed; }
    void pressed(boolean value) { pressed = value; }

    void rebase(double rawX, double rawY) {
        previousX = rawX;
        previousY = rawY;
        sampled = Double.isFinite(rawX) && Double.isFinite(rawY);
    }

    void move(double rawX, double rawY, float layoutScale) {
        if (!Double.isFinite(rawX) || !Double.isFinite(rawY)) return;
        if (sampled && Float.isFinite(layoutScale) && layoutScale > 0) {
            x = clamp(x + (rawX - previousX) / layoutScale,
                    PdaScreenLayout.DISPLAY_LEFT + MARGIN, PdaScreenLayout.DISPLAY_RIGHT - MARGIN);
            y = clamp(y + (rawY - previousY) / layoutScale,
                    PdaScreenLayout.DISPLAY_TOP + MARGIN, PdaScreenLayout.DISPLAY_BOTTOM - MARGIN);
        }
        rebase(rawX, rawY);
    }

    /** Focus/scale changes must not turn a new native position into a mouse jump. */
    void suspend() {
        sampled = false;
        pressed = false;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
