package com.raidpack.hideout.client;

import com.raidpack.client.FieldInventoryTheme;
import com.raidpack.client.GlassTheme;
import com.raidpack.client.PdaGlyphs;
import com.raidpack.client.ProjectYUiSounds;
import com.raidpack.client.SmoothGuiTextures;
import com.raidpack.client.UiAnim;
import com.mojang.math.Axis;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Shared workshop surface; design units never depend on the player's GUI scale. */
public final class WorkshopCanvas {
    public static final int TEXT = FieldInventoryTheme.TEXT;
    public static final int MUTED = FieldInventoryTheme.MUTED;
    public static final int DIM = FieldInventoryTheme.DIM;
    public static final int ACCENT = FieldInventoryTheme.ACCENT;
    public static final int ACCENT_BRIGHT = FieldInventoryTheme.ACCENT_BRIGHT;
    public static final int ACCENT_SOFT = FieldInventoryTheme.ACCENT_SOFT;
    public static final int ACCENT_FILL = 0x2AFFAF32;
    public static final int LINE = FieldInventoryTheme.CELL_BORDER;
    public static final int PANEL = FieldInventoryTheme.PANEL;
    public static final int PANEL_EDGE = FieldInventoryTheme.PANEL_BORDER;
    public static final int SUBPANEL = FieldInventoryTheme.TRAY_FILL;
    public static final int SUBPANEL_EDGE = FieldInventoryTheme.TRAY_BORDER;
    public static final int SEPARATOR = FieldInventoryTheme.DIVIDER;
    public static final int ERROR = 0xFFD87868;
    private static final float TEXT_SCALE = 1.25F;
    private static final WorkshopLayout.Rect SCREEN_CLAMP = new WorkshopLayout.Rect(28, 86, 1224, 606);
    public static final ResourceLocation ART = new ResourceLocation("raidpack", "textures/gui/workshop/node_atlas.png");
    public static final ResourceLocation RADIAL_STAGE = new ResourceLocation("raidpack", "textures/gui/workshop/radial_stage.png");
    public static final ResourceLocation RADIAL_QUADRANTS_IDLE = new ResourceLocation("raidpack", "textures/gui/workshop/radial_quadrants_idle.png");
    public static final ResourceLocation RADIAL_QUADRANTS_INST = new ResourceLocation("raidpack", "textures/gui/workshop/radial_quadrants_inst.png");
    public static final ResourceLocation RADIAL_QUADRANTS_ACT = new ResourceLocation("raidpack", "textures/gui/workshop/radial_quadrants_act.png");
    public static final ResourceLocation RADIAL_FORKS_IDLE = new ResourceLocation("raidpack", "textures/gui/workshop/radial_forks_idle.png");
    public static final ResourceLocation RADIAL_FORKS_INST = new ResourceLocation("raidpack", "textures/gui/workshop/radial_forks_inst.png");
    public static final ResourceLocation RADIAL_FORKS_ACT = new ResourceLocation("raidpack", "textures/gui/workshop/radial_forks_act.png");
    public static final ResourceLocation RADIAL_NODES = new ResourceLocation("raidpack", "textures/gui/workshop/radial_nodes.png");
    public static final ResourceLocation HOVER_SHADOW = new ResourceLocation("raidpack", "textures/gui/workshop/hover_card_shadow.png");
    public static final ResourceLocation STAT_ICONS = new ResourceLocation("raidpack", "textures/gui/workshop/workshop_stat_icons.png");

    private record Hit(WorkshopLayout.Rect rect, float cx, float cy, float radius, int button, boolean clickSound, Runnable action) {
        boolean matches(double x, double y, int clickButton) {
            if (button != clickButton) return false;
            return radius > 0 ? Math.hypot(x - cx, y - cy) <= radius : rect.contains(x, y);
        }
    }

    private final List<Hit> hits = new ArrayList<>();
    private final UiAnim.FrameClock frameClock = new UiAnim.FrameClock();
    private final Map<WorkshopLayout.Rect, Float> hoverWeights = new HashMap<>();
    private final Set<WorkshopLayout.Rect> touchedHover = new HashSet<>();
    private float frameDt;
    public final Font font = Minecraft.getInstance().font;
    public GuiGraphics g;
    public ExtendedGuiGraphics ui;
    public double mx, my;
    private float scale, ox, oy;
    private String tooltipTitle = "", tooltipDetail = "";
    private int tooltipDetailColor = MUTED;
    private WorkshopLayout.Rect tooltipClamp = SCREEN_CLAMP;
    private float cardAnchorX, cardAnchorY, cardReveal;
    private boolean cardRightSide, cardVisible;
    private String cardTitle = "", cardStatus = "", cardHint = "";
    private String cardPrice = "";
    private int cardStatusColor = TEXT;
    private List<String> cardEffects = List.of();

    public void begin(GuiGraphics graphics, int width, int height, int mouseX, int mouseY) {
        FieldInventoryTheme.drawBackdrop(graphics, width, height);
        beginContent(graphics, width, height, mouseX, mouseY);
    }

    public void beginWeapon(GuiGraphics graphics, int width, int height, int mouseX, int mouseY) {
        graphics.fill(0, 0, width, height, 0x42060708);
        graphics.fillGradient(0, 0, width, height / 3, 0x56050607, 0x00050607);
        graphics.fillGradient(0, height * 2 / 3, width, height, 0x00050607, 0x66050607);
        beginContent(graphics, width, height, mouseX, mouseY);
    }

    private void beginContent(GuiGraphics graphics, int width, int height, int mouseX, int mouseY) {
        g = graphics;
        frameDt = frameClock.step();
        touchedHover.clear();
        hits.clear();
        tooltipTitle = "";
        tooltipDetail = "";
        tooltipDetailColor = MUTED;
        tooltipClamp = SCREEN_CLAMP;
        cardVisible = false;
        cardReveal = 0F;
        cardTitle = "";
        cardPrice = "";
        cardStatus = "";
        cardHint = "";
        cardEffects = List.of();
        scale = Math.min(width / (float) WorkshopLayout.WIDTH, height / (float) WorkshopLayout.HEIGHT);
        ox = (width - WorkshopLayout.WIDTH * scale) / 2;
        oy = (height - WorkshopLayout.HEIGHT * scale) / 2;
        point(mouseX, mouseY);
        g.pose().pushPose();
        g.pose().translate(ox, oy, 0);
        g.pose().scale(scale, scale, 1);
        ui = new ExtendedGuiGraphics(g);
    }

    public void end() {
        drawHoverCard();
        drawTooltip();
        pruneUnusedHover();
        g.pose().popPose();
    }

    public float frameDt() {
        return frameDt;
    }

    /** Returns a frame-rate-independent hover weight in [0, 1] for the given design rect. */
    public float hover(WorkshopLayout.Rect area) {
        return hover(area, true);
    }

    public float hover(WorkshopLayout.Rect area, boolean enabled) {
        if (!touchedHover.add(area)) {
            return hoverWeights.getOrDefault(area, 0.0F);
        }
        float target = (enabled && over(area)) ? 1.0F : 0.0F;
        float current = hoverWeights.getOrDefault(area, 0.0F);
        float next = UiAnim.approach(current, target, frameDt, 18.0F);
        if (next <= 0.003F && target == 0.0F) {
            hoverWeights.remove(area);
            return 0.0F;
        }
        hoverWeights.put(area, next);
        return next;
    }

    private void pruneUnusedHover() {
        Iterator<Map.Entry<WorkshopLayout.Rect, Float>> it = hoverWeights.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<WorkshopLayout.Rect, Float> entry = it.next();
            if (!touchedHover.contains(entry.getKey())) {
                float next = UiAnim.approach(entry.getValue(), 0.0F, frameDt, 18.0F);
                if (next <= 0.003F) {
                    it.remove();
                } else {
                    entry.setValue(next);
                }
            }
        }
    }

    private void drawHoverCard() {
        if (!cardVisible || cardTitle.isBlank() || cardReveal <= 0.01F) return;
        float alpha = Math.max(0F, Math.min(1F, cardReveal));
        int maxW = 246;
        List<String> titleLines = wrap(cardTitle, 1.18F, maxW);
        int textW = 0;
        for (String line : titleLines) textW = Math.max(textW, (int) Math.ceil(measure(line, 1.18F)));
        for (String fx : cardEffects) textW = Math.max(textW, (int) Math.ceil(measure(fx, 0.98F)));
        if (!cardPrice.isBlank()) textW = Math.max(textW, (int) Math.ceil(measure(cardPrice, 1.18F)));
        if (!cardStatus.isBlank()) textW = Math.max(textW, (int) Math.ceil(measure(cardStatus, 0.96F)));
        if (!cardHint.isBlank()) textW = Math.max(textW, (int) Math.ceil(measure(cardHint, 0.92F)));

        int w = Math.max(196, Math.min(282, textW + 36));
        int footerH = cardHint.isBlank() ? 0 : 30;
        int bodyH = 16 + titleLines.size() * 18
                + (cardEffects.isEmpty() ? 0 : 4 + cardEffects.size() * 15)
                + (cardPrice.isBlank() ? 0 : 8 + 18)
                + (cardStatus.isBlank() ? 0 : 6 + 15)
                + 12;
        int h = bodyH + footerH;

        int slide = Math.round((1.0F - alpha) * 8.0F) * (cardRightSide ? -1 : 1);
        int x = (cardRightSide ? Math.round(cardAnchorX) + 18 : Math.round(cardAnchorX) - w - 18) + slide;
        if (x + w > SCREEN_CLAMP.right()) x = Math.round(cardAnchorX) - w - 18;
        if (x < WorkshopLayout.STATS_LEFT + WorkshopLayout.STATS_WIDTH + 10) x = Math.round(cardAnchorX) + 18;
        int y = Math.round(cardAnchorY) - h / 2;
        x = Math.max(SCREEN_CLAMP.x(), Math.min(SCREEN_CLAMP.right() - w, x));
        y = Math.max(SCREEN_CLAMP.y(), Math.min(SCREEN_CLAMP.bottom() - h, y));

        g.pose().pushPose();
        g.pose().translate(0, 0, 400.0F);
        try {
            drawNineSliceShadow(x - 18, y - 14, w + 36, h + 32, alpha * 0.92F);
            GlassTheme.fillRoundRect(ui, x, y, x + w, y + h, withAlpha(0xF40E0F12, alpha), 6);
            if (footerH > 0) {
                scissor(x, y + bodyH, w, footerH);
                try {
                    GlassTheme.fillRoundRect(ui, x, y, x + w, y + h, withAlpha(0xFA090A0C, alpha), 6);
                } finally {
                    g.disableScissor();
                }
                line(x + 1, y + bodyH, x + w - 1, y + bodyH, withAlpha(0x44505358, alpha));
            }
            outline(new WorkshopLayout.Rect(x, y, w, h), withAlpha(0xB4966B2B, alpha), 0.75F, 6);

            int curY = y + 15;
            for (String line : titleLines) {
                text(line, x + 18, curY, 1.18F, withAlpha(TEXT, alpha));
                curY += 18;
            }
            if (!cardEffects.isEmpty()) {
                curY += 4;
                for (String fx : cardEffects) {
                    text(fx, x + 18, curY, 0.98F, withAlpha(ACCENT, alpha));
                    curY += 15;
                }
            }
            if (!cardPrice.isBlank()) {
                curY += 9;
                text(cardPrice, x + 18, curY, 1.18F, withAlpha(cardStatusColor, alpha));
                curY += 18;
            }
            if (!cardStatus.isBlank()) {
                curY += cardPrice.isBlank() ? 8 : 5;
                text(cardStatus, x + 18, curY, 0.96F, withAlpha(cardPrice.isBlank() ? cardStatusColor : MUTED, alpha));
            }
            if (!cardHint.isBlank()) {
                text(cardHint, x + 18, y + bodyH + 10, 0.92F, withAlpha(MUTED, alpha));
            }
        } finally {
            g.pose().popPose();
        }
    }

    private void drawNineSliceShadow(int x, int y, int w, int h, float alpha) {
        int edge = 28;
        int srcEdge = 56;
        int tex = 128;
        int[] dx = {x, x + edge, x + w - edge, x + w};
        int[] dy = {y, y + edge, y + h - edge, y + h};
        int[] sx = {0, srcEdge, tex - srcEdge, tex};
        int[] sy = {0, srcEdge, tex - srcEdge, tex};
        SmoothGuiTextures.draw(g, HOVER_SHADOW, alpha, () -> {
            for (int r = 0; r < 3; r++) {
                for (int col = 0; col < 3; col++) {
                    int dw = dx[col + 1] - dx[col];
                    int dh = dy[r + 1] - dy[r];
                    if (dw > 0 && dh > 0) {
                        g.blit(HOVER_SHADOW, dx[col], dy[r], dw, dh,
                                sx[col], sy[r], sx[col + 1] - sx[col], sy[r + 1] - sy[r], tex, tex);
                    }
                }
            }
        });
    }

    public static int withAlpha(int argb, float factor) {
        int a = Math.max(0, Math.min(255, Math.round(((argb >>> 24) & 0xFF) * factor)));
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    private void drawTooltip() {
        if (tooltipTitle.isBlank() && tooltipDetail.isBlank()) return;
        int maxContentWidth = 280;
        List<String> titleLines = tooltipTitle.isBlank() ? List.of() : wrap(tooltipTitle, 1.04F, maxContentWidth);
        List<String> detailLines = tooltipDetail.isBlank() ? List.of() : wrap(tooltipDetail, 0.94F, maxContentWidth);
        int textWidth = 0;
        for (String line : titleLines) textWidth = Math.max(textWidth, (int) Math.ceil(measure(line, 1.04F)));
        for (String line : detailLines) textWidth = Math.max(textWidth, (int) Math.ceil(measure(line, 0.94F)));
        int w = Math.min(312, textWidth + 24);
        int h = 16 + titleLines.size() * 15 + (detailLines.isEmpty() ? 0 : (titleLines.isEmpty() ? 0 : 3) + detailLines.size() * 14);
        int x = (int) mx + 14;
        if (x + w > tooltipClamp.right()) x = (int) mx - w - 12;
        int y = (int) my + 14;
        if (y + h > tooltipClamp.bottom()) y = (int) my - h - 10;
        x = Math.max(tooltipClamp.x(), Math.min(tooltipClamp.right() - w, x));
        y = Math.max(tooltipClamp.y(), Math.min(tooltipClamp.bottom() - h, y));

        g.pose().pushPose();
        g.pose().translate(0, 0, 400.0F);
        try {
            GlassTheme.fillRoundRect(ui, x - 2, y + 2, x + w + 2, y + h + 4, 0x52000000, 6);
            box(new WorkshopLayout.Rect(x, y, w, h), 0xF40C0D0F, 0xA4565960, 5);
            int curY = y + 9;
            for (String line : titleLines) {
                text(line, x + 12, curY, 1.04F, TEXT);
                curY += 15;
            }
            if (!titleLines.isEmpty() && !detailLines.isEmpty()) curY += 3;
            for (String line : detailLines) {
                text(line, x + 12, curY, 0.94F, tooltipDetailColor);
                curY += 14;
            }
        } finally {
            g.pose().popPose();
        }
    }

    public void armorFrame(int balance, Runnable guns, Runnable storage) {
        FieldInventoryTheme.panel(g, ui, 20, 20, 1260, 700);
        line(46, 79, 1234, 79, SEPARATOR);
        heading(0, balance, () -> {}, guns, storage);
    }

    public void weaponFrame(int balance, Runnable armor, Runnable storage) {
        surfacePanel(WorkshopLayout.HEADER);
        heading(1, balance, armor, () -> {}, storage);
    }

    public void storageFrame(int balance, Runnable armor, Runnable guns) {
        FieldInventoryTheme.panel(g, ui, 20, 20, 1260, 700);
        line(46, 79, 1234, 79, SEPARATOR);
        heading(2, balance, armor, guns, () -> {});
    }

    /** Matte field surface with drop shadow and worn edge texture for floating panels. */
    public void surfacePanel(WorkshopLayout.Rect r) {
        GlassTheme.fillRoundRect(ui, r.x() - 2, r.y() + 2, r.right() + 2, r.bottom() + 3, 0x4C000000, 7.0F);
        GlassTheme.fillRoundRect(ui, r.x(), r.y(), r.right(), r.bottom(), 0xD80F1012, 6.0F);
        FieldInventoryTheme.material(g, r.x(), r.y(), r.right(), r.bottom(), 6, 22);
        g.flush();
        outline(r, PANEL_EDGE, 0.65F, 6.0F);
    }

    public void subpanel(WorkshopLayout.Rect r) {
        box(r, SUBPANEL, SUBPANEL_EDGE, 5);
    }

    private void heading(int activeTab, int balance, Runnable armor, Runnable guns, Runnable storage) {
        PdaGlyphs.draw(ui, PdaGlyphs.Icon.TOOL, 46, 41, 17, ACCENT);
        text(tr("g2.workshop.title_upper"), 71, 42, 1.44F, TEXT);
        tab(WorkshopLayout.ARMOR_TAB, PdaGlyphs.Icon.ARMOR, tr("g2.workshop.tab_armor"), activeTab == 0, armor);
        tab(WorkshopLayout.GUN_TAB, PdaGlyphs.Icon.WEAPON, tr("g2.workshop.tab_gun"), activeTab == 1, guns);
        tab(WorkshopLayout.STORAGE_TAB, PdaGlyphs.Icon.CRATE, tr("g2.workshop.tab_storage"), activeTab == 2, storage);
        String moneyText = money(balance);
        right(tr("g2.workshop.balance_upper"), 1234, 31, 0.78F, MUTED);
        right(moneyText, 1234, 45, 1.34F, TEXT);
    }

    private void tab(WorkshopLayout.Rect area, PdaGlyphs.Icon icon, String value, boolean selected, Runnable action) {
        float hov = hover(area, !selected);
        if (selected) {
            g.fillGradient(area.x() + 2, area.y() + 16, area.right() - 2, 78, 0x00FFAF32, 0x22FFAF32);
        } else if (hov > 0.01F) {
            g.fillGradient(area.x() + 2, area.y() + 16, area.right() - 2, 78,
                    0x003D301C, UiAnim.scaleAlpha(0x243D301C, hov));
        }
        float size = 1.12F;
        float iconSize = 12;
        float gap = 6;
        float contentW = iconSize + gap + measure(value, size);
        float startX = area.centerX() - contentW / 2;
        int color = selected ? ACCENT : UiAnim.lerpArgb(MUTED, TEXT, hov);
        PdaGlyphs.draw(ui, icon, startX, area.y() + 20, iconSize, color);
        text(value, startX + iconSize + gap, area.y() + 20, size, color);
        if (selected) {
            g.fill(area.x() + 4, 78, area.right() - 4, 80, ACCENT);
        } else {
            hit(area, action);
        }
    }

    public void footer(boolean weapon, String name, Integer assembly, Integer price, boolean enabled,
                       Runnable install, Runnable close, String error) {
        footer(weapon, name, assembly, price, enabled, true, install, close, error);
    }

    public void footer(boolean weapon, String name, Integer assembly, Integer price, boolean enabled,
                       boolean installClickSound, Runnable install, Runnable close, String error) {
        if (weapon) surfacePanel(WorkshopLayout.FOOTER);
        closeControl(close);
        var closeArea = WorkshopLayout.CLOSE;

        int right = WorkshopLayout.INSTALL.x() - 22;
        int separator = WorkshopLayout.INSTALL.x() - 12;
        if (price != null) {
            String value = money(price);
            right(value, right, 659, 1.32F, ACCENT);
            right -= (int) Math.ceil(measure(value, 1.32F)) + 26;
            line(separator, 651, separator, 681, SEPARATOR);
            separator = right + 12;
        }
        if (assembly != null) {
            String total = money(assembly);
            line(separator, 651, separator, 681, SEPARATOR);
            right(total, right, 659, 1.32F, TEXT);
            right -= (int) Math.ceil(measure(total, 1.32F)) + 14;
            String assemblyLabel = tr("g2.workshop.assembly");
            right(assemblyLabel, right, 661, 1.06F, MUTED);
            right -= (int) Math.ceil(measure(assemblyLabel, 1.06F)) + 26;
        }
        int detailsX = closeArea.right() + 24;
        String message = error.isBlank() ? name : error;
        if (!message.isBlank()) {
            textFit(message, detailsX, 661, 1.06F, right - detailsX, error.isBlank() ? MUTED : ERROR);
        }
        primaryButton(WorkshopLayout.INSTALL, tr("g2.common.install"), enabled, installClickSound, install);
    }

    public void closeControl(Runnable close) {
        var area = WorkshopLayout.CLOSE;
        float hov = hover(area, true);
        box(new WorkshopLayout.Rect(area.x(), area.y() + 6, 40, 26),
                UiAnim.lerpArgb(0x6A1B1C20, 0x723A2B14, hov),
                UiAnim.lerpArgb(ACCENT_SOFT, ACCENT, hov), 4);
        center("ESC", area.x() + 20, area.y() + 14, 0.94F, ACCENT);
        text(tr("g2.common.close"), area.x() + 50, area.y() + 13, 1.08F, UiAnim.lerpArgb(MUTED, TEXT, hov));
        hit(area, close);
    }

    public void primaryButton(WorkshopLayout.Rect area, String label, boolean enabled, Runnable action) {
        primaryButton(area, label, enabled, true, action);
    }

    public void primaryButton(WorkshopLayout.Rect area, String label, boolean enabled, boolean clickSound, Runnable action) {
        float hov = hover(area, enabled);
        int fill = enabled ? UiAnim.lerpArgb(ACCENT, ACCENT_BRIGHT, hov) : 0x3E16181B;
        box(area, fill, enabled ? 0 : LINE, 4);
        float fit = Math.min(1.16F, (area.width() - 16F) / Math.max(1F, measure(label, 1)));
        center(label, area.centerX(), area.y() + (area.height() - 11.25F * fit) / 2F,
                fit, enabled ? 0xFF14120E : DIM);
        if (enabled) hit(area, clickSound, action);
    }

    public void chevron(int centerX, int centerY, boolean up, int color) {
        ui.setColor(color);
        float sign = up ? 1.0F : -1.0F;
        drawStroke(centerX - 4.0F, centerY + sign * 1.8F, centerX, centerY - sign * 2.0F, 0.75F);
        drawStroke(centerX, centerY - sign * 2.0F, centerX + 4.0F, centerY + sign * 1.8F, 0.75F);
    }

    public void lock(int x, int y, int color) {
        ui.setColor(color);
        ui.setStrokeWidth(0.8F);
        ui.strokeRoundRect(x + 1.8F, y + 0.4F, x + 6.2F, y + 4.8F, 2.0F);
        ui.setStrokeWidth(1.0F);
        ui.fillRoundRect(x + 0.5F, y + 4.0F, x + 7.5F, y + 8.8F, 1.2F);
    }

    public void circle(float cx, float cy, float radius, int fill, int border, float strokeWidth) {
        if (fill != 0) {
            ui.setColor(fill);
            ui.fillCircle(cx, cy, radius);
        }
        if (border != 0 && strokeWidth > 0) {
            ui.setColor(border);
            ui.setStrokeWidth(strokeWidth);
            ui.strokeCircle(cx, cy, radius);
            ui.setStrokeWidth(1.0F);
        }
    }

    public void strokeLine(float x1, float y1, float x2, float y2, float halfWidth, int color) {
        ui.setColor(color);
        drawStroke(x1, y1, x2, y2, halfWidth);
    }

    public void arc(float cx, float cy, float radius, float startDeg, float endDeg, float halfWidth, int color) {
        int steps = Math.max(8, Math.round(Math.abs(endDeg - startDeg) / 6.0F));
        double start = Math.toRadians(startDeg);
        double sweep = Math.toRadians(endDeg - startDeg);
        ui.setColor(color);
        float px = cx + radius * (float) Math.cos(start);
        float py = cy + radius * (float) Math.sin(start);
        for (int step = 1; step <= steps; step++) {
            double angle = start + sweep * step / steps;
            float nx = cx + radius * (float) Math.cos(angle);
            float ny = cy + radius * (float) Math.sin(angle);
            drawStroke(px, py, nx, ny, halfWidth);
            px = nx;
            py = ny;
        }
    }

    private void drawStroke(float x1, float y1, float x2, float y2, float halfWidth) {
        float length = (float) Math.hypot(x2 - x1, y2 - y1);
        ui.pose().pushPose();
        ui.pose().translate(x1, y1, 0);
        ui.pose().mulPose(Axis.ZP.rotation((float) Math.atan2(y2 - y1, x2 - x1)));
        ui.fillRoundRect(-halfWidth, -halfWidth, length + halfWidth, halfWidth, halfWidth);
        ui.pose().popPose();
    }

    public void button(WorkshopLayout.Rect r, String label, boolean enabled, Runnable action) {
        button(r, label, enabled, true, action);
    }

    public void button(WorkshopLayout.Rect r, String label, boolean enabled, boolean clickSound, Runnable action) {
        float hov = hover(r, enabled);
        int fill = enabled ? UiAnim.lerpArgb(FieldInventoryTheme.CHIP, FieldInventoryTheme.CHIP_HOVER, hov) : 0x32141619;
        int border = enabled ? UiAnim.lerpArgb(LINE, ACCENT, hov) : 0x383A3D42;
        box(r, fill, border, 4);
        float fit = Math.min(1.06F, (r.width() - 12F) / Math.max(1F, measure(label, 1)));
        center(label, r.centerX(), r.y() + (r.height() - 11.25F * fit) / 2F, fit,
                !enabled ? DIM : UiAnim.lerpArgb(TEXT, ACCENT, hov));
        if (enabled) hit(r, clickSound, action);
    }

    public void box(WorkshopLayout.Rect r, int body, int border, float radius) {
        if (body != 0) {
            ui.setColor(body);
            ui.fillRoundRect(r.x(), r.y(), r.right(), r.bottom(), radius);
        }
        if (border != 0) outline(r, border, 0.65F, radius);
    }

    public void outline(WorkshopLayout.Rect r, int border, float width, float radius) {
        ui.setColor(border);
        ui.setStrokeWidth(width);
        ui.strokeRoundRect(r.x() + 0.5F, r.y() + 0.5F, r.right() - 0.5F, r.bottom() - 0.5F, radius);
        ui.setStrokeWidth(1.0F);
    }

    public void line(int x1, int y1, int x2, int y2, int color) {
        g.fill(x1, y1, Math.max(x1 + 1, x2), Math.max(y1 + 1, y2), color);
    }

    public void line2(int x1, int y1, int x2, int y2, int color) {
        if (x1 == x2) g.fill(x1 - 1, Math.min(y1, y2), x1 + 1, Math.max(y1, y2), color);
        else if (y1 == y2) g.fill(Math.min(x1, x2), y1 - 1, Math.max(x1, x2), y1 + 1, color);
        else line(x1, y1, x2, y2, color);
    }

    public void text(String value, float x, float y, float size, int color) {
        size *= TEXT_SCALE;
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(size, size, 1);
        g.drawString(font, value, 0, 0, color, false);
        g.pose().popPose();
    }

    public float measure(String value, float size) {
        return font.width(value) * size * TEXT_SCALE;
    }

    public List<String> wrap(String value, float size, int width) {
        int raw = Math.max(1, (int) Math.floor((width - 2) / (size * TEXT_SCALE)));
        return font.getSplitter().splitLines(value, raw, Style.EMPTY)
                .stream().map(line -> line.getString().trim()).filter(s -> !s.isEmpty()).toList();
    }

    public void textFit(String value, float x, float y, float size, int width, int color) {
        if (width <= 0) return;
        if (measure(value, size) > width) {
            int rawMax = Math.max(0, (int) (width / (size * TEXT_SCALE)) - font.width("…"));
            value = rawMax > 0 ? font.plainSubstrByWidth(value, rawMax) + "…" : "";
        }
        if (!value.isEmpty()) text(value, x, y, size, color);
    }

    public void center(String value, float x, float y, float size, int color) {
        text(value, x - measure(value, size) / 2, y, size, color);
    }

    public void right(String value, float x, float y, float size, int color) {
        text(value, x - measure(value, size), y, size, color);
    }

    public void comparison(String before, String after, int right, int y, float size) {
        if (before.equals(after)) {
            right(before, right, y, size, TEXT);
        } else {
            right(before + " → ", right - measure(after, size), y, size, MUTED);
            right(after, right, y, size, ACCENT);
        }
    }

    public void art(int index, WorkshopLayout.Rect r, float alpha) {
        int width = 1402, height = 1122, tileW = width / 5, tileH = height / 4;
        SmoothGuiTextures.draw(g, ART, alpha, () -> g.blit(ART, r.x(), r.y(), r.width(), r.height(),
                index % 5 * (width / 5F), index / 5 * (height / 4F), tileW, tileH, width, height));
    }

    public void sprite(ResourceLocation tex, int x, int y, int w, int h,
                       float u, float v, int uw, int vh, int texW, int texH, float alpha) {
        SmoothGuiTextures.draw(g, tex, alpha, () -> g.blit(tex, x, y, w, h, u, v, uw, vh, texW, texH));
    }

    public void tintedSprite(ResourceLocation tex, int x, int y, int w, int h,
                             float u, float v, int uw, int vh, int texW, int texH,
                             float r, float gr, float b, float alpha) {
        SmoothGuiTextures.drawTinted(g, tex, r, gr, b, alpha, () -> g.blit(tex, x, y, w, h, u, v, uw, vh, texW, texH));
    }

    public boolean over(WorkshopLayout.Rect r) { return r.contains(mx, my); }

    public boolean overCircle(WorkshopLayout.RadialPoint p, float radius) { return p.contains(mx, my, radius); }

    public void hit(WorkshopLayout.Rect r, Runnable action) { hit(r, true, action); }

    public void hit(WorkshopLayout.Rect r, boolean clickSound, Runnable action) {
        hits.add(new Hit(r, 0, 0, 0, 0, clickSound, action));
    }

    public void hitCircle(WorkshopLayout.RadialPoint p, float radius, Runnable action) {
        hits.add(new Hit(p.bounds(Math.round(radius)), p.x(), p.y(), radius, 0, true, action));
    }

    public void hitCircleRight(WorkshopLayout.RadialPoint p, float radius, Runnable action) {
        hits.add(new Hit(p.bounds(Math.round(radius)), p.x(), p.y(), radius, 1, true, action));
    }

    public void hoverCard(float anchorX, float anchorY, boolean rightSide, float reveal, String title,
                          List<String> effects, String price, String status, int statusColor, String hint) {
        cardVisible = true;
        cardReveal = reveal;
        cardAnchorX = anchorX;
        cardAnchorY = anchorY;
        cardRightSide = rightSide;
        cardTitle = title == null ? "" : title;
        cardEffects = effects == null ? List.of() : effects;
        cardPrice = price == null ? "" : price;
        cardStatus = status == null ? "" : status;
        cardStatusColor = statusColor;
        cardHint = hint == null ? "" : hint;
    }

    public void tooltip(String text) {
        tooltip(text, "", MUTED, SCREEN_CLAMP);
    }

    public void tooltip(String title, String detail, int detailColor, WorkshopLayout.Rect clamp) {
        tooltipTitle = title == null ? "" : title;
        tooltipDetail = detail == null ? "" : detail;
        tooltipDetailColor = detailColor;
        tooltipClamp = clamp == null ? SCREEN_CLAMP : clamp;
    }

    public void point(double x, double y) { mx = (x - ox) / scale; my = (y - oy) / scale; }

    public boolean click(double x, double y, int button) {
        point(x, y);
        if (button != 0 && button != 1) return false;
        for (var hit : List.copyOf(hits)) {
            if (hit.matches(mx, my, button)) {
                if (hit.clickSound()) ProjectYUiSounds.click();
                hit.action().run();
                hits.clear();
                return true;
            }
        }
        return false;
    }

    public void scissor(int x, int y, int w, int h) {
        g.enableScissor(Math.round(ox + x * scale), Math.round(oy + y * scale),
                Math.round(ox + (x + w) * scale), Math.round(oy + (y + h) * scale));
    }

    /** Converts design coordinates to OpenGL's bottom-left framebuffer coordinates. */
    public WorkshopLayout.Rect framebufferRect(WorkshopLayout.Rect rect) {
        var window = Minecraft.getInstance().getWindow();
        double guiScale = window.getGuiScale();
        int left = (int) Math.round((ox + rect.x() * scale) * guiScale);
        int right = (int) Math.round((ox + (rect.x() + rect.width()) * scale) * guiScale);
        int top = (int) Math.round((oy + rect.y() * scale) * guiScale);
        int bottom = (int) Math.round((oy + (rect.y() + rect.height()) * scale) * guiScale);
        return new WorkshopLayout.Rect(left, window.getHeight() - bottom, right - left, bottom - top);
    }

    /** Localizes a g2 key, optionally with %-args. */
    public static String tr(String key, Object... args) {
        if (args.length > 0) {
            Object[] resolved = null;
            for (int i = 0; i < args.length; i++) {
                if (args[i] instanceof Component component) {
                    if (resolved == null) resolved = args.clone();
                    resolved[i] = component.getString();
                }
            }
            if (resolved != null) return I18n.get(key, resolved);
        }
        return I18n.get(key, args);
    }

    /** Resolves a server g2 message (optionally control-char joined args) for display. */
    public static String trMessage(String message) {
        if (message != null && message.startsWith("g2.")) {
            if (message.indexOf(1) >= 0) {
                String[] parts = message.split("\u0001", -1);
                Object[] args = new Object[parts.length - 1];
                for (int i = 1; i < parts.length; i++) args[i - 1] = resolveMessageArg(parts[i]);
                return tr(parts[0], args);
            }
            return tr(message);
        }
        return message == null ? "" : message;
    }

    private static String resolveMessageArg(String arg) {
        if (arg.startsWith("g2.")) return tr(arg);
        if (arg.startsWith("block.") || arg.startsWith("item.")) {
            if (I18n.exists(arg)) return tr(arg);
            if (arg.startsWith("block.zcraft_decorations.")) return tr("g2.hideout.obstructed_furniture");
        }
        return arg;
    }

    public static String money(int value) {
        return String.format(Locale.ROOT, "%,d", value).replace(',', ' ') + " ₽";
    }

    public static String percent(float fraction) {
        float n = Math.round(fraction * 1000) / 10F;
        return (n == Math.round(n) ? String.valueOf(Math.round(n)) : String.format(Locale.ROOT, "%.1f", n).replace('.', ',')) + "%";
    }
}
