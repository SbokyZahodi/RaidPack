package com.raidpack.client;

import com.raidpack.network.FieldDialogueActionPacket;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.OpenFieldDialoguePacket;
import com.raidpack.trade.FieldDialogue;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * Compact dark-glass dialogue window for field encounters (e.g. scientist squad).
 * Uses the shared 960x540 design space and GlassTheme palette without decorative bars.
 */
public final class FieldDialogueScreen extends Screen {
    private static final int PANEL_LEFT = 210;
    private static final int PANEL_RIGHT = 750;
    private static final int PAD_X = 22;
    private static final int OPTION_HEIGHT = 28;
    private static final int OPTION_GAP = 6;
    private static final int LINE_HEIGHT = 12;

    private record OptionRect(FieldDialogue.Option option, int left, int top, int right, int bottom) {
        boolean contains(double x, double y) {
            return x >= left && x < right && y >= top && y < bottom;
        }
    }

    private OpenFieldDialoguePacket state;
    private float scale, ox, oy;
    private long pendingUntil;
    private final List<OptionRect> optionRects = new ArrayList<>();

    private FieldDialogueScreen(OpenFieldDialoguePacket state) {
        super(Component.literal(""));
        this.state = state;
    }

    public static void accept(OpenFieldDialoguePacket packet) {
        var mc = Minecraft.getInstance();
        if (packet.closing()) {
            if (mc.screen instanceof FieldDialogueScreen screen && screen.state.entityId() == packet.entityId()) {
                screen.onClose();
            }
            return;
        }
        if (mc.screen instanceof FieldDialogueScreen screen && screen.state.entityId() == packet.entityId()) {
            screen.state = packet;
            screen.pendingUntil = 0;
        } else {
            mc.setScreen(new FieldDialogueScreen(packet));
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        if (minecraft == null || minecraft.level == null || minecraft.player == null) {
            onClose();
            return;
        }
        var npc = minecraft.level.getEntity(state.entityId());
        if (npc == null || !npc.isAlive() || minecraft.player.distanceToSqr(npc) > 49.0D) {
            onClose();
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        scale = Math.min(width / 960F, height / 540F);
        ox = (width - 960 * scale) / 2;
        oy = (height - 540 * scale) / 2;
        double x = (mx - ox) / scale;
        double y = (my - oy) / scale;

        int contentLeft = PANEL_LEFT + PAD_X;
        int contentRight = PANEL_RIGHT - PAD_X;
        int contentWidth = contentRight - contentLeft;
        int bodyWrapWidth = contentWidth - 24;

        List<FormattedCharSequence> bodyLines = font.split(Component.literal(state.body()), bodyWrapWidth);
        List<FormattedCharSequence> statusLines = state.status().isEmpty()
                ? List.of() : font.split(Component.literal(state.status()), contentWidth);
        int bodyBoxHeight = Math.max(44, bodyLines.size() * LINE_HEIGHT + 22);
        int statusHeight = statusLines.isEmpty() ? 0 : statusLines.size() * LINE_HEIGHT + 8;
        int optionsCount = state.options().size();
        int optionsHeight = optionsCount == 0 ? 0
                : optionsCount * OPTION_HEIGHT + (optionsCount - 1) * OPTION_GAP;

        int totalHeight = 20 + 14 + 14 + 12 + bodyBoxHeight + (statusHeight > 0 ? 10 + statusHeight : 0)
                + (optionsHeight > 0 ? 14 + optionsHeight : 0) + 18;
        int panelTop = Math.max(24, (540 - totalHeight) / 2);
        int panelBottom = Math.min(516, panelTop + totalHeight);

        GlassTheme.drawBackdrop(g, width, height);
        g.pose().pushPose();
        g.pose().translate(ox, oy, 0);
        g.pose().scale(scale, scale, 1);
        var ui = new ExtendedGuiGraphics(g);

        GlassTheme.drawShell(ui, g, PANEL_LEFT, panelTop, PANEL_RIGHT, panelBottom);

        int cursorY = panelTop + 18;
        g.drawString(font, state.speaker(), contentLeft, cursorY, GlassTheme.TEXT, false);
        cursorY += 13;
        if (!state.role().isEmpty()) {
            g.drawString(font, state.role(), contentLeft, cursorY, GlassTheme.ACCENT, false);
            cursorY += 16;
        } else {
            cursorY += 8;
        }

        // Speech card
        int bodyBottom = cursorY + bodyBoxHeight;
        ui.setColor(GlassTheme.PANEL);
        ui.fillRoundRect(contentLeft, cursorY, contentRight, bodyBottom, 4);
        ui.setColor(GlassTheme.PANEL_BORDER);
        ui.setStrokeWidth(1F);
        ui.strokeRoundRect(contentLeft, cursorY, contentRight, bodyBottom, 4);

        int lineY = cursorY + 11;
        for (FormattedCharSequence line : bodyLines) {
            g.drawString(font, line, contentLeft + 12, lineY, GlassTheme.TEXT, false);
            lineY += LINE_HEIGHT;
        }
        cursorY = bodyBottom;

        if (!statusLines.isEmpty()) {
            cursorY += 10;
            int statusColor = state.statusDanger() ? GlassTheme.DANGER : GlassTheme.MUTED;
            for (FormattedCharSequence line : statusLines) {
                g.drawString(font, line, contentLeft, cursorY, statusColor, false);
                cursorY += LINE_HEIGHT;
            }
        }

        optionRects.clear();
        if (optionsCount > 0) {
            cursorY += 14;
            for (int i = 0; i < optionsCount; i++) {
                FieldDialogue.Option opt = state.options().get(i);
                int top = cursorY;
                int bottom = top + OPTION_HEIGHT;
                OptionRect rect = new OptionRect(opt, contentLeft, top, contentRight, bottom);
                optionRects.add(rect);
                boolean hovered = opt.enabled() && rect.contains(x, y);

                ui.setColor(!opt.enabled() ? GlassTheme.MENU_BUTTON_DISABLED
                        : hovered ? 0xE82C3536 : 0xC4182023);
                ui.fillRoundRect(contentLeft, top, contentRight, bottom, 4);
                ui.setColor(!opt.enabled() ? GlassTheme.MENU_BORDER_DISABLED
                        : hovered ? GlassTheme.ACCENT : GlassTheme.PANEL_BORDER);
                ui.setStrokeWidth(1F);
                ui.strokeRoundRect(contentLeft, top, contentRight, bottom, 4);

                // Key cap badge (1..N)
                int keyLeft = contentLeft + 8;
                int keyTop = top + 6;
                ui.setColor(0xA8101618);
                ui.fillRoundRect(keyLeft, keyTop, keyLeft + 16, keyTop + 16, 3);
                ui.setColor(opt.enabled() ? GlassTheme.ACCENT_SOFT : GlassTheme.MENU_BORDER_DISABLED);
                ui.strokeRoundRect(keyLeft, keyTop, keyLeft + 16, keyTop + 16, 3);
                g.drawCenteredString(font, String.valueOf(i + 1), keyLeft + 8, keyTop + 4,
                        opt.enabled() ? GlassTheme.ACCENT : GlassTheme.DIM);

                int textColor = !opt.enabled() ? GlassTheme.DIM
                        : hovered ? GlassTheme.ACCENT : GlassTheme.TEXT;
                String trimmed = fit(opt.label(), contentWidth - 40);
                g.drawString(font, trimmed, contentLeft + 32, top + 10, textColor, false);
                cursorY = bottom + OPTION_GAP;
            }
        }

        g.flush();
        g.pose().popPose();
    }

    private String fit(String text, int maxWidth) {
        return font.width(text) <= maxWidth ? text
                : font.plainSubstrByWidth(text, Math.max(8, maxWidth - font.width("…"))) + "…";
    }

    private void choose(FieldDialogue.Option opt) {
        if (!opt.enabled() || System.currentTimeMillis() < pendingUntil) return;
        pendingUntil = System.currentTimeMillis() + 3000;
        ModNetworking.sendToServer(new FieldDialogueActionPacket(state.entityId(), opt.id()));
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) return super.mouseClicked(mx, my, button);
        double x = (mx - ox) / scale;
        double y = (my - oy) / scale;
        for (OptionRect rect : optionRects) {
            if (rect.contains(x, y)) {
                choose(rect.option());
                return true;
            }
        }
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode >= GLFW.GLFW_KEY_1 && keyCode <= GLFW.GLFW_KEY_6) {
            int index = keyCode - GLFW.GLFW_KEY_1;
            if (index >= 0 && index < state.options().size()) {
                choose(state.options().get(index));
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
