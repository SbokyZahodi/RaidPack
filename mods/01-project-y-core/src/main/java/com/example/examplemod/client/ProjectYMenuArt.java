package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.mojang.math.Axis;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/**
 * Shared visual language for the Project Y front end: flat graphite panels laid
 * over the still Project Y backdrop, with amber reserved for the way into the Zone.
 *
 * <p>Everything here is plain {@link GuiGraphics} geometry, so a screen can draw
 * a whole layer of panels and then its labels without touching the batch order.
 */
final class ProjectYMenuArt {
    static final int TEXT = 0xFFF4F0E7;
    static final int MUTED = 0xFFAEB9B5;
    static final int DIM = 0xFF7F9290;
    static final int AMBER = 0xFFE7B675;
    static final int ON_AMBER = 0xFF1B241F;
    static final int DANGER = 0xFFDC7A63;
    static final int DANGER_HOVER = 0xFFFF9C86;
    static final int DISABLED_TEXT = 0xFF6E7C78;

    /** The one accent that means "this is the way into the Zone". */
    private static final int AMBER_FILL = 0xFFE5B565;
    private static final int AMBER_FILL_HOVER = 0xFFFFC566;

    /** State lives in the panel fill; amber only ever means primary or selected. */
    private static final int PANEL = 0xC8141B1D;
    private static final int PANEL_HOVER = 0xE81D2628;
    private static final int PANEL_SELECTED = 0xE0352B19;
    private static final int PANEL_PLATE = 0xB0121819;
    private static final int PANEL_DISABLED = 0xD80A0E0F;

    private static final int EDGE = 0x996A7376;
    private static final int EDGE_HOVER = 0xCCBFC9C9;
    private static final int EDGE_DISABLED = 0x60414B4D;

    /** The same still the Project Y Forge early-loading agent draws behind its progress bar. */
    private static final ResourceLocation BACKGROUND = new ResourceLocation(
            ExampleMod.MODID, "textures/gui/project_y_menu_background.png");
    private static final ResourceLocation CHARACTER_BACKGROUND = new ResourceLocation(
            ExampleMod.MODID, "textures/gui/project_y_characters_background.png");
    // Native dimensions of the backdrop; UVs must sample the entire asset.
    private static final int IMAGE_WIDTH = 1672;
    private static final int IMAGE_HEIGHT = 941;

    private ProjectYMenuArt() {}

    /** Fills the window with the still Project Y backdrop and its readability vignette. */
    static void background(GuiGraphics graphics, int width, int height) {
        background(graphics, width, height, BACKGROUND, false);
    }

    /** Clean autumn compound from the approved character-selection concept. */
    static void characterSelectionBackground(GuiGraphics graphics, int width, int height) {
        background(graphics, width, height, CHARACTER_BACKGROUND, true);
    }

    private static void background(GuiGraphics graphics, int width, int height,
                                   ResourceLocation texture, boolean characterSelection) {
        float scale = Math.max(width / (float) IMAGE_WIDTH, height / (float) IMAGE_HEIGHT);
        float drawWidth = IMAGE_WIDTH * scale;
        float drawHeight = IMAGE_HEIGHT * scale;
        float left = (width - drawWidth) * 0.5F;
        float top = (height - drawHeight) * 0.5F;
        graphics.fill(0, 0, width, height, 0xFF080D0E);
        // Fills and textured blits live in separate batches that draw by first use,
        // so the wash is pushed out before the photo is queued behind it.
        graphics.flush();
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(left, top, 0);
            graphics.pose().scale(scale, scale, 1);
            // Scale geometry, not the sampled UV rectangle: the latter caused the extreme crop.
            graphics.blit(texture, 0, 0, 0, 0, 0, IMAGE_WIDTH, IMAGE_HEIGHT, IMAGE_WIDTH, IMAGE_HEIGHT);
        } finally {
            graphics.pose().popPose();
        }
        graphics.flush();
        if (characterSelection) {
            // The clean plate already carries the concept's lighting; retain its atmosphere.
            vignette(graphics, width, height, 0x1C080D10, 0x36060B0D, 0x78060B0D);
        } else {
            vignette(graphics, width, height, 0x4A080D10, 0x88060B0D, 0xB0060B0D);
        }
    }

    private static void vignette(GuiGraphics graphics, int width, int height,
                                 int wash, int topShade, int bottomShade) {
        graphics.fill(0, 0, width, height, wash);
        graphics.fillGradient(0, 0, width, height / 5, topShade, 0x00060B0D);
        graphics.fillGradient(0, height * 3 / 5, width, height, 0x00060B0D, bottomShade);
    }

    /** A flat graphite panel: state tint, one-pixel frame and a lit top edge. */
    private static void panel(GuiGraphics graphics, int left, int top, int right, int bottom,
                              int fill, int edge) {
        graphics.fill(left, top, right, bottom, fill);
        graphics.fill(left, top, right, top + 1, edge);
        graphics.fill(left, bottom - 1, right, bottom, edge);
        graphics.fill(left, top + 1, left + 1, bottom - 1, edge);
        graphics.fill(right - 1, top + 1, right, bottom - 1, edge);
        graphics.fill(left + 1, top + 1, right - 1, top + 2, 0x1AFFFFFF);
    }

    /** The way into the Zone: solid amber, so hover only has to lift the enamel. */
    static void primaryButton(GuiGraphics graphics, int left, int top, int right, int bottom,
                              boolean hovered, boolean focused, boolean enabled) {
        if (!enabled) {
            panel(graphics, left, top, right, bottom, PANEL_DISABLED, EDGE_DISABLED);
            return;
        }
        graphics.fill(left, top, right, bottom, hovered ? AMBER_FILL_HOVER : AMBER_FILL);
        graphics.fill(left, top, right, top + 1, 0x40FFF3DA);
        if (focused) {
            focusRing(graphics, left, top, right, bottom, TEXT);
        }
    }

    static void secondaryButton(GuiGraphics graphics, int left, int top, int right, int bottom,
                                boolean hovered, boolean focused, boolean enabled) {
        int fill = !enabled ? PANEL_DISABLED : hovered ? PANEL_HOVER : PANEL;
        int edge = !enabled ? EDGE_DISABLED : hovered ? AMBER : EDGE;
        panel(graphics, left, top, right, bottom, fill, edge);
        if (focused) {
            focusRing(graphics, left, top, right, bottom, enabled ? AMBER : EDGE_DISABLED);
        }
    }

    static void characterCard(GuiGraphics graphics, int left, int top, int right, int bottom,
                              boolean selected, boolean hovered) {
        int fill = selected ? PANEL_SELECTED : hovered ? PANEL_HOVER : PANEL;
        // Hover is a brighter cut of the panel, never amber: amber stays the selection colour.
        int edge = selected ? AMBER : hovered ? EDGE_HOVER : EDGE;
        panel(graphics, left, top, right, bottom, fill, edge);
    }

    /** A softer panel for text that has to stay readable over the photo. */
    static void infoPlate(GuiGraphics graphics, int left, int top, int right, int bottom) {
        panel(graphics, left, top, right, bottom, PANEL_PLATE, EDGE);
    }

    /** Darkens the foot of a card so a name never has to fight the backdrop. */
    static void nameScrim(GuiGraphics graphics, int left, int top, int right, int bottom) {
        graphics.fillGradient(left, top, right, bottom, 0x00000000, 0xAA050A0B);
    }

    /** Amber chip with a matching tick: the card is the one that is going into the Zone. */
    static void selectionBadge(GuiGraphics graphics, int left, int top) {
        graphics.fill(left, top, left + 18, top + 18, AMBER);
        graphics.pose().pushPose();
        graphics.pose().translate(left + 6.0F, top + 8.0F, 0);
        graphics.pose().mulPose(Axis.ZP.rotationDegrees(45));
        graphics.fill(0, -1, 2, 4, ON_AMBER);
        graphics.pose().mulPose(Axis.ZP.rotationDegrees(-90));
        graphics.fill(0, -1, 8, 1, ON_AMBER);
        graphics.pose().popPose();
    }

    /** A keyboard focus ring, drawn outside the panel so it can never read as hover. */
    private static void focusRing(GuiGraphics graphics, int left, int top, int right, int bottom, int color) {
        graphics.fill(left - 3, top - 3, right + 3, top - 1, color);
        graphics.fill(left - 3, bottom + 1, right + 3, bottom + 3, color);
        graphics.fill(left - 3, top - 1, left - 1, bottom + 1, color);
        graphics.fill(right + 1, top - 1, right + 3, bottom + 1, color);
    }
}
