package com.raidpack.client;

import com.raidpack.ExampleMod;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/**
 * Shared obsidian and Project Y amber material for inventory, loot containers,
 * trader, fence, raid summary, hideout, workshop and menu action plates.
 *
 * <p>Uses pure neutral semi-transparent obsidian surfaces with an RGBA neutral
 * ash corner-wear overlay ({@code obsidian_panel_wear.png}), recessed cell-less
 * open trays, crisp rounded-arc amber corner brackets on selection, and
 * compartmentalized chest-rig pouches for quick slots.</p>
 */
public final class FieldInventoryTheme {
    // Neutral obsidian wash over the live world without cool blue/green bands.
    public static final int BACKDROP = 0x82050607;
    public static final int BACKDROP_TOP_SHADE = 0x20040405;
    public static final int BACKDROP_BOTTOM_SHADE = 0x2C040405;

    // Semi-transparent pure neutral obsidian surfaces.
    public static final int PANEL = 0xC40F1012;
    public static final int PANEL_BORDER = 0x8A4A4D52;
    public static final int FLOATING_PANEL = 0xEB0C0D0F;
    public static final int FLOATING_BORDER = 0xB0565960;

    // Open recessed trays and placed item cards.
    public static final int TRAY_FILL = 0x6A08090B;
    public static final int TRAY_BORDER = 0x7232353B;
    public static final int ITEM_CARD = 0xCC16181C;
    public static final int ITEM_CARD_BORDER = 0x7E3C4047;
    public static final int ITEM_CARD_HOVER = 0xD8231E15;
    public static final int ITEM_CARD_SELECTED = 0xE2312413;

    // Recessed cells, neutral chips and navigation tabs.
    public static final int CELL = 0x6208090B;
    public static final int CELL_BORDER = 0x6C3A3D42;
    public static final int CELL_HOVER = 0x4E3A2B14;
    public static final int SELECTED = 0x7C3C2A12;
    public static final int CHIP = 0x6A1B1C20;
    public static final int CHIP_HOVER = 0x7A2A251D;
    public static final int TAB = 0xA8151618;
    public static final int TAB_ACTIVE = 0xCC1D1C1A;

    // Crisp bone-white typography and Project Y warm amber accents.
    public static final int TEXT = 0xFFF0EFEA;
    public static final int MUTED = 0xFFA2A5AA;
    public static final int DIM = 0xFF6E7176;
    public static final int ACCENT = 0xFFFFAF32;
    public static final int ACCENT_SOFT = 0xFF966B2B;
    public static final int ACCENT_BRIGHT = 0xFFFFC566;
    public static final int DIVIDER = 0x44505358;

    private static final ResourceLocation MATERIAL = new ResourceLocation(
            ExampleMod.MODID, "textures/gui/inventory/obsidian_panel_wear.png");
    private static final int MATERIAL_SIZE = 1254;
    private static final int SOURCE_EDGE = 128;
    private static final int PANEL_EDGE = 28;
    private static final int PANEL_RADIUS = 6;
    private static final int[] SOURCE_CUTS = {0, SOURCE_EDGE, MATERIAL_SIZE - SOURCE_EDGE, MATERIAL_SIZE};

    private FieldInventoryTheme() { }

    /** Clean neutral obsidian backdrop wash with subtle top/bottom vignette. */
    public static void drawBackdrop(GuiGraphics graphics, int width, int height) {
        graphics.fill(0, 0, width, height, BACKDROP);
        graphics.fill(0, 0, width, Math.round(height * 0.14F), BACKDROP_TOP_SHADE);
        graphics.fill(0, Math.round(height * 0.82F), width, height, BACKDROP_BOTTOM_SHADE);
    }

    /** Semi-transparent obsidian plate with neutral ash corner wear and hairline border. */
    public static void panel(GuiGraphics graphics, ExtendedGuiGraphics modern,
                             int left, int top, int right, int bottom) {
        panel(graphics, modern, left, top, right, bottom, 1.0F);
    }

    /** Same obsidian plate faded by {@code alpha} for animated HUD panels. */
    public static void panel(GuiGraphics graphics, ExtendedGuiGraphics modern,
                             int left, int top, int right, int bottom, float alpha) {
        float a = UiAnim.clamp01(alpha);
        if (a <= 0.01F) {
            return;
        }
        GlassTheme.fillRoundRect(modern, left - 2, top + 2, right + 2, bottom + 3,
                withAlpha(0x4C000000, a), PANEL_RADIUS + 1.0F);
        GlassTheme.fillRoundRect(modern, left, top, right, bottom,
                withAlpha(PANEL, a), PANEL_RADIUS);
        material(graphics, left, top, right, bottom, PANEL_RADIUS, PANEL_EDGE, 0.90F * a);
        graphics.flush();
        outline(modern, left, top, right, bottom, withAlpha(PANEL_BORDER, a), 0.65F, PANEL_RADIUS);
    }

    /** Elevated denser obsidian plate for floating hover cards over items and 3D models. */
    public static void floatingPanel(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                     int left, int top, int right, int bottom) {
        floatingPanel(graphics, modern, left, top, right, bottom, 1.0F);
    }

    /** Same elevated obsidian plate faded by {@code alpha} for animated hover cards. */
    public static void floatingPanel(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                     int left, int top, int right, int bottom, float alpha) {
        float a = Math.max(0.0F, Math.min(1.0F, alpha));
        GlassTheme.fillRoundRect(modern, left - 2, top + 2, right + 2, bottom + 4,
                withAlpha(0x48000000, a), PANEL_RADIUS + 1.0F);
        GlassTheme.fillRoundRect(modern, left, top, right, bottom,
                withAlpha(FLOATING_PANEL, a), PANEL_RADIUS);
        material(graphics, left, top, right, bottom, PANEL_RADIUS, PANEL_EDGE, 0.82F * a);
        graphics.flush();
        outline(modern, left, top, right, bottom,
                withAlpha(FLOATING_BORDER, a), 0.85F, PANEL_RADIUS);
    }

    /** Compact elevated obsidian plate for right-click context popups and split chooser. */
    public static void contextPopup(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                    int left, int top, int right, int bottom, float alpha) {
        float a = Math.max(0.0F, Math.min(1.0F, alpha));
        int radius = 5;
        int edge = 16;
        GlassTheme.fillRoundRect(modern, left - 2, top + 2, right + 2, bottom + 4,
                withAlpha(0x5C000000, a), radius + 1.0F);
        GlassTheme.fillRoundRect(modern, left, top, right, bottom,
                withAlpha(FLOATING_PANEL, a), radius);
        material(graphics, left, top, right, bottom, radius, edge, 0.80F * a);
        graphics.flush();
        outline(modern, left, top, right, bottom,
                withAlpha(FLOATING_BORDER, a), 0.75F, radius);
    }

    /**
     * Neutral ash corner-wear overlay for callers that lay down their own rounded base.
     * Transparent flat interior avoids double-darkening and rounded-corner seams.
     */
    public static void material(GuiGraphics graphics, int left, int top, int right, int bottom,
                                int radius, int edge) {
        material(graphics, left, top, right, bottom, radius, edge, 0.90F);
    }

    public static void material(GuiGraphics graphics, int left, int top, int right, int bottom,
                                int radius, int edge, float opacity) {
        if (opacity < 0.01F) {
            return;
        }
        SmoothGuiTextures.draw(graphics, MATERIAL, opacity, () -> {
            int inset = Math.min(edge, Math.min(right - left, bottom - top) / 2);
            int[] xs = {left, left + inset, right - inset, right};
            int[] ys = {top, top + inset, bottom - inset, bottom};
            for (int row = 0; row < 3; row++) {
                for (int column = 0; column < 3; column++) {
                    materialPatch(graphics, xs, ys, column, row,
                            left + radius, top, right - radius, bottom);
                    materialPatch(graphics, xs, ys, column, row,
                            left, top + radius, left + radius, bottom - radius);
                    materialPatch(graphics, xs, ys, column, row,
                            right - radius, top + radius, right, bottom - radius);
                }
            }
        });
    }

    private static void materialPatch(GuiGraphics graphics, int[] xs, int[] ys,
                                      int column, int row,
                                      int clipLeft, int clipTop, int clipRight, int clipBottom) {
        int left = Math.max(xs[column], clipLeft);
        int top = Math.max(ys[row], clipTop);
        int right = Math.min(xs[column + 1], clipRight);
        int bottom = Math.min(ys[row + 1], clipBottom);
        if (left >= right || top >= bottom) {
            return;
        }
        float scaleX = (SOURCE_CUTS[column + 1] - SOURCE_CUTS[column])
                / (float) (xs[column + 1] - xs[column]);
        float scaleY = (SOURCE_CUTS[row + 1] - SOURCE_CUTS[row])
                / (float) (ys[row + 1] - ys[row]);
        int u = Math.round(SOURCE_CUTS[column] + (left - xs[column]) * scaleX);
        int v = Math.round(SOURCE_CUTS[row] + (top - ys[row]) * scaleY);
        int uEnd = Math.round(SOURCE_CUTS[column] + (right - xs[column]) * scaleX);
        int vEnd = Math.round(SOURCE_CUTS[row] + (bottom - ys[row]) * scaleY);
        graphics.blit(MATERIAL, left, top, right - left, bottom - top,
                (float) u, (float) v, uEnd - u, vEnd - v, MATERIAL_SIZE, MATERIAL_SIZE);
    }

    /** Single recessed cell-less obsidian tray holding backpack, loot or storefront items. */
    public static void openTray(ExtendedGuiGraphics modern,
                                int left, int top, int right, int bottom) {
        GlassTheme.fillRoundRect(modern, left, top, right, bottom, TRAY_FILL, 5.0F);
        // Faint top interior depth shadow so the tray feels pressed into the panel.
        modern.setColor(0x38000000);
        modern.fillRoundRect(left + 1.0F, top + 1.0F, right - 1.0F, top + 5.0F, 3.0F);
        outline(modern, left, top, right, bottom, TRAY_BORDER, 0.65F, 5.0F);
    }

    /**
     * Placed item card inside an open obsidian tray.
     * Idle items stay calm dark obsidian; hover and selection lock on with
     * refined warm amber borders and smooth rounded corner brackets.
     */
    public static void itemCard(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                int left, int top, int right, int bottom,
                                boolean hovered, boolean selected) {
        itemCard(graphics, modern, left, top, right, bottom, hovered ? 1.0F : 0.0F, selected);
    }

    /**
     * Smooth hover-interpolated variant of {@link #itemCard(GuiGraphics, ExtendedGuiGraphics, int, int, int, int, boolean, boolean)}.
     * Uses the fast GPU cell cache when completely idle.
     */
    public static void itemCard(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                int left, int top, int right, int bottom,
                                float hover, boolean selected) {
        float h = UiAnim.clamp01(hover);
        if (h <= 0.005F && !selected) {
            if (!FieldCellCache.draw(graphics, left, top, right, bottom,
                    ITEM_CARD, ITEM_CARD_BORDER, 0.65F, 3.5F, 4.0F)) {
                GlassTheme.fillRoundRect(modern, left + 1, top + 1, right - 1, bottom - 1,
                        ITEM_CARD, 3.5F);
                outline(modern, left, top, right, bottom, ITEM_CARD_BORDER, 0.65F, 4.0F);
            }
            return;
        }
        float strength = selected ? 1.0F : h;
        int fill = selected ? ITEM_CARD_SELECTED : UiAnim.lerpArgb(ITEM_CARD, ITEM_CARD_HOVER, h);
        int rim = selected ? ACCENT : UiAnim.lerpArgb(ITEM_CARD_BORDER, 0xB8FFAF32, h);
        float rimWidth = selected ? 0.95F : UiAnim.lerp(0.65F, 0.75F, h);
        GlassTheme.fillRoundRect(modern, left + 1, top + 1, right - 1, bottom - 1, fill, 3.5F);
        outline(modern, left, top, right, bottom, rim, rimWidth, 4.0F);
        int sheen = selected ? 0x2AFFC566 : UiAnim.scaleAlpha(0x1CFFB84D, h);
        if ((sheen >>> 24) > 0) {
            modern.setColor(sheen);
            modern.fillRoundRect(left + 4.0F, top + 1.5F, right - 4.0F, top + 2.8F, 0.6F);
        }
        if (strength > 0.02F) {
            float maxLeg = Math.min(8.5F, Math.min(right - left, bottom - top) * 0.22F);
            float leg = maxLeg * UiAnim.lerp(0.76F, 1.0F, strength);
            int bracketColor = UiAnim.scaleAlpha(selected ? ACCENT_BRIGHT : ACCENT, strength);
            cornerBrackets(modern, left, top, right, bottom, 4.0F, leg,
                    bracketColor, selected ? 1.35F : UiAnim.lerp(1.0F, 1.2F, h));
        }
    }

    /**
     * Crisp four-corner brackets that follow the exact rounded corner arc of the
     * card or cell instead of protruding with square 90-degree tips.
     */
    public static void cornerBrackets(ExtendedGuiGraphics modern,
                                      float left, float top, float right, float bottom,
                                      float radius, float leg, int color, float thickness) {
        float x0 = left + 0.5F;
        float y0 = top + 0.5F;
        float x1 = right - 0.5F;
        float y1 = bottom - 0.5F;
        float maxArm = Math.min(x1 - x0, y1 - y0) * 0.45F;
        float l = Math.max(3.5F, Math.min(leg, maxArm));
        float r = Math.max(0.5F, Math.min(radius, l - 0.5F));
        float t = Math.max(1.0F, thickness);
        roundedCornerBracket(modern, x0 + r, y0 + r, r, Math.PI, 1.5D * Math.PI,
                x0, y0 + l, x0, y0 + r, x0 + r, y0, x0 + l, y0, t, color);
        roundedCornerBracket(modern, x1 - r, y0 + r, r, 1.5D * Math.PI, 2.0D * Math.PI,
                x1 - l, y0, x1 - r, y0, x1, y0 + r, x1, y0 + l, t, color);
        roundedCornerBracket(modern, x1 - r, y1 - r, r, 0.0D, 0.5D * Math.PI,
                x1, y1 - l, x1, y1 - r, x1 - r, y1, x1 - l, y1, t, color);
        roundedCornerBracket(modern, x0 + r, y1 - r, r, 0.5D * Math.PI, Math.PI,
                x0 + l, y1, x0 + r, y1, x0, y1 - r, x0, y1 - l, t, color);
    }

    private static void roundedCornerBracket(ExtendedGuiGraphics modern,
                                             float cx, float cy, float radius,
                                             double startAngle, double endAngle,
                                             float leg1StartX, float leg1StartY,
                                             float leg1EndX, float leg1EndY,
                                             float leg2StartX, float leg2StartY,
                                             float leg2EndX, float leg2EndY,
                                             float thickness, int color) {
        FieldHudArt.line(modern, leg1StartX, leg1StartY, leg1EndX, leg1EndY, thickness, color);
        int segments = 6;
        float prevX = cx + (float) Math.cos(startAngle) * radius;
        float prevY = cy + (float) Math.sin(startAngle) * radius;
        for (int i = 1; i <= segments; i++) {
            double angle = startAngle + (endAngle - startAngle) * (i / (double) segments);
            float nextX = cx + (float) Math.cos(angle) * radius;
            float nextY = cy + (float) Math.sin(angle) * radius;
            FieldHudArt.line(modern, prevX, prevY, nextX, nextY, thickness, color);
            prevX = nextX;
            prevY = nextY;
        }
        FieldHudArt.line(modern, leg2StartX, leg2StartY, leg2EndX, leg2EndY, thickness, color);
    }

    /** Outer carrier housing for the compartmentalized chest-rig strip ("РАЗГРУЗКА"). */
    public static void rigCarrier(ExtendedGuiGraphics modern,
                                  int left, int top, int right, int bottom) {
        GlassTheme.fillRoundRect(modern, left, top, right, bottom, 0x6207080A, 4.5F);
        modern.setColor(0x44222429);
        modern.fillRoundRect(left + 2.0F, top + 1.5F, right - 2.0F, top + 4.5F, 1.0F);
        outline(modern, left, top, right, bottom, 0x763C3F46, 0.7F, 4.5F);
    }

    /**
     * Individual tactical pouch compartment inside the chest-rig strip.
     * Features a recessed pocket well, a subtle top retainer flap lip, and
     * rounded amber corner brackets when hovered or active.
     */
    public static void rigPouch(ExtendedGuiGraphics modern,
                                int left, int top, int right, int bottom,
                                boolean occupied, boolean hovered, boolean active) {
        int fill = active ? ITEM_CARD_SELECTED
                : hovered ? ITEM_CARD_HOVER
                : occupied ? 0xBA181A1F : 0x7C0B0C0F;
        int border = active ? ACCENT
                : hovered ? 0xD0FFAF32
                : occupied ? 0x86464A52 : 0x6C383B42;
        float stroke = active || hovered ? 0.9F : 0.6F;

        GlassTheme.fillRoundRect(modern, left + 1, top + 1, right - 1, bottom - 1, fill, 3.0F);

        int flapColor = active ? 0x52FFAF32
                : hovered ? 0x36FFAF32
                : occupied ? 0x4C262930 : 0x521A1C21;
        modern.setColor(flapColor);
        modern.fillRoundRect(left + 1.5F, top + 1.5F, right - 1.5F, top + 6.5F, 1.5F);
        modern.setColor(active ? 0x90FFAF32 : hovered ? 0x68FFAF32 : 0x48444850);
        modern.fillRoundRect(left + 3.0F, top + 6.5F, right - 3.0F, top + 7.3F, 0.3F);

        if (!occupied && !hovered && !active) {
            modern.setColor(0x3C000000);
            modern.fillRoundRect(left + 1.5F, top + 7.5F, right - 1.5F, top + 10.5F, 0.5F);
        }

        modern.setColor(active || hovered ? 0x30FFC566 : 0x16FFFFFF);
        modern.fillRoundRect(left + 4.0F, bottom - 2.2F, right - 4.0F, bottom - 1.3F, 0.4F);

        outline(modern, left, top, right, bottom, border, stroke, 3.5F);
        if (active || hovered) {
            cornerBrackets(modern, left, top, right, bottom, 3.5F, 6.0F,
                    active ? ACCENT_BRIGHT : ACCENT, 1.15F);
        }
    }

    /** Recessed obsidian cell backed by the shared GPU cell cache. */
    public static void cell(GuiGraphics graphics, ExtendedGuiGraphics modern,
                            int left, int top, int right, int bottom,
                            boolean occupied, boolean hovered, boolean selected) {
        if (occupied && (hovered || selected)) {
            itemCard(graphics, modern, left, top, right, bottom, hovered, selected);
            return;
        }
        int fill = selected ? SELECTED : hovered ? CELL_HOVER : occupied ? ITEM_CARD : CELL;
        int border = selected || hovered ? ACCENT : occupied ? ITEM_CARD_BORDER : CELL_BORDER;
        float strokeWidth = selected || hovered ? 0.9F : 0.6F;
        if (FieldCellCache.draw(graphics, left, top, right, bottom, fill, border, strokeWidth, 3.5F, 4.0F)) {
            return;
        }
        cell(modern, left, top, right, bottom, occupied, hovered, selected);
    }

    public static void cell(ExtendedGuiGraphics modern, int left, int top, int right, int bottom,
                            boolean occupied, boolean hovered, boolean selected) {
        GlassTheme.fillRoundRect(modern, left + 1, top + 1, right - 1, bottom - 1,
                selected ? SELECTED : hovered ? CELL_HOVER : occupied ? ITEM_CARD : CELL, 3.5F);
        outline(modern, left, top, right, bottom,
                selected || hovered ? ACCENT : occupied ? ITEM_CARD_BORDER : CELL_BORDER,
                selected || hovered ? 0.9F : 0.6F, 4.0F);
        if (selected || hovered) {
            float leg = Math.min(7.5F, Math.min(right - left, bottom - top) * 0.22F);
            cornerBrackets(modern, left, top, right, bottom, 4.0F, leg,
                    selected ? ACCENT_BRIGHT : ACCENT, 1.2F);
        }
    }

    public static void cell(ExtendedGuiGraphics modern, int left, int top, int right, int bottom,
                            boolean occupied, boolean hovered, boolean selected, float alpha) {
        if (alpha >= 0.999F) {
            cell(modern, left, top, right, bottom, occupied, hovered, selected);
            return;
        }
        float a = Math.max(0.0F, Math.min(1.0F, alpha));
        GlassTheme.fillRoundRect(modern, left + 1, top + 1, right - 1, bottom - 1,
                withAlpha(selected ? SELECTED : hovered ? CELL_HOVER : occupied ? ITEM_CARD : CELL, a), 3.5F);
        outline(modern, left, top, right, bottom,
                withAlpha(selected || hovered ? ACCENT : occupied ? ITEM_CARD_BORDER : CELL_BORDER, a),
                selected || hovered ? 0.9F : 0.6F, 4.0F);
    }

    public static void control(ExtendedGuiGraphics modern, int left, int top, int right, int bottom,
                               boolean selected, boolean hovered, boolean enabled) {
        control(modern, left, top, right, bottom, selected, hovered ? 1.0F : 0.0F, enabled);
    }

    public static void control(ExtendedGuiGraphics modern, int left, int top, int right, int bottom,
                               boolean selected, float hover, boolean enabled) {
        float h = enabled ? UiAnim.clamp01(hover) : 0.0F;
        int fill = selected ? SELECTED : UiAnim.lerpArgb(CHIP, CHIP_HOVER, h);
        int border = selected ? ACCENT : UiAnim.lerpArgb(CELL_BORDER, ACCENT_SOFT, h);
        GlassTheme.fillRoundRect(modern, left + 1, top + 1, right - 1, bottom - 1, fill, 3.5F);
        outline(modern, left, top, right, bottom, border, selected ? 0.9F : UiAnim.lerp(0.6F, 0.75F, h), 4.0F);
    }

    /** Equipment rests directly on the obsidian panel; hover/active adds a quiet warm amber plate. */
    static void equipment(ExtendedGuiGraphics modern, int[] rect, boolean hovered, boolean active) {
        if (hovered || active) {
            GlassTheme.fillRoundRect(modern, rect[0], rect[1], rect[2], rect[3],
                    hovered ? 0x363A2B14 : 0x22342612, 4.0F);
            outline(modern, rect[0], rect[1], rect[2], rect[3],
                    hovered ? 0xB8FFAF32 : withAlpha(ACCENT_SOFT, 0.85F), 0.7F, 4.0F);
            if (hovered) {
                cornerBrackets(modern, rect[0], rect[1], rect[2], rect[3], 4.0F, 7.5F, ACCENT, 1.15F);
            }
        }
    }

    private static int withAlpha(int color, float alpha) {
        int base = (color >>> 24) & 0xFF;
        return (color & 0xFFFFFF) | (Math.round(base * alpha) << 24);
    }

    private static void outline(ExtendedGuiGraphics modern,
                                int left, int top, int right, int bottom,
                                int color, float width, float radius) {
        modern.setColor(color);
        modern.setStrokeWidth(width);
        modern.strokeRoundRect(left + 0.5F, top + 0.5F, right - 0.5F, bottom - 0.5F, radius);
    }
}
