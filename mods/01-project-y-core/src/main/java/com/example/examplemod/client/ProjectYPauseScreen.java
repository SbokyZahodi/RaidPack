package com.example.examplemod.client;

import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.GenericDirtMessageScreen;
import net.minecraft.client.gui.screens.OptionsScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.ShareToLanScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.Locale;

/**
 * Project Y pause menu, rebuilt around a flow layout: the panel wraps its
 * content top-to-bottom (header -&gt; buttons -&gt; exit divider -&gt; footer) with
 * fixed paddings, so there is no leftover void at the bottom. Visual language
 * matches the title screen: dark glass, double header rule, two-line glass
 * buttons with amber rails.
 */
public final class ProjectYPauseScreen extends Screen {
    // ---- design canvas ----
    private static final int DESIGN_WIDTH = 1280;
    private static final int DESIGN_HEIGHT = 720;

    // ---- panel geometry: width fixed, height derived from content ----
    private static final int PANEL_WIDTH = 480;
    private static final int PANEL_LEFT = (DESIGN_WIDTH - PANEL_WIDTH) / 2;
    private static final int PANEL_RIGHT = PANEL_LEFT + PANEL_WIDTH;
    private static final int PAD = 24;

    // Header: title + subtitle + rule + spacing before the first button.
    private static final int HEADER_HEIGHT = 86;
    private static final int TITLE_Y = 22;
    private static final int SUBTITLE_Y = 46;
    private static final int RULE_Y = 64;

    // Buttons: three actions, a labelled divider, then the exit action.
    private static final int BUTTON_WIDTH = PANEL_WIDTH - PAD * 2;
    private static final int BUTTON_LEFT = PANEL_LEFT + PAD;
    private static final int BUTTON_HEIGHT = 50;
    private static final int BUTTON_GAP = 10;
    private static final int DIVIDER_HEIGHT = 30;
    private static final int BUTTONS_HEIGHT =
            4 * BUTTON_HEIGHT + 2 * BUTTON_GAP + DIVIDER_HEIGHT;

    // Footer: gap, 1px rule, two text rows, bottom padding.
    private static final int FOOTER_GAP = 18;
    private static final int FOOTER_ROW_STEP = 14;
    private static final int FOOTER_BOTTOM_PAD = 16;
    private static final int FOOTER_HEIGHT = FOOTER_GAP + 1 + 13 + FOOTER_ROW_STEP + 9 + FOOTER_BOTTOM_PAD;

    private static final int PANEL_HEIGHT = HEADER_HEIGHT + BUTTONS_HEIGHT + FOOTER_HEIGHT;
    private static final int PANEL_TOP = (DESIGN_HEIGHT - PANEL_HEIGHT) / 2;
    private static final int PANEL_BOTTOM = PANEL_TOP + PANEL_HEIGHT;

    // ---- palette ----
    private static final int COLOR_TEXT = GlassTheme.TEXT;
    private static final int COLOR_MUTED = GlassTheme.MUTED;
    private static final int COLOR_DIM = GlassTheme.DIM;
    private static final int COLOR_ACCENT = GlassTheme.ACCENT_HUD;
    private static final int COLOR_ACCENT_SOFT = GlassTheme.ACCENT_SOFT_HUD;

    private static final ButtonSpec[] BUTTONS = {
            new ButtonSpec("ВЕРНУТЬСЯ В ЗОНУ", "ПРОДОЛЖИТЬ ТЕКУЩИЙ СЕАНС", 0, ButtonAction.RESUME),
            new ButtonSpec("НАСТРОЙКИ", "ГРАФИКА  •  ЗВУК  •  УПРАВЛЕНИЕ", 1, ButtonAction.OPTIONS),
            new ButtonSpec("ОТКРЫТЬ В ЛОКАЛЬНУЮ СЕТЬ", "LAN-СЕАНС ДЛЯ ДРУГИХ СТАЛКЕРОВ", 2, ButtonAction.LAN),
            new ButtonSpec("ВЫЙТИ В ГЛАВНОЕ МЕНЮ", "МИР БУДЕТ СОХРАНЁН", 3, ButtonAction.QUIT_TO_TITLE),
    };

    private float layoutScale = 1.0F;
    private float originX;
    private float originY;
    private int focusedButton;

    public ProjectYPauseScreen() {
        super(Component.literal("Project Y — Pause"));
    }

    // ---- lifecycle ----

    @Override
    protected void init() {
        updateLayout();
        focusedButton = 0;
        if (!isEnabled(BUTTONS[focusedButton].action())) {
            focusedButton = nextFocusable(focusedButton, 1);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        updateLayout();
        double designMouseX = toDesignX(mouseX);
        double designMouseY = toDesignY(mouseY);

        GlassTheme.drawBackdrop(graphics, width, height);
        graphics.fill(0, 0, width, height, 0x50000000);

        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            GlassTheme.drawMenuPanel(modern, graphics, PANEL_LEFT, PANEL_TOP, PANEL_RIGHT, PANEL_BOTTOM);
            drawHeader(graphics);
            drawButtons(graphics, modern, designMouseX, designMouseY);
            drawExitDivider(graphics);
            drawFooter(graphics);
        } finally {
            graphics.pose().popPose();
        }
    }

    // ---- sections ----

    private void drawHeader(GuiGraphics graphics) {
        drawText(graphics, "СЕАНС ПРИОСТАНОВЛЕН", PANEL_LEFT + PAD, PANEL_TOP + TITLE_Y,
                COLOR_TEXT, 16);
        drawText(graphics, "ЗОНА ЖДЁТ  //  ВЫБЕРИ ДЕЙСТВИЕ",
                PANEL_LEFT + PAD + 1, PANEL_TOP + SUBTITLE_Y, COLOR_DIM, 9);
        drawTextRight(graphics, sessionLabel(), PANEL_RIGHT - PAD, PANEL_TOP + SUBTITLE_Y,
                COLOR_MUTED, 8);

        int ruleY = PANEL_TOP + RULE_Y;
        graphics.fill(PANEL_LEFT + PAD, ruleY, PANEL_LEFT + PAD + 248, ruleY + 1,
                COLOR_ACCENT_SOFT);
        graphics.fill(PANEL_LEFT + PAD + 252, ruleY, PANEL_RIGHT - PAD, ruleY + 1,
                GlassTheme.LINE);
    }

    private void drawButtons(GuiGraphics graphics, ExtendedGuiGraphics modern,
                             double mouseX, double mouseY) {
        for (int index = 0; index < BUTTONS.length; index++) {
            ButtonSpec button = BUTTONS[index];
            boolean enabled = isEnabled(button.action());
            boolean active = enabled && (index == focusedButton
                    || inside(mouseX, mouseY, button.left(), button.top(),
                    button.right(), button.bottom()));
            GlassTheme.drawMenuButton(modern, graphics, button.left(), button.top(),
                    button.right(), button.bottom(), active, enabled,
                    COLOR_ACCENT, COLOR_ACCENT_SOFT);

            int labelColor = !enabled ? COLOR_DIM : active ? COLOR_TEXT : COLOR_MUTED;
            int hintColor = !enabled ? COLOR_DIM : active ? COLOR_ACCENT : COLOR_DIM;
            drawTextCentered(graphics, button.label(), button.left(), button.right(),
                    button.top() + 10, labelColor, 12);
            drawTextCentered(graphics, button.hint(), button.left(), button.right(),
                    button.bottom() - 14, hintColor, 7);
        }
    }

    /** Two short rails with a text gap: no full-width line at screen centre. */
    private void drawExitDivider(GuiGraphics graphics) {
        int zoneTop = buttonsTop() + 3 * BUTTON_HEIGHT + 2 * BUTTON_GAP;
        int centerY = zoneTop + DIVIDER_HEIGHT / 2;
        String label = "З А В Е Р Ш Е Н И Е";
        int centerX = (PANEL_LEFT + PANEL_RIGHT) / 2;
        int gapHalf = textWidth(label, 7) / 2 + 12;
        graphics.fill(BUTTON_LEFT, centerY, centerX - gapHalf, centerY + 1, GlassTheme.LINE);
        graphics.fill(centerX + gapHalf, centerY, BUTTON_LEFT + BUTTON_WIDTH, centerY + 1,
                GlassTheme.LINE);
        drawTextCentered(graphics, label, centerX - gapHalf, centerX + gapHalf,
                centerY - 4, COLOR_DIM, 7);
    }

    private void drawFooter(GuiGraphics graphics) {
        int lineY = buttonsTop() + BUTTONS_HEIGHT + FOOTER_GAP;
        graphics.fill(PANEL_LEFT + PAD, lineY, PANEL_RIGHT - PAD, lineY + 1, GlassTheme.LINE);
        drawText(graphics, "PROJECT Y", PANEL_LEFT + PAD, lineY + 13, COLOR_DIM, 8);
        drawTextRight(graphics, "ESC  ПРОДОЛЖИТЬ", PANEL_RIGHT - PAD, lineY + 13,
                COLOR_MUTED, 8);
        drawText(graphics, "↑ ↓  ВЫБОР      ENTER  ПОДТВЕРДИТЬ",
                PANEL_LEFT + PAD, lineY + 13 + FOOTER_ROW_STEP, COLOR_DIM, 7);
    }

    // ---- flow geometry: every Y derives from the button stack ----

    private static int buttonsTop() {
        return PANEL_TOP + HEADER_HEIGHT;
    }

    private static int buttonTop(int slot) {
        int base = buttonsTop();
        if (slot < 3) {
            return base + slot * (BUTTON_HEIGHT + BUTTON_GAP);
        }
        return base + 3 * BUTTON_HEIGHT + 2 * BUTTON_GAP + DIVIDER_HEIGHT;
    }

    // ---- session ----

    private String sessionLabel() {
        String base = minecraft.isLocalServer() ? "ЛОКАЛЬНЫЙ СЕАНС" : "СЕТЕВОЙ СЕАНС";
        if (minecraft.level != null) {
            long dayTime = minecraft.level.getDayTime() % 24000L;
            int hours = (int) ((dayTime / 1000L + 6L) % 24L);
            int minutes = (int) ((dayTime % 1000L) * 60L / 1000L);
            base += String.format(Locale.ROOT, "  //  %02d:%02d", hours, minutes);
        }
        return base;
    }

    // ---- actions ----

    private void activate(int index) {
        if (index < 0 || index >= BUTTONS.length || !isEnabled(BUTTONS[index].action())) {
            return;
        }
        focusedButton = index;
        switch (BUTTONS[index].action()) {
            case RESUME -> minecraft.setScreen(null);
            case OPTIONS -> minecraft.setScreen(new OptionsScreen(this, minecraft.options));
            case LAN -> minecraft.setScreen(new ShareToLanScreen(this));
            case QUIT_TO_TITLE -> quitToTitle();
        }
    }

    private void quitToTitle() {
        boolean localServer = minecraft.isLocalServer();
        if (minecraft.level != null) {
            minecraft.level.disconnect();
        }
        if (localServer) {
            minecraft.clearLevel(new GenericDirtMessageScreen(Component.translatable("menu.savingLevel")));
        } else {
            minecraft.clearLevel();
        }
        // Opening the vanilla title screen is intentional: the Forge opening
        // hook immediately swaps it for Project Y's custom title screen.
        minecraft.setScreen(new TitleScreen(false));
    }

    // ---- input ----

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return true;
        }
        int target = buttonAt(toDesignX(mouseX), toDesignY(mouseY));
        if (target >= 0) {
            activate(target);
        }
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            minecraft.setScreen(null);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_DOWN || keyCode == GLFW.GLFW_KEY_RIGHT) {
            focusedButton = nextFocusable(focusedButton, 1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_UP || keyCode == GLFW.GLFW_KEY_LEFT) {
            focusedButton = nextFocusable(focusedButton, -1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER
                || keyCode == GLFW.GLFW_KEY_SPACE) {
            activate(focusedButton);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private boolean isEnabled(ButtonAction action) {
        return action != ButtonAction.LAN || minecraft.isLocalServer();
    }

    private int buttonAt(double mouseX, double mouseY) {
        for (int index = 0; index < BUTTONS.length; index++) {
            ButtonSpec button = BUTTONS[index];
            if (isEnabled(button.action())
                    && inside(mouseX, mouseY, button.left(), button.top(),
                    button.right(), button.bottom())) {
                return index;
            }
        }
        return -1;
    }

    private int nextFocusable(int current, int direction) {
        int candidate = current;
        for (int attempts = 0; attempts < BUTTONS.length; attempts++) {
            candidate = Math.floorMod(candidate + direction, BUTTONS.length);
            if (isEnabled(BUTTONS[candidate].action())) {
                return candidate;
            }
        }
        return current;
    }

    // ---- layout mapping (design space) ----

    private void updateLayout() {
        layoutScale = Math.min(width / (float) DESIGN_WIDTH, height / (float) DESIGN_HEIGHT);
        originX = (width - DESIGN_WIDTH * layoutScale) * 0.5F;
        originY = (height - DESIGN_HEIGHT * layoutScale) * 0.5F;
    }

    private double toDesignX(double mouseX) {
        return (mouseX - originX) / layoutScale;
    }

    private double toDesignY(double mouseY) {
        return (mouseY - originY) / layoutScale;
    }

    private static boolean inside(double x, double y, int left, int top, int right, int bottom) {
        return x >= left && x < right && y >= top && y < bottom;
    }

    // ---- text helpers ----

    private void drawText(GuiGraphics graphics, String text, int x, int y, int color, int size) {
        graphics.pose().pushPose();
        float scale = size / 9.0F;
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, Component.literal(text), Math.round(x / scale),
                Math.round(y / scale), color, true);
        graphics.pose().popPose();
    }

    private void drawTextCentered(GuiGraphics graphics, String text, int left, int right,
                                  int y, int color, int size) {
        int textWidth = Math.round(font.width(text) * (size / 9.0F));
        drawText(graphics, text, left + (right - left - textWidth) / 2, y, color, size);
    }

    private void drawTextRight(GuiGraphics graphics, String text, int right, int y,
                               int color, int size) {
        int textWidth = Math.round(font.width(text) * (size / 9.0F));
        drawText(graphics, text, right - textWidth, y, color, size);
    }

    private int textWidth(String text, int size) {
        return Math.round(font.width(text) * (size / 9.0F));
    }

    private record ButtonSpec(String label, String hint, int slot, ButtonAction action) {
        int left() {
            return BUTTON_LEFT;
        }

        int top() {
            return buttonTop(slot);
        }

        int right() {
            return BUTTON_LEFT + BUTTON_WIDTH;
        }

        int bottom() {
            return top() + BUTTON_HEIGHT;
        }
    }

    private enum ButtonAction {
        RESUME, OPTIONS, LAN, QUIT_TO_TITLE
    }
}
