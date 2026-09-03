package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.client.gui.screens.achievement.StatsScreen;
import net.minecraft.client.gui.screens.GenericDirtMessageScreen;
import net.minecraft.client.gui.screens.OptionsScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.ShareToLanScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.gui.ModListScreen;
import org.lwjgl.glfw.GLFW;

/** Project Y's pause menu, keeping the active world visible under a dark glass wash. */
public final class ProjectYPauseScreen extends Screen {
    private static final int DESIGN_WIDTH = 1280;
    private static final int DESIGN_HEIGHT = 720;
    private static final int PANEL_LEFT = 386;
    private static final int PANEL_TOP = 70;
    private static final int PANEL_RIGHT = 894;
    private static final int PANEL_BOTTOM = 650;

    private static final int COLOR_TEXT = 0xFFF2EEE5;
    private static final int COLOR_MUTED = 0xFFB0B9B2;
    private static final int COLOR_DIM = 0xFF74817A;
    private static final int COLOR_ACCENT = 0xFFFFB347;
    private static final int COLOR_ACCENT_SOFT = 0xFF9A6A35;
    private static final int COLOR_PANEL = 0xD0101A1C;
    private static final int COLOR_BUTTON = 0xB31A292A;
    private static final int COLOR_BUTTON_HOVER = 0xDC35433D;
    private static final int COLOR_BUTTON_BORDER = 0x7A6C8176;
    private static final int COLOR_BUTTON_BORDER_HOVER = 0xD3FFB347;
    private static final int COLOR_BUTTON_DISABLED = 0x55141D1E;
    private static final int COLOR_BORDER_DISABLED = 0x3A46524E;

    private static final ButtonSpec[] BUTTONS = {
            new ButtonSpec("ВЕРНУТЬСЯ В ЗОНУ", "ПРОДОЛЖИТЬ РЕЙД", 420, 154, 440, 48,
                    ButtonAction.RESUME),
            new ButtonSpec("ДОСТИЖЕНИЯ", "ПРОТОКОЛ ПРОГРЕССА", 420, 214, 210, 44,
                    ButtonAction.ADVANCEMENTS),
            new ButtonSpec("СТАТИСТИКА", "ОТЧЁТ ЭКСПЕДИЦИИ", 650, 214, 210, 44,
                    ButtonAction.STATS),
            new ButtonSpec("НАСТРОЙКИ", "ПАРАМЕТРЫ КЛИЕНТА", 420, 270, 210, 44,
                    ButtonAction.OPTIONS),
            new ButtonSpec("МОДЫ", "СИСТЕМЫ ЗОНЫ", 650, 270, 210, 44,
                    ButtonAction.MODS),
            new ButtonSpec("ОТКРЫТЬ В ЛОКАЛЬНУЮ СЕТЬ", "ДАТЬ ДОСТУП СОЮЗНИКАМ", 420, 326, 440, 44,
                    ButtonAction.LAN),
            new ButtonSpec("ВЫЙТИ В ГЛАВНОЕ МЕНЮ", "СОХРАНИТЬ И ЗАВЕРШИТЬ РЕЙД", 420, 522, 440, 48,
                    ButtonAction.QUIT_TO_TITLE),
    };

    private float layoutScale = 1.0F;
    private float originX;
    private float originY;
    private int focusedButton;

    public ProjectYPauseScreen() {
        super(Component.literal("Project Y — Pause"));
    }

    @Override
    protected void init() {
        updateLayout();
        focusedButton = 0;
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

        // The 3D world has already been rendered beneath this screen. Keep it
        // visible and add only the restrained Zone colour wash.
        graphics.fill(0, 0, width, height, 0xA8071012);
        graphics.fill(0, 0, width, Math.round(height * 0.18F), 0x32141F1D);
        graphics.fill(0, Math.round(height * 0.78F), width, height, 0x42101617);

        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            drawPanel(graphics, modern, designMouseX, designMouseY);
        } finally {
            graphics.pose().popPose();
        }
    }

    private void drawPanel(GuiGraphics graphics, ExtendedGuiGraphics modern,
                           double mouseX, double mouseY) {
        drawGlassPanel(graphics, modern, PANEL_LEFT, PANEL_TOP, PANEL_RIGHT, PANEL_BOTTOM);
        drawText(graphics, "СЕАНС ПРИОСТАНОВЛЕН", PANEL_LEFT + 26, PANEL_TOP + 22, COLOR_TEXT, 16);
        drawText(graphics, "КОНТРОЛЬНЫЙ КАНАЛ // СОХРАНЕНИЕ КООРДИНАТ", PANEL_LEFT + 27,
                PANEL_TOP + 45, COLOR_DIM, 8);
        graphics.fill(PANEL_LEFT + 26, PANEL_TOP + 63, PANEL_RIGHT - 26,
                PANEL_TOP + 64, COLOR_ACCENT_SOFT);
        drawText(graphics, "PROJECT Y // ZONE PROTOCOL", PANEL_LEFT + 28,
                PANEL_BOTTOM - 26, COLOR_DIM, 8);
        drawText(graphics, "ESC  ПРОДОЛЖИТЬ", PANEL_RIGHT - 130,
                PANEL_BOTTOM - 26, COLOR_MUTED, 8);

        graphics.fill(PANEL_LEFT + 28, 408, PANEL_RIGHT - 28, 409, 0x423E514A);
        drawText(graphics, "УПРАВЛЕНИЕ СЕАНСОМ", PANEL_LEFT + 28, 421, COLOR_ACCENT, 8);

        for (int index = 0; index < BUTTONS.length; index++) {
            ButtonSpec button = BUTTONS[index];
            drawGlassButton(graphics, modern, button, index == focusedButton,
                    inside(mouseX, mouseY, button.left(), button.top(), button.right(), button.bottom()),
                    isEnabled(button.action()));
        }
    }

    private void drawGlassButton(GuiGraphics graphics, ExtendedGuiGraphics modern, ButtonSpec button,
                                 boolean focused, boolean hovered, boolean enabled) {
        boolean active = enabled && (focused || hovered);
        int outer = !enabled ? COLOR_BORDER_DISABLED
                : active ? COLOR_BUTTON_BORDER_HOVER : COLOR_BUTTON_BORDER;
        int inner = !enabled ? COLOR_BUTTON_DISABLED : active ? COLOR_BUTTON_HOVER : COLOR_BUTTON;
        modern.setColor(outer);
        modern.fillRoundRect(button.left() - 1, button.top() - 1, button.right() + 1,
                button.bottom() + 1, 6.0F);
        modern.setColor(inner);
        modern.fillRoundRect(button.left(), button.top(), button.right(), button.bottom(), 5.0F);
        modern.setColor(!enabled ? 0x251E2B2A : active ? 0xA9FFF0C4 : 0x505A7068);
        modern.fillRoundRect(button.left() + 2, button.top() + 2, button.right() - 2,
                button.top() + 4, 2.0F);
        graphics.fill(button.left() + 8, button.top() + 8, button.left() + 10,
                button.bottom() - 8, !enabled ? 0x303F4843 : active ? COLOR_ACCENT : COLOR_ACCENT_SOFT);
        graphics.fill(button.right() - 10, button.top() + 9, button.right() - 8,
                button.bottom() - 9, active ? 0x668EA79A : 0x263D504B);

        int textColor = !enabled ? COLOR_DIM : active ? COLOR_TEXT : COLOR_MUTED;
        int labelSize = button.height() >= 47 ? 12 : 10;
        drawTextCentered(graphics, button.label(), button.left(), button.right(),
                button.height() >= 47 ? button.top() + 10 : button.top() + 8, textColor, labelSize);
        drawTextCentered(graphics, button.hint(), button.left(), button.right(),
                button.bottom() - 12, !enabled ? COLOR_DIM : active ? COLOR_ACCENT : COLOR_DIM, 7);
    }

    private void drawGlassPanel(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                int left, int top, int right, int bottom) {
        modern.setColor(0x604F6761);
        modern.fillRoundRect(left - 1, top - 1, right + 1, bottom + 1, 10.0F);
        modern.setColor(COLOR_PANEL);
        modern.fillRoundRect(left, top, right, bottom, 9.0F);
        modern.setColor(0x5F789087);
        modern.fillRoundRect(left + 2, top + 2, right - 2, top + 5, 3.0F);
        graphics.fill(left + 17, top + 6, left + 19, bottom - 7, 0x263E504A);
        graphics.fill(right - 19, top + 7, right - 17, bottom - 8, 0x182C3B37);
    }

    private void activate(int index) {
        if (index < 0 || index >= BUTTONS.length || !isEnabled(BUTTONS[index].action())) {
            return;
        }
        focusedButton = index;
        switch (BUTTONS[index].action()) {
            case RESUME -> minecraft.setScreen(null);
            case ADVANCEMENTS -> minecraft.setScreen(new AdvancementsScreen(
                    minecraft.player.connection.getAdvancements()));
            case STATS -> minecraft.setScreen(new StatsScreen(this, minecraft.player.getStats()));
            case OPTIONS -> minecraft.setScreen(new OptionsScreen(this, minecraft.options));
            case MODS -> minecraft.setScreen(new ModListScreen(this));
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
            if (inside(mouseX, mouseY, button.left(), button.top(), button.right(), button.bottom())) {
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

    private void drawText(GuiGraphics graphics, String text, int x, int y, int color, int size) {
        graphics.pose().pushPose();
        float scale = size / 9.0F;
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, Component.literal(text), Math.round(x / scale), Math.round(y / scale), color, true);
        graphics.pose().popPose();
    }

    private void drawTextCentered(GuiGraphics graphics, String text, int left, int right,
                                  int y, int color, int size) {
        int textWidth = Math.round(font.width(text) * (size / 9.0F));
        drawText(graphics, text, left + (right - left - textWidth) / 2, y, color, size);
    }

    private record ButtonSpec(String label, String hint, int left, int top, int width, int height,
                              ButtonAction action) {
        int right() {
            return left + width;
        }

        int bottom() {
            return top + height;
        }
    }

    private enum ButtonAction {
        RESUME, ADVANCEMENTS, STATS, OPTIONS, MODS, LAN, QUIT_TO_TITLE
    }
}
