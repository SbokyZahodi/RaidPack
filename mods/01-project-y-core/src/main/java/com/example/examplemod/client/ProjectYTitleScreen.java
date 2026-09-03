package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.OptionsScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.gui.ModListScreen;
import org.lwjgl.glfw.GLFW;

/**
 * Project Y's title screen: a compact extraction-shooter command console
 * layered over a Minecraft-shaped Zone panorama.
 *
 * Modern UI is intentionally used at the drawing boundary rather than for
 * game flow. ExtendedGuiGraphics supplies the rounded geometry for the glass
 * panels and buttons, while vanilla Screen implementations keep the actual
 * world, server, options and mod-list actions compatible with Forge.
 */
public final class ProjectYTitleScreen extends Screen {
    private static final ResourceLocation BACKGROUND = new ResourceLocation(
            ExampleMod.MODID, "textures/gui/project_y_title_background.png");
    private static final int BACKGROUND_WIDTH = 1536;
    private static final int BACKGROUND_HEIGHT = 1024;

    private static final int DESIGN_WIDTH = 1280;
    private static final int DESIGN_HEIGHT = 720;
    private static final int COLOR_TEXT = 0xFFF2EEE5;
    private static final int COLOR_MUTED = 0xFFB0B9B2;
    private static final int COLOR_DIM = 0xFF74817A;
    private static final int COLOR_ACCENT = 0xFFFFB347;
    private static final int COLOR_ACCENT_SOFT = 0xFF9A6A35;
    private static final int COLOR_ACCENT_GLOW = 0x553D3020;
    private static final int COLOR_PANEL = 0xBF101A1C;
    private static final int COLOR_BUTTON = 0xB31A292A;
    private static final int COLOR_BUTTON_HOVER = 0xDC35433D;
    private static final int COLOR_BUTTON_BORDER = 0x7A6C8176;
    private static final int COLOR_BUTTON_BORDER_HOVER = 0xD3FFB347;

    private static final int MENU_LEFT = 421;
    private static final int MENU_TOP = 190;
    private static final int MENU_RIGHT = 859;
    private static final int MENU_BOTTOM = 594;
    private static final ButtonSpec[] BUTTONS = {
            new ButtonSpec("ОДИНОЧНАЯ ИГРА", "ВЫБРАТЬ ИЛИ СОЗДАТЬ РЕЙД", 443, 278, 394, 48,
                    ButtonAction.SINGLEPLAYER),
            new ButtonSpec("СЕТЕВАЯ ИГРА", "ПОДКЛЮЧИТЬСЯ К СЕРВЕРУ", 443, 336, 394, 48,
                    ButtonAction.MULTIPLAYER),
            new ButtonSpec("МОДЫ", "СОБРАННЫЕ СИСТЕМЫ ЗОНЫ", 443, 408, 190, 44,
                    ButtonAction.MODS),
            new ButtonSpec("НАСТРОЙКИ", "ПАРАМЕТРЫ КЛИЕНТА", 647, 408, 190, 44,
                    ButtonAction.OPTIONS),
            new ButtonSpec("ВЫХОД", "ЗАВЕРШИТЬ СЕАНС", 443, 526, 394, 44,
                    ButtonAction.QUIT),
    };

    private float layoutScale = 1.0F;
    private float originX;
    private float originY;
    private int focusedButton;

    public ProjectYTitleScreen(Screen vanillaTitleScreen) {
        super(Component.literal("Project Y"));
    }

    @Override
    protected void init() {
        updateLayout();
        focusedButton = 0;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        updateLayout();
        double designMouseX = toDesignX(mouseX);
        double designMouseY = toDesignY(mouseY);

        drawBackground(graphics);
        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            drawHeader(graphics);
            drawMenu(graphics, modern, designMouseX, designMouseY);
        } finally {
            graphics.pose().popPose();
        }
    }

    private void drawBackground(GuiGraphics graphics) {
        graphics.fill(0, 0, width, height, 0xFF080D0E);

        float scale = Math.max(width / (float) BACKGROUND_WIDTH, height / (float) BACKGROUND_HEIGHT);
        graphics.pose().pushPose();
        graphics.pose().translate(width * 0.5F, height * 0.5F, 0.0F);
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.blit(BACKGROUND, -BACKGROUND_WIDTH / 2, -BACKGROUND_HEIGHT / 2, 0,
                0, 0, BACKGROUND_WIDTH, BACKGROUND_HEIGHT, BACKGROUND_WIDTH, BACKGROUND_HEIGHT);
        graphics.pose().popPose();

        // A dark glass wash keeps the generated scene readable at every GUI
        // scale and intentionally leaves the amber horizon visible.
        graphics.fill(0, 0, width, height, 0x9A071012);
        graphics.fill(0, 0, Math.round(width * 0.56F), height, 0x26101D1D);
        graphics.fill(0, Math.round(height * 0.72F), width, height, 0x32101617);
    }

    private void drawHeader(GuiGraphics graphics) {
        int headerLeft = MENU_LEFT + 2;
        drawText(graphics, "PROJECT Y", headerLeft, 52, COLOR_TEXT, 28);
        drawText(graphics, "THE ZONE // EXTRACTION PROTOCOL", headerLeft + 2, 86, COLOR_ACCENT, 10);
        graphics.fill(headerLeft + 2, 105, headerLeft + 270, 107, COLOR_ACCENT_SOFT);
        graphics.fill(headerLeft + 274, 105, MENU_RIGHT - 46, 107, 0x333D4B45);
    }

    private void drawMenu(GuiGraphics graphics, ExtendedGuiGraphics modern,
                          double mouseX, double mouseY) {
        drawGlassPanel(graphics, modern, MENU_LEFT, MENU_TOP, MENU_RIGHT, MENU_BOTTOM, COLOR_PANEL);
        drawText(graphics, "ВЫХОД В ЗОНУ", MENU_LEFT + 22, MENU_TOP + 19, COLOR_TEXT, 16);
        drawText(graphics, "ПОДГОТОВКА К ВЫХОДУ", MENU_LEFT + 23,
                MENU_TOP + 41, COLOR_DIM, 9);
        graphics.fill(MENU_LEFT + 22, MENU_TOP + 57, MENU_RIGHT - 22, MENU_TOP + 58, COLOR_ACCENT_SOFT);

        for (int index = 0; index < BUTTONS.length; index++) {
            ButtonSpec button = BUTTONS[index];
            drawGlassButton(graphics, modern, button, index == focusedButton,
                    inside(mouseX, mouseY, button.left(), button.top(), button.right(), button.bottom()));
        }

    }

    private void drawGlassButton(GuiGraphics graphics, ExtendedGuiGraphics modern, ButtonSpec button,
                                 boolean focused, boolean hovered) {
        boolean active = focused || hovered;
        int outer = active ? COLOR_BUTTON_BORDER_HOVER : COLOR_BUTTON_BORDER;
        int inner = active ? COLOR_BUTTON_HOVER : COLOR_BUTTON;
        modern.setColor(outer);
        modern.fillRoundRect(button.left() - 1, button.top() - 1, button.right() + 1, button.bottom() + 1, 6.0F);
        modern.setColor(inner);
        modern.fillRoundRect(button.left(), button.top(), button.right(), button.bottom(), 5.0F);

        // Modern UI glass recipe: top highlight, restrained side glint and an
        // accent rail that becomes brighter on focus/hover.
        modern.setColor(active ? 0xA9FFF0C4 : 0x505A7068);
        modern.fillRoundRect(button.left() + 2, button.top() + 2,
                button.right() - 2, button.top() + 4, 2.0F);
        graphics.fill(button.left() + 8, button.top() + 9, button.left() + 10,
                button.bottom() - 9, active ? COLOR_ACCENT : COLOR_ACCENT_SOFT);
        graphics.fill(button.right() - 10, button.top() + 10, button.right() - 8,
                button.bottom() - 10, active ? 0x668EA79A : 0x263D504B);

        int textColor = active ? COLOR_TEXT : COLOR_MUTED;
        int labelY = button.height() >= 47 ? button.top() + 11 : button.top() + 9;
        drawTextCentered(graphics, button.label(), button.left(), button.right(), labelY, textColor, 13);
        drawTextCentered(graphics, button.hint(), button.left(), button.right(), button.bottom() - 13,
                active ? COLOR_ACCENT : COLOR_DIM, 8);
    }

    private void drawGlassPanel(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                int left, int top, int right, int bottom, int color) {
        modern.setColor(0x604F6761);
        modern.fillRoundRect(left - 1, top - 1, right + 1, bottom + 1, 10.0F);
        modern.setColor(color);
        modern.fillRoundRect(left, top, right, bottom, 9.0F);
        modern.setColor(0x5F789087);
        modern.fillRoundRect(left + 2, top + 2, right - 2, top + 5, 3.0F);
        graphics.fill(left + 17, top + 6, left + 19, bottom - 7, 0x263E504A);
        graphics.fill(right - 19, top + 7, right - 17, bottom - 8, 0x182C3B37);
    }

    private void activate(int index) {
        if (index < 0 || index >= BUTTONS.length) {
            return;
        }
        focusedButton = index;
        switch (BUTTONS[index].action()) {
            case SINGLEPLAYER -> minecraft.setScreen(new ProjectYWorldSelectionScreen(this));
            case MULTIPLAYER -> minecraft.setScreen(new JoinMultiplayerScreen(this));
            case MODS -> minecraft.setScreen(new ModListScreen(this));
            case OPTIONS -> minecraft.setScreen(new OptionsScreen(this, minecraft.options));
            case QUIT -> minecraft.stop();
        }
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
        // Title screens traditionally keep Escape inert.
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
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
        return Math.floorMod(current + direction, BUTTONS.length);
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
        SINGLEPLAYER, MULTIPLAYER, MODS, OPTIONS, QUIT
    }
}
