package com.raidpack.builder.client;

import com.raidpack.builder.BuilderNetwork;
import com.raidpack.client.GlassTheme;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.util.FormattedCharSequence;
import java.util.*;

/** Live server snapshots, Modern UI graphite glass and amber controls. */
public final class BuilderScreen extends Screen {
    private float scale, originX, originY;
    private int scroll, ticks;
    private long pendingUntil;
    private static final int TOP = 104, BOTTOM = 442, ROW = 110;
    public BuilderScreen() { super(Component.translatable("g3.builder.screen_title")); }
    private static String tr(String key, Object... args) {
        return I18n.get(key, args);
    }
    @Override protected void init() {
        scale = Math.min(width / 960F, height / 540F);
        originX = (width - 960 * scale) / 2; originY = (height - 540 * scale) / 2;
        BuilderNetwork.action("refresh", 0);
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (BuilderClient.isShortcut(keyCode, scanCode)) { onClose(); return true; }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
    @Override public void tick() { if (++ticks % 20 == 0) BuilderNetwork.action("refresh", 0); }
    private List<BuilderNetwork.Row> rows() {
        List<BuilderNetwork.Row> rows = new ArrayList<>(BuilderClient.rows()); Collections.reverse(rows); return rows;
    }
    private int maxScroll() { return Math.max(0, rows().size() * ROW - (BOTTOM - TOP)); }
    @Override public void render(GuiGraphics graphics, int mx, int my, float partialTick) {
        GlassTheme.drawBackdrop(graphics, width, height);
        float x = (mx - originX) / scale, y = (my - originY) / scale;
        scroll = Math.min(scroll, maxScroll());
        graphics.pose().pushPose(); graphics.pose().translate(originX, originY, 0); graphics.pose().scale(scale, scale, 1);
        try {
            var ui = new ExtendedGuiGraphics(graphics);
            ui.setColor(0xD9101518); ui.fillRoundRect(28, 28, 932, 512, 6);
            ui.setColor(0x99626A6C); ui.strokeRoundRect(28, 28, 932, 512, 6);
            text(graphics, tr("g3.builder.screen_heading"), 44, 44, GlassTheme.ACCENT, 1.25F);
            text(graphics, tr("g3.builder.screen_subtitle"), 44, 66, GlassTheme.MUTED, .9F);
            text(graphics, tr("g3.builder.screen_count", rows().size()), 44, 86, GlassTheme.MUTED, .85F);
            button(graphics, ui, tr("g3.builder.close"), 808, 43, 914, 69, true, x, y);
            graphics.enableScissor((int)(originX + 44 * scale), (int)(originY + TOP * scale),
                    (int)Math.ceil(originX + 916 * scale), (int)Math.ceil(originY + BOTTOM * scale));
            try {
                int index = 0;
                for (var row : rows()) {
                    int cy = TOP + index++ * ROW - scroll;
                    if (cy + ROW <= TOP || cy >= BOTTOM) continue;
                    ui.setColor(0xDA212A2C); ui.fillRoundRect(44, cy, 904, cy + ROW - 6, 4);
                    wrapped(graphics, "#" + row.id() + "  " + row.title().replace('\n', ' '), 56, cy + 9, 614, 2, GlassTheme.TEXT);
                    long end = row.finishedAt() == 0 ? System.currentTimeMillis() : row.finishedAt();
                    long seconds = Math.max(0, (end - row.createdAt()) / 1000);
                    text(graphics, state(row.state()) + " • " + seconds / 60 + ":" + String.format(Locale.ROOT, "%02d", seconds % 60),
                            694, cy + 10, row.state().equals("FAILED") ? GlassTheme.DANGER : GlassTheme.ACCENT, .85F);
                    text(graphics, fit(row.location(), 800), 56, cy + 33, GlassTheme.MUTED, .8F);
                    wrapped(graphics, row.detail(), 56, cy + 49, 820, 2, row.state().equals("FAILED") ? GlassTheme.DANGER : GlassTheme.MUTED);
                    text(graphics, tr("g3.builder.row_changes", row.changes(), row.id()), 56, cy + 83, GlassTheme.DIM, .8F);
                    boolean ready = row.state().equals("READY"), applied = row.state().equals("APPLIED");
                    boolean cancel = ready || row.state().equals("PLANNING") || row.state().equals("QUEUED");
                    button(graphics, ui, applied ? tr("g3.builder.undo") : tr("g3.builder.approve"), 678, cy + 76, 782, cy + 98, ready || applied, x, y);
                    button(graphics, ui, tr("g3.builder.cancel"), 790, cy + 76, 892, cy + 98, cancel, x, y);
                }
                if (rows().isEmpty()) text(graphics, tr("g3.builder.screen_empty"), 60, 134, GlassTheme.MUTED, 1);
            } finally { graphics.disableScissor(); }
            if (maxScroll() > 0) {
                ui.setColor(0x6610171A); ui.fillRoundRect(910, TOP, 914, BOTTOM, 2);
                float length = Math.max(20, (BOTTOM - TOP) * (BOTTOM - TOP) / (float)(rows().size() * ROW));
                float start = TOP + (BOTTOM - TOP - length) * scroll / maxScroll();
                ui.setColor(GlassTheme.ACCENT); ui.fillRoundRect(910, start, 914, start + length, 2);
            }
            text(graphics, tr("g3.builder.screen_footer_keys"), 44, 462, GlassTheme.MUTED, .85F);
            text(graphics, tr("g3.builder.screen_footer_note"), 44, 484, GlassTheme.DIM, .85F);
        } finally { graphics.pose().popPose(); }
    }
    private static String state(String state) {
        return switch (state) { case "QUEUED" -> tr("g3.builder.state_queued"); case "PLANNING" -> tr("g3.builder.state_planning"); case "READY" -> tr("g3.builder.state_ready");
            case "APPLIED" -> tr("g3.builder.state_applied"); case "CANCELLED" -> tr("g3.builder.state_cancelled"); case "UNDONE" -> tr("g3.builder.state_undone"); default -> tr("g3.builder.state_failed"); };
    }
    private String fit(String value, int width) { return font.plainSubstrByWidth(value, (int)(width / .8F)); }
    private void wrapped(GuiGraphics g, String value, int x, int y, int width, int lines, int color) {
        List<FormattedCharSequence> chunks = font.split(Component.literal(value), (int)(width / .85F));
        for (int i = 0; i < Math.min(lines, chunks.size()); i++) {
            g.pose().pushPose(); g.pose().translate(x, y + i * 10, 0); g.pose().scale(.85F, .85F, 1);
            g.drawString(font, chunks.get(i), 0, 0, color, false); g.pose().popPose();
        }
    }
    private void text(GuiGraphics g, String value, float x, float y, int color, float size) {
        g.pose().pushPose(); g.pose().translate(x, y, 0); g.pose().scale(size, size, 1);
        g.drawString(font, value, 0, 0, color, false); g.pose().popPose();
    }
    private void button(GuiGraphics g, ExtendedGuiGraphics ui, String caption, int l, int t, int r, int b, boolean enabled, float x, float y) {
        enabled &= System.currentTimeMillis() >= pendingUntil;
        boolean hover = enabled && inside(x,y,l,t,r,b);
        ui.setColor(hover ? 0xE82C3536 : 0xC4182023); ui.fillRoundRect(l,t,r,b,3);
        ui.setColor(hover ? GlassTheme.ACCENT : 0x70414B4D); ui.strokeRoundRect(l,t,r,b,3);
        text(g, caption, l + 10, t + 7, enabled ? GlassTheme.TEXT : GlassTheme.DIM, .85F);
    }
    private static boolean inside(float x, float y, int l, int t, int r, int b) { return x >= l && x < r && y >= t && y < b; }
    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0 || System.currentTimeMillis() < pendingUntil) return super.mouseClicked(mx,my,button);
        float x = (float)(mx - originX) / scale, y = (float)(my - originY) / scale;
        if (inside(x,y,808,43,914,69)) { onClose(); return true; }
        if (y < TOP || y >= BOTTOM) return false;
        int index = 0;
        for (var row : rows()) {
            int cy = TOP + index++ * ROW - scroll;
            String action = null;
            if (inside(x,y,678,cy+76,782,cy+98)) {
                if (row.state().equals("READY")) action = "apply";
                if (row.state().equals("APPLIED")) action = "undo";
            }
            if (inside(x,y,790,cy+76,892,cy+98) && Set.of("READY","PLANNING","QUEUED").contains(row.state())) action = "cancel";
            if (action != null) { BuilderNetwork.action(action, row.id()); pendingUntil = System.currentTimeMillis() + 500; return true; }
        }
        return false;
    }
    @Override public boolean mouseScrolled(double x, double y, double delta) { scroll = Math.max(0, Math.min(maxScroll(), scroll - (int)(delta * 44))); return true; }
}
