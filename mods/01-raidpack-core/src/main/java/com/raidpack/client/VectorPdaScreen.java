package com.raidpack.client;

import com.raidpack.network.OpenVectorPdaPacket;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/** Recovered mercenary PDA: a closed correspondence transcript tied to the current raid location. */
public final class VectorPdaScreen extends Screen {
    private static final int VIRTUAL_WIDTH = 960;
    private static final int VIRTUAL_HEIGHT = 540;
    private static final int PANEL_L = 160;
    private static final int PANEL_T = 34;
    private static final int PANEL_R = 800;
    private static final int PANEL_B = 506;
    private static final int MSG_X = PANEL_L + 24;
    private static final int MSG_W = PANEL_R - PANEL_L - 48;
    private static final int MSG_TOP = PANEL_T + 64;
    private static final int MSG_BOTTOM = PANEL_B - 34;

    private static final int PAD_X = 9;
    private static final int PAD_Y = 6;
    private static final int MAX_BUBBLE_W = 396;
    private static final int MIN_BUBBLE_W = 100;
    private static final int LINE_GAP = 1;
    private static final int LABEL_H = 9;
    private static final int LABEL_GAP = 2;
    private static final int MSG_GAP = 10;
    private static final float RADIUS = 5.5F;

    private record Message(String senderKey, Component body, boolean outgoing) {}

    private record Bubble(Component sender, boolean outgoing, List<FormattedText> lines,
                          int labelX, int labelY, int x, int y, int width, int height) {}

    private final String locationId;
    private final List<Bubble> bubbles = new ArrayList<>();
    private float contentHeight = 1.0F;

    public VectorPdaScreen(String locationId) {
        super(Component.empty());
        this.locationId = locationId;
    }

    public static void accept(OpenVectorPdaPacket packet) {
        Minecraft.getInstance().setScreen(new VectorPdaScreen(packet.locationId()));
    }

    @Override
    protected void init() {
        super.init();
        layoutMessages();
        ProjectYUiSounds.pdaOpen();
    }

    private void layoutMessages() {
        bubbles.clear();
        Component location = Component.translatable("pda.raidpack.raid." + locationId + ".name");
        List<Message> messages = List.of(
                new Message("screen.raidpack.vector_pda.sender.vector",
                        Component.translatable("screen.raidpack.vector_pda.msg.vector_1", location), false),
                new Message("screen.raidpack.vector_pda.sender.griff",
                        Component.translatable("screen.raidpack.vector_pda.msg.griff_1"), true),
                new Message("screen.raidpack.vector_pda.sender.vector",
                        Component.translatable("screen.raidpack.vector_pda.msg.vector_2"), false),
                new Message("screen.raidpack.vector_pda.sender.griff",
                        Component.translatable("screen.raidpack.vector_pda.msg.griff_2"), true),
                new Message("screen.raidpack.vector_pda.sender.vector",
                        Component.translatable("screen.raidpack.vector_pda.msg.vector_3"), false),
                new Message("screen.raidpack.vector_pda.sender.griff",
                        Component.translatable("screen.raidpack.vector_pda.msg.griff_3"), true),
                new Message("screen.raidpack.vector_pda.sender.vector",
                        Component.translatable("screen.raidpack.vector_pda.msg.vector_4"), false)
        );
        int maxTextWidth = MAX_BUBBLE_W - PAD_X * 2;
        int y = 0;
        for (Message message : messages) {
            List<FormattedText> lines = new ArrayList<>(font.getSplitter().splitLines(message.body(), maxTextWidth, Style.EMPTY));
            if (lines.isEmpty()) lines.add(FormattedText.EMPTY);
            int textWidth = 0;
            for (FormattedText line : lines) {
                textWidth = Math.max(textWidth, font.width(line));
            }
            int bubbleW = Math.min(MAX_BUBBLE_W, Math.max(MIN_BUBBLE_W, textWidth) + PAD_X * 2);
            int bubbleH = PAD_Y * 2 + lines.size() * font.lineHeight
                    + Math.max(0, lines.size() - 1) * LINE_GAP;
            Component sender = Component.translatable(message.senderKey());
            int senderWidth = font.width(sender);
            int labelX = message.outgoing() ? MSG_W - senderWidth : 0;
            int bubbleX = message.outgoing() ? MSG_W - bubbleW : 0;
            bubbles.add(new Bubble(sender, message.outgoing(), List.copyOf(lines),
                    labelX, y, bubbleX, y + LABEL_H + LABEL_GAP, bubbleW, bubbleH));
            y += LABEL_H + LABEL_GAP + bubbleH + MSG_GAP;
        }
        contentHeight = Math.max(1, y - MSG_GAP);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        GlassTheme.drawBackdrop(g, width, height);
        float scale = Math.min(width / (float) VIRTUAL_WIDTH, height / (float) VIRTUAL_HEIGHT);
        float ox = (width - VIRTUAL_WIDTH * scale) * 0.5F;
        float oy = (height - VIRTUAL_HEIGHT * scale) * 0.5F;
        g.pose().pushPose();
        g.pose().translate(ox, oy, 0.0F);
        g.pose().scale(scale, scale, 1.0F);
        ExtendedGuiGraphics ui = new ExtendedGuiGraphics(g);
        GlassTheme.drawMinimalPanel(ui, PANEL_L, PANEL_T, PANEL_R, PANEL_B);

        Component header = Component.translatable("screen.raidpack.vector_pda.header");
        g.drawString(font, header, PANEL_L + 24, PANEL_T + 14, GlassTheme.ACCENT, false);
        Component location = Component.translatable("pda.raidpack.raid." + locationId + ".name");
        g.drawString(font, location, PANEL_R - 24 - font.width(location), PANEL_T + 14, GlassTheme.MUTED, false);
        Component title = Component.translatable("screen.raidpack.vector_pda.title");
        g.drawString(font, title, PANEL_L + 24, PANEL_T + 32, GlassTheme.TEXT, false);
        drawDivider(g, PANEL_T + 52);

        float fit = Math.min(1.0F, (MSG_BOTTOM - MSG_TOP) / Math.max(1.0F, contentHeight));
        float layoutX = MSG_X + MSG_W * (1.0F - fit) * 0.5F;
        g.pose().pushPose();
        g.pose().translate(layoutX, MSG_TOP, 0.0F);
        g.pose().scale(fit, fit, 1.0F);
        for (Bubble bubble : bubbles) {
            int senderColor = bubble.outgoing() ? 0xFF8EC8C1 : 0xFFFFAF32;
            g.drawString(font, bubble.sender(), bubble.labelX(), bubble.labelY(), senderColor, false);
            int fill = bubble.outgoing() ? 0xE61C2627 : 0xE62A2118;
            int border = bubble.outgoing() ? 0x995A8582 : 0x88FFAF32;
            GlassTheme.fillRoundRect(ui, bubble.x(), bubble.y(), bubble.x() + bubble.width(),
                    bubble.y() + bubble.height(), border, RADIUS);
            GlassTheme.fillRoundRect(ui, bubble.x() + 1, bubble.y() + 1,
                    bubble.x() + bubble.width() - 1, bubble.y() + bubble.height() - 1, fill, RADIUS - 1.0F);
            int textY = bubble.y() + PAD_Y;
            for (FormattedText line : bubble.lines()) {
                g.drawString(font, line.getString(), bubble.x() + PAD_X, textY, GlassTheme.TEXT, false);
                textY += font.lineHeight + LINE_GAP;
            }
        }
        g.pose().popPose();

        drawDivider(g, PANEL_B - 27);
        Component hint = Component.translatable("screen.raidpack.vector_pda.close_hint");
        g.drawString(font, hint, (VIRTUAL_WIDTH - font.width(hint)) / 2, PANEL_B - 17, GlassTheme.DIM, false);
        g.flush();
        g.pose().popPose();
    }

    private static void drawDivider(GuiGraphics g, int y) {
        g.fill(MSG_X, y, MSG_X + MSG_W, y + 1, GlassTheme.LINE);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        float scale = Math.min(width / (float) VIRTUAL_WIDTH, height / (float) VIRTUAL_HEIGHT);
        float ox = (width - VIRTUAL_WIDTH * scale) * 0.5F;
        float oy = (height - VIRTUAL_HEIGHT * scale) * 0.5F;
        double vx = (mouseX - ox) / scale;
        double vy = (mouseY - oy) / scale;
        if (button == 0 && (vx < PANEL_L || vx > PANEL_R || vy < PANEL_T || vy > PANEL_B)) {
            ProjectYUiSounds.click();
            onClose();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        ProjectYUiSounds.pdaClose();
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
