package com.example.examplemod.client;

/** Device-local input checks; no game, window or graphics context is created. */
public final class PdaCursorTest {
    public static void main(String[] args) {
        PdaCursor cursor = new PdaCursor();
        close(cursor.x(), 480, "initial display center X");
        close(cursor.y(), 275, "initial display center Y");
        cursor.rebase(100, 200);
        cursor.move(110, 196, 2);
        close(cursor.x(), 485, "relative X in design units");
        close(cursor.y(), 273, "relative Y in design units");
        // Rendering/animation samples read the same stable coordinates and
        // never recast a stationary OS pointer onto the moving glass.
        for (int frame = 0; frame < 1000; frame++) {
            close(cursor.x(), 485, "stationary X during repeated render samples");
            close(cursor.y(), 273, "stationary Y during repeated render samples");
        }
        cursor.move(110.25, 196.5, .5F);
        close(cursor.x(), 485.5F, "subpixel movement is preserved");
        close(cursor.y(), 274, "subpixel Y");
        cursor.move(100000, -100000, 1);
        close(cursor.x(), PdaScreenLayout.DISPLAY_RIGHT - PdaCursor.MARGIN, "right glass edge");
        close(cursor.y(), PdaScreenLayout.DISPLAY_TOP + PdaCursor.MARGIN, "top glass edge");
        cursor.move(99999, -99999, 1);
        close(cursor.x(), PdaScreenLayout.DISPLAY_RIGHT - PdaCursor.MARGIN - 1, "immediate reversal at right edge");
        close(cursor.y(), PdaScreenLayout.DISPLAY_TOP + PdaCursor.MARGIN + 1, "immediate reversal at top edge");
        cursor.move(-100000, 100000, 1);
        close(cursor.x(), PdaScreenLayout.DISPLAY_LEFT + PdaCursor.MARGIN, "left glass edge");
        close(cursor.y(), PdaScreenLayout.DISPLAY_BOTTOM - PdaCursor.MARGIN, "bottom glass edge");
        float x = cursor.x(), y = cursor.y();
        cursor.pressed(true);
        cursor.suspend();
        require(!cursor.pressed(), "focus loss must release click feedback");
        cursor.move(200000, -200000, .25F);
        close(cursor.x(), x, "focus regain rebases without a jump");
        close(cursor.y(), y, "focus regain preserves device Y");
        cursor.rebase(300, 300);
        close(cursor.x(), x, "resize baseline must preserve cursor position");
        cursor.move(Double.NaN, Double.POSITIVE_INFINITY, 1);
        cursor.move(310, 310, 0);
        close(cursor.x(), x, "invalid coordinates/scale do not corrupt position");

        // Physical movement has the same gain at different GUI scale levels.
        float expected = -1;
        for (float guiWidth : new float[]{1920, 960, 640, 480}) {
            PdaCursor scaled = new PdaCursor();
            float guiHeight = guiWidth * 1080 / 1920;
            float scale = PdaScreenLayout.compute(guiWidth, guiHeight).scale();
            scaled.rebase(0, 0);
            scaled.move(120 * guiWidth / 1920, 0, scale);
            if (expected < 0) expected = scaled.x();
            close(scaled.x(), expected, "physical movement stays consistent across GUI scales");
        }
        System.out.println("PDA cursor: device-local position, subpixels, four glass edges, immediate reversal, focus/resize rebasing and GUI-scale gain passed; no Minecraft/GLFW started.");
    }

    private static void close(float actual, float expected, String message) {
        require(Math.abs(actual - expected) < .001F, message + ": expected " + expected + ", got " + actual);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
