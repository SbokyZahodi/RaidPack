package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.simulation.api.Faction;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

import java.util.EnumMap;
import java.util.Map;

/**
 * Compact faction emblems; a dark halo keeps them readable without a HUD card.
 *
 * <p>All four active combat factions share the 128x128 flat-white silhouette
 * language rebuilt by {@code _dev/assets-source/ui/factions/build-faction-icons.py}.</p>
 */
final class FactionHudGlyphs {
    private static final int OUTLINE = 0xE6101415;
    private static final int FRIENDLY_GREEN = 0xFF9AC47E;
    private static final int HUD_SIZE = 20;
    private static final int TEXTURE_SIZE = 128;
    private static final Map<Faction, ResourceLocation> FILL_TEXTURES = new EnumMap<>(Faction.class);
    private static final Map<Faction, ResourceLocation> OUTLINE_TEXTURES = new EnumMap<>(Faction.class);

    static {
        register(Faction.STALKER, "stalker");
        register(Faction.BANDIT, "bandit");
        register(Faction.MILITARY, "military");
        register(Faction.MERCENARY, "mercenary");
    }

    private FactionHudGlyphs() {}

    private static void register(Faction faction, String name) {
        FILL_TEXTURES.put(faction, new ResourceLocation(ExampleMod.MODID, "textures/gui/factions/" + name + ".png"));
        OUTLINE_TEXTURES.put(faction, new ResourceLocation(ExampleMod.MODID, "textures/gui/factions/" + name + "_outline.png"));
    }

    static void draw(GuiGraphics graphics, ExtendedGuiGraphics ui, Faction faction, float x, float y) {
        draw(graphics, ui, faction, x, y, 1.0F);
    }

    static void draw(GuiGraphics graphics, ExtendedGuiGraphics ui, Faction faction, float x, float y, float alpha) {
        float a = UiAnim.clamp01(alpha);
        if (a <= 0.01F) return;
        int baseColor = switch (faction) {
            case STALKER -> FRIENDLY_GREEN;
            case ZOMBIFIED -> 0xFF9BC27A;
            default -> FieldHudArt.AMBER;
        };
        draw(graphics, ui, faction, x, y, UiAnim.scaleAlpha(baseColor, a), UiAnim.scaleAlpha(OUTLINE, a));
    }

    /** Field HUD emblem with a dark halo so it stays legible against bright sky or concrete. */
    static void draw(GuiGraphics graphics, ExtendedGuiGraphics ui, Faction faction, float x, float y, int color) {
        draw(graphics, ui, faction, x, y, color, OUTLINE);
    }

    private static void draw(GuiGraphics graphics, ExtendedGuiGraphics ui, Faction faction,
                             float x, float y, int color, int outlineColor) {
        if (faction == Faction.NONE) return;
        ResourceLocation fill = FILL_TEXTURES.get(faction);
        ResourceLocation outline = OUTLINE_TEXTURES.get(faction);
        if (fill != null && outline != null) {
            drawTintedTexture(graphics, outline, x, y, HUD_SIZE, outlineColor);
            drawTintedTexture(graphics, fill, x, y, HUD_SIZE, color);
            return;
        }
        if (faction == Faction.ZOMBIFIED) {
            ui.pose().pushPose();
            ui.pose().translate(x, y, 0);
            ui.pose().scale(1.25F, 1.25F, 1);
            try {
                shambler(ui, color);
            } finally {
                ui.setStrokeWidth(1);
                ui.pose().popPose();
            }
        }
    }

    /** Flat monochrome emblem without HUD halo, used in PDA channels, map markers and headers. */
    static void drawMonochrome(GuiGraphics graphics, Faction faction, int x, int y, int size, int color) {
        drawMonochrome(graphics, faction, (float) x, (float) y, size, color);
    }

    /** Subpixel overload for floating map markers and callout cards. */
    static void drawMonochrome(GuiGraphics graphics, Faction faction, float x, float y, int size, int color) {
        ResourceLocation fill = FILL_TEXTURES.get(faction);
        if (fill != null) {
            drawTintedTexture(graphics, fill, x, y, size, color);
        }
    }

    /** Draws a textured faction emblem for matching PDA icons; returns false for other glyphs. */
    static boolean drawPdaEmblem(GuiGraphics graphics, PdaGlyphs.Icon icon, int x, int y, int size, int color) {
        Faction faction = switch (icon) {
            case RADIATION -> Faction.STALKER;
            case EAGLE -> Faction.MERCENARY;
            default -> null;
        };
        if (faction == null) {
            return false;
        }
        drawMonochrome(graphics, faction, x, y, size, color);
        return true;
    }

    private static void drawTintedTexture(GuiGraphics graphics, ResourceLocation texture,
                                          float x, float y, int size, int argb) {
        if (graphics == null || size <= 0) {
            return;
        }
        float alpha = ((argb >>> 24) & 0xFF) / 255.0F;
        float red = ((argb >>> 16) & 0xFF) / 255.0F;
        float green = ((argb >>> 8) & 0xFF) / 255.0F;
        float blue = (argb & 0xFF) / 255.0F;
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0);
        try {
            SmoothGuiTextures.drawTinted(graphics, texture, red, green, blue, alpha, () ->
                    graphics.blit(texture, 0, 0, size, size, 0.0F, 0.0F,
                            TEXTURE_SIZE, TEXTURE_SIZE, TEXTURE_SIZE, TEXTURE_SIZE));
        } finally {
            graphics.pose().popPose();
        }
    }

    /** A leaning walker with outstretched arms: the infected are read at a glance. */
    private static void shambler(ExtendedGuiGraphics ui, int color) {
        ui.setColor(OUTLINE);
        ui.fillCircle(8, 3.6F, 3.1F);
        ui.setColor(color);
        ui.fillCircle(8, 3.6F, 2.3F);
        FieldHudArt.line(ui, 8, 6, 6.2F, 10.6F, 2.6F, OUTLINE);
        FieldHudArt.line(ui, 6.2F, 10.6F, 3.2F, 14.6F, 2.4F, OUTLINE);
        FieldHudArt.line(ui, 6.2F, 10.6F, 9.8F, 14.6F, 2.4F, OUTLINE);
        FieldHudArt.line(ui, 6.8F, 8.2F, 2.2F, 9.8F, 2.2F, OUTLINE);
        FieldHudArt.line(ui, 7.4F, 8.8F, 12.4F, 10.6F, 2.2F, OUTLINE);
        ui.setColor(color);
        ui.fillCircle(8, 3.6F, 1.5F);
        FieldHudArt.line(ui, 8, 6, 6.2F, 10.6F, 1.5F, color);
        FieldHudArt.line(ui, 6.2F, 10.6F, 3.2F, 14.6F, 1.3F, color);
        FieldHudArt.line(ui, 6.2F, 10.6F, 9.8F, 14.6F, 1.3F, color);
        FieldHudArt.line(ui, 6.8F, 8.2F, 2.2F, 9.8F, 1.1F, color);
        FieldHudArt.line(ui, 7.4F, 8.8F, 12.4F, 10.6F, 1.1F, color);
    }
}
