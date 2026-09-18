package com.example.examplemod.client;

import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;

/**
 * Shared GLASS kit for Project Y: dark stalker glass with the warm amber accent.
 *
 * <p>Minecraft has no real backdrop blur for GuiGraphics, so glass is faked
 * with the classic recipe: translucent dark body, translucent light border
 * and faint side glints.
 * All screens and HUD panels draw through here so the interface reads as
 * one material. Amber is the default menu/HUD accent; PDA, trader and fence
 * keep their teal/gold identity via the TEAL_* and GOLD_* constants and the
 * accent-parametric drawGlassBody/drawMenuButton overloads.</p>
 */
public final class GlassTheme {
    private GlassTheme() {
    }

    // Backdrop over the world / previous screen.
    public static final int BACKDROP = 0xA8000000;
    public static final int BACKDROP_TOP_SHADE = 0x2B141F1D;
    public static final int BACKDROP_BOTTOM_SHADE = 0x38101617;

    // Large shell (inventory window).
    public static final int SHELL = 0xB30C1114;
    public static final int SHELL_BORDER = 0x73565E60;
    public static final int SHELL_SHADOW = 0x55000000;
    public static final int SHELL_GLOSS = 0x3DFFFFFF;

    // Inner panels, cells, cards.
    public static final int PANEL = 0x8F151C22;
    public static final int PANEL_BORDER = 0x66484F55;
    public static final int PANEL_GLOSS = 0x2EFFFFFF;
    public static final int LINE = 0x593A4042;
    public static final int CELL = 0x991D2426;
    public static final int CELL_BORDER = 0x66181E20;
    public static final int CELL_HOVER = 0xB32E3836;
    public static final int CELL_ACTIVE = 0xA634403F;
    public static final int ITEM_CARD = 0xA6262F2E;
    public static final int CHIP = 0x99182220;

    // HUD panels (already small and translucent by design).
    public static final int HUD_PANEL = 0xA8141C20;
    public static final int HUD_CELL = 0x8C212A2D;
    public static final int HUD_CELL_ACTIVE = 0xA634403F;
    public static final int HUD_BAR_BACKGROUND = 0x6C0D1214;
    public static final int HUD_GLOSS = 0x38FFFFFF;

    // Text and accents stay fully opaque for readability.
    public static final int TEXT = 0xFFF0EEE6;
    public static final int TEXT_HUD = 0xFFF1EEE5;
    public static final int MUTED = 0xFFB4B4AE;
    public static final int MUTED_HUD = 0xFFA7B0AC;
    public static final int DIM = 0xFF777C79;
    public static final int DIM_HUD = 0xFF68736F;
    public static final int ACCENT = 0xFFFFAF32;
    public static final int ACCENT_HUD = 0xFFFFB347;
    public static final int ACCENT_SOFT = 0xFF8B6329;
    public static final int ACCENT_SOFT_HUD = 0xFF8E6B3D;
    public static final int ACCENT_GLOW = 0x55B87928;
    public static final int ACCENT_GLOW_HUD = 0x553D3020;
    public static final int DANGER = 0xFFC96B5D;

    // Main-menu family (title / pause / world selection): amber on dark glass.
    public static final int MENU_PANEL = 0xA8101A1C;
    public static final int MENU_PANEL_BORDER = 0x59565E60;
    public static final int MENU_BUTTON = 0x8C1A292A;
    public static final int MENU_BUTTON_HOVER = 0xB335433D;
    public static final int MENU_BUTTON_BORDER = 0x59565E60;
    public static final int MENU_BUTTON_BORDER_HOVER = 0xA6FFB347;
    public static final int MENU_BUTTON_DISABLED = 0x55141D1E;
    public static final int MENU_BORDER_DISABLED = 0x3A46524E;
    public static final int MENU_GLOSS = 0x38FFFFFF;
    public static final int MENU_GLOSS_DIM = 0x285A7068;

    // PDA / trader / fence identity accents (bodies stay dark glass).
    public static final int TEAL = 0xFF73E2C2;
    public static final int TEAL_BRIGHT = 0xFFA1F2DA;
    public static final int TEAL_SOFT = 0xFF385B56;
    public static final int TEAL_PANEL = 0x8C1A212C;
    public static final int TEAL_ROW = 0x99202936;
    public static final int TEAL_ROW_HOVER = 0xB32C3B4B;
    public static final int GOLD = 0xFFFFC766;
    public static final int GOLD_DIM = 0xFF8A744D;

    // Zone editor (dev workspace) glass bodies.
    public static final int EDITOR_BACKGROUND = 0xB20C1116;
    public static final int EDITOR_TOP = 0xB3141D25;
    public static final int EDITOR_PANEL = 0x8C19252E;
    public static final int EDITOR_PANEL_ALT = 0x99202F39;
    public static final int EDITOR_MAP = 0xB3111A20;

    /** Dark glass wash over the whole screen with quiet top/bottom vignette. */
    public static void drawBackdrop(GuiGraphics graphics, int width, int height) {
        graphics.fill(0, 0, width, height, BACKDROP);
        graphics.fill(0, 0, width, Math.round(height * 0.14F), BACKDROP_TOP_SHADE);
        graphics.fill(0, Math.round(height * 0.82F), width, height, BACKDROP_BOTTOM_SHADE);
    }

    /** Large window shell: shadow, translucent border, glass body, top gloss. */
    public static void drawShell(ExtendedGuiGraphics modern, GuiGraphics graphics,
                                 int left, int top, int right, int bottom) {
        modern.setColor(SHELL_SHADOW);
        modern.fillRoundRect(left - 4, top + 2, right + 4, bottom + 6, 12.0F);
        modern.setColor(SHELL_BORDER);
        modern.fillRoundRect(left - 1, top - 1, right + 1, bottom + 1, 11.0F);
        modern.setColor(SHELL);
        modern.fillRoundRect(left, top, right, bottom, 10.0F);
        // Glass gloss: thin white gradient at the very top of the shell.
        modern.setColor(SHELL_GLOSS);
        modern.fillRoundRect(left + 2, top + 2, right - 2, top + 6, 3.0F);
        // Faint side glints so the edge reads as glass, not flat grey.
        graphics.fill(left + 3, top + 8, left + 4, bottom - 8, 0x1AFFFFFF);
        graphics.fill(right - 4, top + 8, right - 3, bottom - 8, 0x14FFFFFF);
    }

    /** Inner inventory panel with glass border and top gloss. */
    public static void drawPanel(ExtendedGuiGraphics modern, GuiGraphics graphics,
                                 int left, int top, int right, int bottom) {
        drawPanel(modern, graphics, left, top, right, bottom, 7.0F);
    }

    public static void drawPanel(ExtendedGuiGraphics modern, GuiGraphics graphics,
                                 int left, int top, int right, int bottom, float radius) {
        modern.setColor(PANEL_BORDER);
        modern.fillRoundRect(left - 1, top - 1, right + 1, bottom + 1, radius + 1.0F);
        modern.setColor(PANEL);
        modern.fillRoundRect(left, top, right, bottom, radius);
        modern.setColor(PANEL_GLOSS);
        modern.fillRoundRect(left + 2, top + 2, right - 2, top + 5, 2.5F);
    }

    /** Small HUD panel: quiet glass body without a decorative top strip. */
    public static void drawHudPanel(ExtendedGuiGraphics modern, GuiGraphics graphics,
                                    int left, int top, int right, int bottom) {
        drawHudPanel(modern, graphics, left, top, right, bottom, HUD_PANEL);
    }

    public static void drawHudPanel(ExtendedGuiGraphics modern, GuiGraphics graphics,
                                    int left, int top, int right, int bottom,
                                    int panelColor) {
        modern.setColor(panelColor);
        modern.fillRoundRect(left, top, right, bottom, 5.0F);
        // Faint outer edge so stacked HUD cards separate from the world.
        graphics.fill(left, top + 4, left + 1, bottom - 1, 0x22000000);
        graphics.fill(right - 1, top + 4, right, bottom - 1, 0x22000000);
    }

    /**
     * Compatibility overload for HUD modules that still provide an accent
     * color; the decorative top strip is intentionally no longer drawn.
     */
    public static void drawHudPanel(ExtendedGuiGraphics modern, GuiGraphics graphics,
                                    int left, int top, int right, int bottom,
                                    int panelColor, int ignoredAccentColor) {
        drawHudPanel(modern, graphics, left, top, right, bottom, panelColor);
    }

    /** Inventory cell with glass hover/active states. */
    public static void drawCell(ExtendedGuiGraphics modern,
                                int left, int top, int right, int bottom,
                                boolean hovered, boolean active) {
        modern.setColor(CELL_BORDER);
        modern.fillRoundRect(left, top, right, bottom, 5.0F);
        modern.setColor(active ? CELL_ACTIVE : hovered ? CELL_HOVER : CELL);
        modern.fillRoundRect(left + 1, top + 1, right - 1, bottom - 1, 4.0F);
        if (hovered || active) {
            modern.setColor(0x1EFFB347);
            modern.fillRoundRect(left + 1, top + 1, right - 1, bottom - 1, 4.0F);
        }
    }

    /** Item card with drop shadow, glass body and amber top edge. */
    public static void drawItemCard(ExtendedGuiGraphics modern, GuiGraphics graphics,
                                    int left, int top, int right, int bottom,
                                    boolean hovered, boolean held) {
        modern.setColor(SHELL_SHADOW);
        modern.fillRoundRect(left + 2, top + 4, right - 2, bottom, 4.0F);
        modern.setColor(held ? 0xFF4A3A22 : hovered ? 0xFF42382A : ITEM_CARD);
        modern.fillRoundRect(left + 2, top + 2, right - 2, bottom - 2, 4.0F);
        graphics.fill(left + 2, top + 2, right - 2, top + 4,
                held || hovered ? ACCENT : ACCENT_SOFT);
        // Glass sheen across the top of the card.
        modern.setColor(0x14FFFFFF);
        modern.fillRoundRect(left + 4, top + 5, right - 4, top + 7, 1.5F);
    }

    public static void fillRoundRect(ExtendedGuiGraphics modern,
                                     int left, int top, int right, int bottom,
                                     int color, float radius) {
        modern.setColor(color);
        modern.fillRoundRect(left, top, right, bottom, radius);
    }

    /**
     * Generic glass body with caller-supplied translucent colors: border,
     * body, top gloss and faint side glints. Used by screens that keep
     * their own accent identity (teal PDA/trader/fence, editor).
     */
    public static void drawGlassBody(ExtendedGuiGraphics modern, GuiGraphics graphics,
                                     int left, int top, int right, int bottom, float radius,
                                     int bodyColor, int borderColor) {
        modern.setColor(borderColor);
        modern.fillRoundRect(left - 1, top - 1, right + 1, bottom + 1, radius + 1.0F);
        modern.setColor(bodyColor);
        modern.fillRoundRect(left, top, right, bottom, radius);
        modern.setColor(PANEL_GLOSS);
        modern.fillRoundRect(left + 2, top + 2, right - 2, top + 5, 2.5F);
        if (graphics != null) {
            graphics.fill(left + 3, top + 8, left + 4, bottom - 8, 0x14FFFFFF);
            graphics.fill(right - 4, top + 8, right - 3, bottom - 8, 0x10FFFFFF);
        }
    }

    /** Menu window (title / pause / world list): glass body + gloss + glints. */
    public static void drawMenuPanel(ExtendedGuiGraphics modern, GuiGraphics graphics,
                                     int left, int top, int right, int bottom) {
        drawGlassBody(modern, graphics, left, top, right, bottom, 9.0F,
                MENU_PANEL, MENU_PANEL_BORDER);
        if (graphics != null) {
            graphics.fill(left + 17, top + 6, left + 19, bottom - 7, 0x263E504A);
            graphics.fill(right - 19, top + 7, right - 17, bottom - 8, 0x182C3B37);
        }
    }

    /** Menu button with glass hover/disabled states and accent side rail. */
    public static void drawMenuButton(ExtendedGuiGraphics modern, GuiGraphics graphics,
                                      int left, int top, int right, int bottom,
                                      boolean active, boolean enabled,
                                      int accent, int accentSoft) {
        int outer = !enabled ? MENU_BORDER_DISABLED
                : active ? MENU_BUTTON_BORDER_HOVER : MENU_BUTTON_BORDER;
        int inner = !enabled ? MENU_BUTTON_DISABLED
                : active ? MENU_BUTTON_HOVER : MENU_BUTTON;
        modern.setColor(outer);
        modern.fillRoundRect(left - 1, top - 1, right + 1, bottom + 1, 6.0F);
        modern.setColor(inner);
        modern.fillRoundRect(left, top, right, bottom, 5.0F);
        modern.setColor(!enabled ? 0x251E2B2A : active ? 0xA9FFF0C4 : MENU_GLOSS_DIM);
        modern.fillRoundRect(left + 2, top + 2, right - 2, top + 4, 2.0F);
        if (graphics != null) {
            graphics.fill(left + 8, top + 8, left + 10, bottom - 8,
                    !enabled ? 0x303F4843 : active ? accent : accentSoft);
            graphics.fill(right - 10, top + 9, right - 8, bottom - 9,
                    active && enabled ? 0x668EA79A : 0x263D504B);
        }
    }

    /** Multiplies the alpha channel of an ARGB color by a 0..1 factor. */
    public static int withAlpha(int color, float alpha) {
        int colorAlpha = (color >>> 24) & 0xFF;
        int blended = Math.round(colorAlpha * Math.max(0.0F, Math.min(1.0F, alpha)));
        return (blended << 24) | (color & 0x00FFFFFF);
    }

    /**
     * Minimal menu window: the same dark glass material (MENU_PANEL over
     * MENU_PANEL_BORDER) but without side rails, glints and gloss stripes.
     * Only a quiet 1px top edge is kept so the panel still reads as glass.
     */
    public static void drawMinimalPanel(ExtendedGuiGraphics modern,
                                        int left, int top, int right, int bottom) {
        modern.setColor(MENU_PANEL_BORDER);
        modern.fillRoundRect(left - 1, top - 1, right + 1, bottom + 1, 10.0F);
        modern.setColor(MENU_PANEL);
        modern.fillRoundRect(left, top, right, bottom, 9.0F);
        modern.setColor(PANEL_GLOSS);
        modern.fillRoundRect(left + 2, top + 2, right - 2, top + 4, 2.0F);
    }

    /**
     * Minimal menu button: flat glass body with a thin border, no side rails,
     * no gloss stripe. The primary action is outlined with the amber accent,
     * regular actions stay neutral and only gain the amber edge on hover.
     */
    public static void drawMinimalButton(ExtendedGuiGraphics modern,
                                         int left, int top, int right, int bottom,
                                         boolean active, boolean enabled, boolean primary,
                                         int accent, int accentSoft) {
        int outer;
        int inner;
        if (!enabled) {
            outer = MENU_BORDER_DISABLED;
            inner = MENU_BUTTON_DISABLED;
        } else if (primary) {
            outer = active ? accent : accentSoft;
            inner = active ? MENU_BUTTON_HOVER : MENU_BUTTON;
        } else {
            outer = active ? MENU_BUTTON_BORDER_HOVER : MENU_BUTTON_BORDER;
            inner = active ? MENU_BUTTON_HOVER : MENU_BUTTON;
        }
        modern.setColor(outer);
        modern.fillRoundRect(left - 1, top - 1, right + 1, bottom + 1, 6.0F);
        modern.setColor(inner);
        modern.fillRoundRect(left, top, right, bottom, 5.0F);
    }
}
