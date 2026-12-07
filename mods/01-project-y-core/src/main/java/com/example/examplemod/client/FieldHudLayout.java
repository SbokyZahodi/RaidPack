package com.example.examplemod.client;

/** Shared design coordinates for the field HUD, independent of Minecraft's GUI scale. */
public final class FieldHudLayout {
    public static final int MARGIN = 14;
    public static final int VITALS_WIDTH = 166;

    private FieldHudLayout() {
    }

    public static float scale(int guiWidth, int guiHeight) {
        return Math.max(0.01F, Math.min(guiWidth / 872.0F, guiHeight / 491.0F));
    }

    public static int vitalsTop(int screenHeight, boolean showAir) {
        return screenHeight - MARGIN - (showAir ? 77 : 61);
    }
}
