package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

/**
 * Shared visual language for the Project Y front end: the inventory's worn
 * graphite material on the still Project Y backdrop, with amber reserved for
 * the way into the Zone.
 *
 * <p>Mostly {@link GuiGraphics} geometry: a screen can draw a whole layer of
 * panels and then its labels without touching the batch order. The action plates
 * borrow the inventory's worn material and amber grain from the character screen.
 */
final class ProjectYMenuArt {
    static final int TEXT = 0xFFF4F0E7;
    static final int MUTED = 0xFFAEB9B5;
    static final int DIM = 0xFF7F9290;
    static final int AMBER = 0xFFE7B675;
    static final int ON_AMBER = 0xFF1B241F;
    static final int DANGER = 0xFFE6836E;
    static final int DANGER_HOVER = 0xFFFFA591;
    static final int DISABLED_TEXT = 0xFF6E7C78;

    /** The one accent that means "this is the way into the Zone". */
    private static final int AMBER_FILL = 0xFFE5B565;
    private static final int AMBER_FILL_HOVER = 0xFFF2C675;
    /** Amber enamel grain shared with the character screen's primary action. */
    static final ResourceLocation AMBER_GRAIN = new ResourceLocation(
            ExampleMod.MODID, "textures/gui/characters/amber_grain.png");

    /** Menu action plates: the field material, scaled down to the button footprint. */
    private static final int BUTTON_RADIUS = 4;
    private static final int MATERIAL_EDGE = 16;
    private static final int HOVER_WASH = 0x18F4F0E7;
    private static final int DANGER_HOVER_WASH = 0x24DC7A63;
    private static final int DANGER_EDGE = 0x99A8584C;
    private static final int BUTTON_SHADOW = 0x48000000;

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
        background(graphics, width, height, BACKGROUND, false, false);
    }

    /** Main title backdrop: softer global wash so the right-hand artwork stays vivid, with a left scrim for the nav column. */
    static void titleBackground(GuiGraphics graphics, int width, int height) {
        background(graphics, width, height, BACKGROUND, false, true);
    }

    /** Clean autumn compound from the approved character-selection concept. */
    static void characterSelectionBackground(GuiGraphics graphics, int width, int height) {
        background(graphics, width, height, CHARACTER_BACKGROUND, true, false);
    }

    private static void background(GuiGraphics graphics, int width, int height,
                                   ResourceLocation texture, boolean characterSelection, boolean titleMenu) {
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
            SmoothGuiTextures.draw(graphics, texture, 1.0F, () ->
                    graphics.blit(texture, 0, 0, 0, 0, 0, IMAGE_WIDTH, IMAGE_HEIGHT, IMAGE_WIDTH, IMAGE_HEIGHT));
        } finally {
            graphics.pose().popPose();
        }
        graphics.flush();
        if (characterSelection) {
            // Keep the courtyard centre atmospheric while grounding the header and bottom actions.
            graphics.fill(0, 0, width, height, 0x1E080D10);
            graphics.fillGradient(0, 0, width, Math.round(height * 0.30F), 0x8C060B0D, 0x00060B0D);
            graphics.fillGradient(0, Math.round(height * 0.62F), width, height, 0x00060B0D, 0xBC060B0D);
        } else if (titleMenu) {
            // Left-side scrim lifts the logo and navigation off the autumn foliage while keeping the stalker crisp.
            graphics.fill(0, 0, width, height, 0x24080D10);
            horizontalFade(graphics, 0, 0, Math.round(width * 0.52F), height, 0xA4060B0D, 0x00060B0D);
            graphics.fillGradient(0, 0, width, height / 5, 0x58060B0D, 0x00060B0D);
            graphics.fillGradient(0, height * 3 / 4, width, height, 0x00060B0D, 0x90060B0D);
        } else {
            vignette(graphics, width, height, 0x4A080D10, 0x88060B0D, 0xB0060B0D);
        }
    }

    static void horizontalFade(GuiGraphics graphics, int left, int top, int right, int bottom,
                               int leftColor, int rightColor) {
        graphics.flush();
        Matrix4f matrix = graphics.pose().last().pose();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        float la = ((leftColor >>> 24) & 0xFF) / 255.0F;
        float lr = ((leftColor >>> 16) & 0xFF) / 255.0F;
        float lg = ((leftColor >>> 8) & 0xFF) / 255.0F;
        float lb = (leftColor & 0xFF) / 255.0F;
        float ra = ((rightColor >>> 24) & 0xFF) / 255.0F;
        float rr = ((rightColor >>> 16) & 0xFF) / 255.0F;
        float rg = ((rightColor >>> 8) & 0xFF) / 255.0F;
        float rb = (rightColor & 0xFF) / 255.0F;

        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        buffer.vertex(matrix, left, top, 0).color(lr, lg, lb, la).endVertex();
        buffer.vertex(matrix, left, bottom, 0).color(lr, lg, lb, la).endVertex();
        buffer.vertex(matrix, right, bottom, 0).color(rr, rg, rb, ra).endVertex();
        buffer.vertex(matrix, right, top, 0).color(rr, rg, rb, ra).endVertex();
        BufferUploader.drawWithShader(buffer.end());
        RenderSystem.disableBlend();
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

    /** A quiet, untextured plate for a menu action that cannot run right now. */
    private static void disabledPlate(GuiGraphics graphics, int left, int top, int right, int bottom) {
        ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
        modern.setColor(PANEL_DISABLED);
        modern.fillRoundRect(left, top, right, bottom, BUTTON_RADIUS);
        modern.setColor(EDGE_DISABLED);
        modern.setStrokeWidth(0.65F);
        modern.strokeRoundRect(left + 0.5F, top + 0.5F, right - 0.5F, bottom - 0.5F, BUTTON_RADIUS);
    }

    /** The way into the Zone: solid amber enamel, so hover only has to lift the tone. */
    static void primaryButton(GuiGraphics graphics, int left, int top, int right, int bottom,
                              boolean hovered, boolean focused, boolean enabled) {
        if (!enabled) {
            disabledPlate(graphics, left, top, right, bottom);
            return;
        }
        ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
        modern.setColor(BUTTON_SHADOW);
        modern.fillRoundRect(left - 1, top + 2, right + 1, bottom + 3, BUTTON_RADIUS + 1.0F);
        modern.setColor(hovered ? AMBER_FILL_HOVER : AMBER_FILL);
        modern.fillRoundRect(left, top, right, bottom, BUTTON_RADIUS);
        // Keep the enamel from reading as flat plastic; tighter inset covers the body without spilling past corners.
        int grainLeft = left + 2;
        int grainTop = top + 2;
        int grainWidth = right - left - 4;
        int grainHeight = bottom - top - 4;
        if (grainWidth > 0 && grainHeight > 0) {
            SmoothGuiTextures.draw(graphics, AMBER_GRAIN, 0.55F, () ->
                    graphics.blit(AMBER_GRAIN, grainLeft, grainTop, grainWidth, grainHeight,
                            0, 0, 468, 78, 468, 78));
        }
        graphics.flush();
        graphics.fillGradient(left + 2, top + 1, right - 2, bottom - 1,
                hovered ? 0x24FFF9E6 : 0x18FFF5DA, 0x22261604);
        graphics.flush();
        modern.setColor(hovered ? 0x88FFF6DC : 0x48FFF0C8);
        modern.setStrokeWidth(0.75F);
        modern.strokeRoundRect(left + 0.5F, top + 0.5F, right - 0.5F, bottom - 0.5F, BUTTON_RADIUS);
        if (focused) {
            focusRing(graphics, left, top, right, bottom, TEXT);
        }
    }

    /**
     * A secondary menu action on the same worn material as the field screens.
     * Layout, labels, icons and hit areas stay exactly where the screens put them.
     */
    static void menuActionButton(GuiGraphics graphics, int left, int top, int right, int bottom,
                                 boolean hovered, boolean focused, boolean enabled) {
        menuActionButton(graphics, left, top, right, bottom, hovered, focused, enabled, false);
    }

    /** Destructive variant on the same worn material, keeping danger tone on border and hover. */
    static void dangerActionButton(GuiGraphics graphics, int left, int top, int right, int bottom,
                                   boolean hovered, boolean focused, boolean enabled) {
        menuActionButton(graphics, left, top, right, bottom, hovered, focused, enabled, true);
    }

    private static void menuActionButton(GuiGraphics graphics, int left, int top, int right, int bottom,
                                         boolean hovered, boolean focused, boolean enabled, boolean danger) {
        if (!enabled) {
            disabledPlate(graphics, left, top, right, bottom);
            if (focused) {
                focusRing(graphics, left, top, right, bottom, EDGE_DISABLED);
            }
            return;
        }
        ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
        modern.setColor(BUTTON_SHADOW);
        modern.fillRoundRect(left - 1, top + 2, right + 1, bottom + 3, BUTTON_RADIUS + 1.0F);
        modern.setColor(FieldInventoryTheme.PANEL);
        modern.fillRoundRect(left, top, right, bottom, BUTTON_RADIUS);
        FieldInventoryTheme.material(graphics, left, top, right, bottom,
                BUTTON_RADIUS, MATERIAL_EDGE);
        graphics.flush();
        if (hovered) {
            modern.setColor(danger ? DANGER_HOVER_WASH : HOVER_WASH);
            modern.fillRoundRect(left + 1, top + 1, right - 1, bottom - 1, BUTTON_RADIUS - 0.5F);
        }
        int borderColor = danger ? (hovered ? DANGER_HOVER : DANGER_EDGE) : (hovered ? AMBER : EDGE);
        modern.setColor(borderColor);
        modern.setStrokeWidth(hovered ? 0.85F : 0.65F);
        modern.strokeRoundRect(left + 0.5F, top + 0.5F, right - 0.5F, bottom - 0.5F, BUTTON_RADIUS);
        if (focused) {
            focusRing(graphics, left, top, right, bottom, danger ? DANGER_HOVER : AMBER);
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
