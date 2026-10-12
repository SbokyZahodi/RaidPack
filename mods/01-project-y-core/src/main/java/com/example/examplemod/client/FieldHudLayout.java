package com.example.examplemod.client;

/** Shared design coordinates for the field HUD, independent of Minecraft's GUI scale. */
public final class FieldHudLayout {
    public static final int MARGIN = 14;
    public static final int VITALS_WIDTH = 166;
    public static final int SLOT_WIDTH = 32;
    public static final int HOTBAR_HEIGHT = 34;
    public static final int PROGRESS_BOTTOM = MARGIN + HOTBAR_HEIGHT + 12;

    private FieldHudLayout() {
    }

    public static float scale(int guiWidth, int guiHeight) {
        return Math.max(0.01F, Math.min(guiWidth / 872.0F, guiHeight / 491.0F));
    }

    public static int hotbarLeft(int screenWidth, int slotCount) {
        return (screenWidth - slotCount * SLOT_WIDTH) / 2;
    }

    public static int vitalsTop(int screenHeight, boolean showAir) {
        return screenHeight - MARGIN - (showAir ? 77 : 61);
    }
}
