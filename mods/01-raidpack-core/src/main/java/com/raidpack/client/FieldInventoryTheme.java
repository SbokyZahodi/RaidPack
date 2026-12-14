package com.raidpack.client;

import com.raidpack.ExampleMod;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** The approved matte field material for inventory, trade, fence, raid reports and menu plates. */
public final class FieldInventoryTheme {
    public static final int PANEL = 0xFF1A2125;
    public static final int PANEL_BORDER = 0x80616C6F;
    public static final int CELL = 0x20101518;
    public static final int CELL_BORDER = 0x50596469;
    public static final int CELL_HOVER = 0x48536266;
    public static final int ITEM_CARD = 0x30364144;
    public static final int CHIP = 0x30333F42;
    public static final int SELECTED = 0x404C5A5B;
    public static final int TEXT = 0xFFE8ECEA;
    public static final int MUTED = 0xFFB0B7B6;
    public static final int DIM = 0xFF747E7D;
    public static final int ACCENT = 0xFFC3B796;
    public static final int ACCENT_SOFT = 0xFF7B7B6F;
    public static final int DIVIDER = 0x405E6B6D;

    private static final ResourceLocation MATERIAL = new ResourceLocation(
            ExampleMod.MODID, "textures/gui/inventory/field_panel.png");
    private static final int MATERIAL_SIZE = 1254;
    private static final int SOURCE_EDGE = 128;
    private static final int PANEL_EDGE = 28;
    private static final int PANEL_RADIUS = 6;
    private static final int[] SOURCE_CUTS = {0, SOURCE_EDGE, MATERIAL_SIZE - SOURCE_EDGE, MATERIAL_SIZE};

    private FieldInventoryTheme() { }

    /** Fixed-width worn edges: narrow panels must not stretch the corner scratches. */
    public static void panel(GuiGraphics graphics, ExtendedGuiGraphics modern,
                             int left, int top, int right, int bottom) {
        GlassTheme.fillRoundRect(modern, left - 2, top + 2, right + 2, bottom + 3,
                0x40000000, PANEL_RADIUS + 1.0F);
        GlassTheme.fillRoundRect(modern, left, top, right, bottom, PANEL, PANEL_RADIUS);
        material(graphics, left, top, right, bottom, PANEL_RADIUS, PANEL_EDGE);
        graphics.flush();
        outline(modern, left, top, right, bottom, PANEL_BORDER, 0.65F, PANEL_RADIUS);
    }

    /** Elevated matte plate for floating hover cards: darker body and crisp border over panels. */
    public static void floatingPanel(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                     int left, int top, int right, int bottom) {
        floatingPanel(graphics, modern, left, top, right, bottom, 1.0F);
    }

    /** Same elevated matte plate faded by {@code alpha} for animated hover cards. */
    public static void floatingPanel(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                     int left, int top, int right, int bottom, float alpha) {
        if (alpha >= 0.999F) {
            GlassTheme.fillRoundRect(modern, left, top, right, bottom, 0xFF13191D, PANEL_RADIUS);
            material(graphics, left, top, right, bottom, PANEL_RADIUS, PANEL_EDGE);
            graphics.flush();
            GlassTheme.fillRoundRect(modern, left, top, right, bottom, 0x520C1114, PANEL_RADIUS);
            outline(modern, left, top, right, bottom, 0xA86E7A7E, 0.85F, PANEL_RADIUS);
            return;
        }
        float a = Math.max(0.0F, Math.min(1.0F, alpha));
        GlassTheme.fillRoundRect(modern, left, top, right, bottom, withAlpha(0xFF13191D, a), PANEL_RADIUS);
        material(graphics, left, top, right, bottom, PANEL_RADIUS, PANEL_EDGE, 0.98F * a);
        graphics.flush();
        GlassTheme.fillRoundRect(modern, left, top, right, bottom, withAlpha(0x520C1114, a), PANEL_RADIUS);
        outline(modern, left, top, right, bottom, withAlpha(0xA86E7A7E, a), 0.85F, PANEL_RADIUS);
    }

    /** Compact elevated matte plate for context popups: soft drop shadow, tighter radius and edge. */
    public static void contextPopup(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                    int left, int top, int right, int bottom, float alpha) {
        float a = Math.max(0.0F, Math.min(1.0F, alpha));
        int radius = 5;
        int edge = 16;
        GlassTheme.fillRoundRect(modern, left - 2, top + 2, right + 2, bottom + 4,
                withAlpha(0x5C000000, a), radius + 1.0F);
        GlassTheme.fillRoundRect(modern, left, top, right, bottom, withAlpha(0xFF13191D, a), radius);
        material(graphics, left, top, right, bottom, radius, edge, 0.96F * a);
        graphics.flush();
        GlassTheme.fillRoundRect(modern, left, top, right, bottom, withAlpha(0x580C1114, a), radius);
        outline(modern, left, top, right, bottom, withAlpha(0xB46E7A7E, a), 0.75F, radius);
    }

    /**
     * The shared worn material for callers that lay down their own rounded base.
     * The nine slices keep corner scratches at a fixed scale, and the clipped bands
     * leave the rounded corners to that base instead of straightening them.
     */
    public static void material(GuiGraphics graphics, int left, int top, int right, int bottom,
                         int radius, int edge) {
        material(graphics, left, top, right, bottom, radius, edge, 0.98F);
    }

    public static void material(GuiGraphics graphics, int left, int top, int right, int bottom,
                         int radius, int edge, float opacity) {
        SmoothGuiTextures.draw(graphics, MATERIAL, opacity, () -> {
            int inset = Math.min(edge, Math.min(right - left, bottom - top) / 2);
            int[] xs = {left, left + inset, right - inset, right};
            int[] ys = {top, top + inset, bottom - inset, bottom};
            for (int row = 0; row < 3; row++) {
                for (int column = 0; column < 3; column++) {
                    // An opaque rectangular texture must not paint over the
                    // rounded base corners. Three disjoint bands leave those
                    // tiny corner areas to the matching matte base color.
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
        if (left >= right || top >= bottom) return;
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

    /** Recessed cells keep their footprint without another opaque card layer. */
    public static void cell(GuiGraphics graphics, ExtendedGuiGraphics modern,
                            int left, int top, int right, int bottom,
                            boolean occupied, boolean hovered, boolean selected) {
        int fill = selected ? SELECTED : hovered ? CELL_HOVER : occupied ? ITEM_CARD : CELL;
        int border = selected || hovered ? ACCENT : CELL_BORDER;
        float strokeWidth = selected || hovered ? 0.9F : 0.55F;
        if (FieldCellCache.draw(graphics, left, top, right, bottom, fill, border, strokeWidth, 3.5F, 4.0F)) {
            return;
        }
        cell(modern, left, top, right, bottom, occupied, hovered, selected);
    }

    /** Recessed cells keep their footprint without another opaque card layer. */
    public static void cell(ExtendedGuiGraphics modern, int left, int top, int right, int bottom,
                            boolean occupied, boolean hovered, boolean selected) {
        GlassTheme.fillRoundRect(modern, left + 1, top + 1, right - 1, bottom - 1,
                selected ? SELECTED : hovered ? CELL_HOVER : occupied ? ITEM_CARD : CELL, 3.5F);
        outline(modern, left, top, right, bottom,
                selected || hovered ? ACCENT : CELL_BORDER,
                selected || hovered ? 0.9F : 0.55F, 4.0F);
    }

    /** Same cell, faded for staged reveals; every colour keeps its tint and loses only alpha. */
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
                withAlpha(selected || hovered ? ACCENT : CELL_BORDER, a),
                selected || hovered ? 0.9F : 0.55F, 4.0F);
    }

    private static int withAlpha(int color, float alpha) {
        int base = (color >>> 24) & 0xFF;
        return (color & 0xFFFFFF) | (Math.round(base * alpha) << 24);
    }

    public static void control(ExtendedGuiGraphics modern, int left, int top, int right, int bottom,
                               boolean selected, boolean hovered, boolean enabled) {
        GlassTheme.fillRoundRect(modern, left + 1, top + 1, right - 1, bottom - 1,
                selected ? SELECTED : hovered && enabled ? CELL_HOVER : CHIP, 3.5F);
        outline(modern, left, top, right, bottom,
                selected ? ACCENT : hovered && enabled ? ACCENT_SOFT : CELL_BORDER,
                selected ? 0.9F : 0.6F, 4.0F);
    }

    /** Equipment rests on the panel; only an interactive state adds a local plate. */
    static void equipment(ExtendedGuiGraphics modern, int[] rect, boolean hovered, boolean active) {
        if (hovered || active) {
            GlassTheme.fillRoundRect(modern, rect[0], rect[1], rect[2], rect[3],
                    hovered ? 0x28536266 : 0x184C5A5B, 4.0F);
            outline(modern, rect[0], rect[1], rect[2], rect[3], ACCENT_SOFT, 0.6F, 4.0F);
        }
    }

    private static void outline(ExtendedGuiGraphics modern,
                                int left, int top, int right, int bottom,
                                int color, float width, float radius) {
        modern.setColor(color);
        modern.setStrokeWidth(width);
        modern.strokeRoundRect(left + 0.5F, top + 0.5F, right - 0.5F, bottom - 0.5F, radius);
    }
}
