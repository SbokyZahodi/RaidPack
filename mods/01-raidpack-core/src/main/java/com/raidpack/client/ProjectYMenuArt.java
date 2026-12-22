package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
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
    static final int TEXT = FieldInventoryTheme.TEXT;
    static final int MUTED = FieldInventoryTheme.MUTED;
    static final int DIM = FieldInventoryTheme.DIM;
    static final int AMBER = FieldInventoryTheme.ACCENT;
    static final int ON_AMBER = 0xFF15120E;
    static final int DANGER = 0xFFE6836E;
    static final int DANGER_HOVER = 0xFFFFA591;
    static final int DISABLED_TEXT = 0xFF66696E;

    /** The one accent that means "this is the way into the Zone". */
    private static final int AMBER_FILL = 0xFFEFA534;
    private static final int AMBER_FILL_HOVER = 0xFFFFBE55;
    /** Amber enamel grain shared with the character screen's primary action. */
    static final ResourceLocation AMBER_GRAIN = new ResourceLocation(
            ExampleMod.MODID, "textures/gui/characters/amber_grain.png");

    /** Menu action plates: the shared obsidian material, scaled down to the button footprint. */
    private static final int BUTTON_RADIUS = 4;
    private static final int MATERIAL_EDGE = 16;
    private static final int HOVER_WASH = 0x2A3A2B14;
    private static final int DANGER_HOVER_WASH = 0x28DC7A63;
    private static final int DANGER_EDGE = 0x99A8584C;
    private static final int BUTTON_SHADOW = 0x4C000000;

    /** State lives in the panel fill; amber only ever means primary or selected. */
    private static final int PANEL = 0xC60F1012;
    private static final int PANEL_HOVER = 0xE61D1A15;
    private static final int PANEL_SELECTED = 0xE0362612;
    private static final int PANEL_PLATE = 0xB40C0D0F;
    private static final int PANEL_DISABLED = 0xD8090A0B;

    private static final int EDGE = 0x8E4E5258;
    private static final int EDGE_HOVER = 0xCCA8ACB2;
    private static final int EDGE_DISABLED = 0x5C35383E;

    /** The same still the Project Y Forge early-loading agent draws behind its progress bar. */
    private static final ResourceLocation BACKGROUND = new ResourceLocation(
            ExampleMod.MODID, "textures/gui/project_y_menu_background.png");
    private static final ResourceLocation CHARACTER_BACKGROUND = new ResourceLocation(
            ExampleMod.MODID, "textures/gui/project_y_characters_background.png");
    // Native dimensions of the backdrop; UVs must sample the entire asset.
    private static final int IMAGE_WIDTH = 1672;
    private static final int IMAGE_HEIGHT = 941;

    // Gentle backdrop micro-parallax and screen-switch cross-fade.
    private static final float PARALLAX_MAX_PX = 1.8F;
    private static final float PARALLAX_OVERSCAN = 1.008F;
    private static final float PARALLAX_FOLLOW_RATE = 3.5F;
    private static final float CROSSFADE_DURATION_SEC = 0.19F;
    private static final UiAnim.FrameClock BACKDROP_CLOCK = new UiAnim.FrameClock();
    private static ResourceLocation activeBackdropTexture;
    private static ResourceLocation previousBackdropTexture;
    private static float crossfadeProgress = 1.0F;
    private static float parallaxNormX;
    private static float parallaxNormY;

    private ProjectYMenuArt() {}

    /** Fills the window with the still Project Y backdrop and its readability vignette. */
    static void background(GuiGraphics graphics, int width, int height) {
        background(graphics, width, height, BACKGROUND, false, false, -1, -1);
    }

    /** Main title backdrop: softer global wash so the right-hand artwork stays vivid, with a left scrim for the nav column. */
    static void titleBackground(GuiGraphics graphics, int width, int height) {
        titleBackground(graphics, width, height, -1, -1);
    }

    /** Main title backdrop with gentle cursor micro-parallax. */
    static void titleBackground(GuiGraphics graphics, int width, int height, int mouseX, int mouseY) {
        background(graphics, width, height, BACKGROUND, false, true, mouseX, mouseY);
    }

    /** Clean autumn compound from the approved character-selection concept. */
    static void characterSelectionBackground(GuiGraphics graphics, int width, int height) {
        characterSelectionBackground(graphics, width, height, -1, -1);
    }

    /** Character selection backdrop with subtle micro-parallax and smooth cross-fade from the title screen. */
    static void characterSelectionBackground(GuiGraphics graphics, int width, int height, int mouseX, int mouseY) {
        background(graphics, width, height, CHARACTER_BACKGROUND, true, false, mouseX, mouseY);
    }

    private static void background(GuiGraphics graphics, int width, int height,
                                   ResourceLocation texture, boolean characterSelection, boolean titleMenu,
                                   int mouseX, int mouseY) {
        float dt = BACKDROP_CLOCK.step();
        if (activeBackdropTexture == null) {
            activeBackdropTexture = texture;
            previousBackdropTexture = null;
            crossfadeProgress = 1.0F;
        } else if (!activeBackdropTexture.equals(texture)) {
            previousBackdropTexture = activeBackdropTexture;
            activeBackdropTexture = texture;
            crossfadeProgress = 0.0F;
        } else if (crossfadeProgress < 1.0F) {
            crossfadeProgress = Math.min(1.0F, crossfadeProgress + dt / CROSSFADE_DURATION_SEC);
            if (crossfadeProgress >= 1.0F) {
                previousBackdropTexture = null;
            }
        }

        boolean useParallax = (titleMenu || characterSelection) && mouseX >= 0 && mouseY >= 0 && width > 0 && height > 0;
        float targetX = useParallax ? UiAnim.clamp((mouseX / (float) width - 0.5F) * 2.0F, -1.0F, 1.0F) : 0.0F;
        float targetY = useParallax ? UiAnim.clamp((mouseY / (float) height - 0.5F) * 2.0F, -1.0F, 1.0F) : 0.0F;
        parallaxNormX = UiAnim.approach(parallaxNormX, targetX, dt, PARALLAX_FOLLOW_RATE, 0.0005F);
        parallaxNormY = UiAnim.approach(parallaxNormY, targetY, dt, PARALLAX_FOLLOW_RATE, 0.0005F);

        float overscan = (titleMenu || characterSelection) ? PARALLAX_OVERSCAN : 1.0F;
        float scale = Math.max(width / (float) IMAGE_WIDTH, height / (float) IMAGE_HEIGHT) * overscan;
        float drawWidth = IMAGE_WIDTH * scale;
        float drawHeight = IMAGE_HEIGHT * scale;
        float shiftX = (titleMenu || characterSelection) ? -parallaxNormX * Math.min(PARALLAX_MAX_PX, width * 0.0035F) : 0.0F;
        float shiftY = (titleMenu || characterSelection) ? -parallaxNormY * Math.min(PARALLAX_MAX_PX * 0.70F, height * 0.0035F) : 0.0F;
        float left = (width - drawWidth) * 0.5F + shiftX;
        float top = (height - drawHeight) * 0.5F + shiftY;
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        graphics.fill(0, 0, width, height, 0xFF070809);
        // Fills and textured blits live in separate batches that draw by first use,
        // so the wash is pushed out before the photo is queued behind it.
        graphics.flush();
        float blend = UiAnim.easeOutCubic(crossfadeProgress);
        if (previousBackdropTexture != null && blend < 0.999F) {
            drawBackdropTexture(graphics, previousBackdropTexture, left, top, scale, 1.0F);
            drawBackdropTexture(graphics, texture, left, top, scale, blend);
        } else {
            drawBackdropTexture(graphics, texture, left, top, scale, 1.0F);
        }
        graphics.flush();
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        if (characterSelection) {
            // Keep the courtyard centre atmospheric while grounding the header and bottom actions.
            graphics.fill(0, 0, width, height, 0x1E060708);
            graphics.fillGradient(0, 0, width, Math.round(height * 0.30F), 0x8C050607, 0x00050607);
            graphics.fillGradient(0, Math.round(height * 0.62F), width, height, 0x00050607, 0xBC050607);
        } else if (titleMenu) {
            // Left-side scrim lifts the logo and navigation off the autumn foliage while keeping the stalker crisp.
            graphics.fill(0, 0, width, height, 0x24060708);
            horizontalFade(graphics, 0, 0, Math.round(width * 0.52F), height, 0xA4050607, 0x00050607);
            graphics.fillGradient(0, 0, width, height / 5, 0x58050607, 0x00050607);
            graphics.fillGradient(0, height * 3 / 4, width, height, 0x00050607, 0x90050607);
        } else {
            vignette(graphics, width, height, 0x4A060708, 0x88050607, 0xB0050607);
        }
        graphics.flush();
    }

    private static void drawBackdropTexture(GuiGraphics graphics, ResourceLocation texture,
                                            float left, float top, float scale, float alpha) {
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(left, top, 0);
            graphics.pose().scale(scale, scale, 1);
            // Scale geometry, not the sampled UV rectangle: the latter caused the extreme crop.
            SmoothGuiTextures.draw(graphics, texture, alpha, () ->
                    graphics.blit(texture, 0, 0, 0, 0, 0, IMAGE_WIDTH, IMAGE_HEIGHT, IMAGE_WIDTH, IMAGE_HEIGHT));
        } finally {
            graphics.pose().popPose();
        }
    }

    static void horizontalFade(GuiGraphics graphics, int left, int top, int right, int bottom,
                               int leftColor, int rightColor) {
        Matrix4f matrix = graphics.pose().last().pose();
        float la = ((leftColor >>> 24) & 0xFF) / 255.0F;
        float lr = ((leftColor >>> 16) & 0xFF) / 255.0F;
        float lg = ((leftColor >>> 8) & 0xFF) / 255.0F;
        float lb = (leftColor & 0xFF) / 255.0F;
        float ra = ((rightColor >>> 24) & 0xFF) / 255.0F;
        float rr = ((rightColor >>> 16) & 0xFF) / 255.0F;
        float rg = ((rightColor >>> 8) & 0xFF) / 255.0F;
        float rb = (rightColor & 0xFF) / 255.0F;

        VertexConsumer consumer = graphics.bufferSource().getBuffer(RenderType.gui());
        consumer.vertex(matrix, left, top, 0.0F).color(lr, lg, lb, la).endVertex();
        consumer.vertex(matrix, left, bottom, 0.0F).color(lr, lg, lb, la).endVertex();
        consumer.vertex(matrix, right, bottom, 0.0F).color(rr, rg, rb, ra).endVertex();
        consumer.vertex(matrix, right, top, 0.0F).color(rr, rg, rb, ra).endVertex();
    }

    private static void vignette(GuiGraphics graphics, int width, int height,
                                 int wash, int topShade, int bottomShade) {
        graphics.fill(0, 0, width, height, wash);
        graphics.fillGradient(0, 0, width, height / 5, topShade, 0x00050607);
        graphics.fillGradient(0, height * 3 / 5, width, height, 0x00050607, bottomShade);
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
        primaryButton(graphics, left, top, right, bottom, hovered ? 1.0F : 0.0F, focused, enabled, 1.0F);
    }

    /** Animated variant supporting smooth hover interpolation and global entrance alpha. */
    static void primaryButton(GuiGraphics graphics, int left, int top, int right, int bottom,
                              float hover, boolean focused, boolean enabled, float alpha) {
        float a = UiAnim.clamp01(alpha);
        if (a <= 0.01F) {
            return;
        }
        if (!enabled) {
            disabledPlate(graphics, left, top, right, bottom, a);
            return;
        }
        float h = UiAnim.clamp01(hover);
        ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
        modern.setColor(UiAnim.scaleAlpha(BUTTON_SHADOW, a));
        modern.fillRoundRect(left - 1, top + 2, right + 1, bottom + 3, BUTTON_RADIUS + 1.0F);
        modern.setColor(UiAnim.scaleAlpha(UiAnim.lerpArgb(AMBER_FILL, AMBER_FILL_HOVER, h), a));
        modern.fillRoundRect(left, top, right, bottom, BUTTON_RADIUS);
        // Keep the enamel from reading as flat plastic; tighter inset covers the body without spilling past corners.
        int grainLeft = left + 2;
        int grainTop = top + 2;
        int grainWidth = right - left - 4;
        int grainHeight = bottom - top - 4;
        if (grainWidth > 0 && grainHeight > 0) {
            SmoothGuiTextures.draw(graphics, AMBER_GRAIN, 0.55F * a, () ->
                    graphics.blit(AMBER_GRAIN, grainLeft, grainTop, grainWidth, grainHeight,
                            0, 0, 468, 78, 468, 78));
        }
        graphics.flush();
        int sheenTop = UiAnim.scaleAlpha(UiAnim.lerpArgb(0x18FFF5DA, 0x26FFF9E6, h), a);
        graphics.fillGradient(left + 2, top + 1, right - 2, bottom - 1,
                sheenTop, UiAnim.scaleAlpha(0x22261604, a));
        graphics.flush();
        modern.setColor(UiAnim.scaleAlpha(UiAnim.lerpArgb(0x48FFF0C8, 0x8EFFF6DC, h), a));
        modern.setStrokeWidth(UiAnim.lerp(0.75F, 0.90F, h));
        modern.strokeRoundRect(left + 0.5F, top + 0.5F, right - 0.5F, bottom - 0.5F, BUTTON_RADIUS);
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        if (focused) {
            focusRing(graphics, left, top, right, bottom, UiAnim.scaleAlpha(TEXT, a));
        }
    }

    /** A quiet, untextured plate for a menu action that cannot run right now (with alpha). */
    private static void disabledPlate(GuiGraphics graphics, int left, int top, int right, int bottom, float alpha) {
        ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
        modern.setColor(UiAnim.scaleAlpha(PANEL_DISABLED, alpha));
        modern.fillRoundRect(left, top, right, bottom, BUTTON_RADIUS);
        modern.setColor(UiAnim.scaleAlpha(EDGE_DISABLED, alpha));
        modern.setStrokeWidth(0.65F);
        modern.strokeRoundRect(left + 0.5F, top + 0.5F, right - 0.5F, bottom - 0.5F, BUTTON_RADIUS);
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /**
     * A secondary menu action on the same worn material as the field screens.
     * Layout, labels, icons and hit areas stay exactly where the screens put them.
     */
    static void menuActionButton(GuiGraphics graphics, int left, int top, int right, int bottom,
                                 boolean hovered, boolean focused, boolean enabled) {
        menuActionButton(graphics, left, top, right, bottom, hovered ? 1.0F : 0.0F, focused, enabled, false, 1.0F);
    }

    static void menuActionButton(GuiGraphics graphics, int left, int top, int right, int bottom,
                                 float hover, boolean focused, boolean enabled, float alpha) {
        menuActionButton(graphics, left, top, right, bottom, hover, focused, enabled, false, alpha);
    }

    /** Destructive variant on the same worn material, keeping danger tone on border and hover. */
    static void dangerActionButton(GuiGraphics graphics, int left, int top, int right, int bottom,
                                   boolean hovered, boolean focused, boolean enabled) {
        menuActionButton(graphics, left, top, right, bottom, hovered ? 1.0F : 0.0F, focused, enabled, true, 1.0F);
    }

    static void dangerActionButton(GuiGraphics graphics, int left, int top, int right, int bottom,
                                   float hover, boolean focused, boolean enabled, float alpha) {
        menuActionButton(graphics, left, top, right, bottom, hover, focused, enabled, true, alpha);
    }

    private static void menuActionButton(GuiGraphics graphics, int left, int top, int right, int bottom,
                                         float hover, boolean focused, boolean enabled, boolean danger, float alpha) {
        float a = UiAnim.clamp01(alpha);
        if (a <= 0.01F) {
            return;
        }
        if (!enabled) {
            disabledPlate(graphics, left, top, right, bottom, a);
            if (focused) {
                focusRing(graphics, left, top, right, bottom, UiAnim.scaleAlpha(EDGE_DISABLED, a));
            }
            return;
        }
        float h = UiAnim.clamp01(hover);
        ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
        modern.setColor(UiAnim.scaleAlpha(BUTTON_SHADOW, a));
        modern.fillRoundRect(left - 1, top + 2, right + 1, bottom + 3, BUTTON_RADIUS + 1.0F);
        modern.setColor(UiAnim.scaleAlpha(FieldInventoryTheme.PANEL, a));
        modern.fillRoundRect(left, top, right, bottom, BUTTON_RADIUS);
        FieldInventoryTheme.material(graphics, left, top, right, bottom,
                BUTTON_RADIUS, MATERIAL_EDGE, 0.90F * a);
        graphics.flush();
        if (h > 0.005F) {
            int wash = UiAnim.scaleAlpha(danger ? DANGER_HOVER_WASH : HOVER_WASH, h * a);
            modern.setColor(wash);
            modern.fillRoundRect(left + 1, top + 1, right - 1, bottom - 1, BUTTON_RADIUS - 0.5F);
        }
        int baseBorder = danger ? DANGER_EDGE : EDGE;
        int hoverBorder = danger ? DANGER_HOVER : AMBER;
        int borderColor = UiAnim.scaleAlpha(UiAnim.lerpArgb(baseBorder, hoverBorder, h), a);
        modern.setColor(borderColor);
        modern.setStrokeWidth(UiAnim.lerp(0.65F, 0.85F, h));
        modern.strokeRoundRect(left + 0.5F, top + 0.5F, right - 0.5F, bottom - 0.5F, BUTTON_RADIUS);
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        if (focused) {
            focusRing(graphics, left, top, right, bottom, UiAnim.scaleAlpha(danger ? DANGER_HOVER : AMBER, a));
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
        graphics.fillGradient(left, top, right, bottom, 0x00000000, 0xAA050607);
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
