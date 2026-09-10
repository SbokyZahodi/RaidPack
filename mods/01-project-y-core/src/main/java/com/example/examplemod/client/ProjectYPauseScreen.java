package com.example.examplemod.client;

import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.client.gui.screens.achievement.StatsScreen;
import net.minecraft.client.gui.screens.GenericDirtMessageScreen;
import net.minecraft.client.gui.screens.OptionsScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.ShareToLanScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.gui.ModListScreen;
import org.lwjgl.glfw.GLFW;

/**
 * Minimal Project Y pause menu: a narrow single-column stack on the shared
 * dark-glass material. One line per button, no hint sub-rows, no side rails,
 * no gloss stripes — only the GlassTheme palette (text / muted / dim / amber).
 */
public final class ProjectYPauseScreen extends Screen {
    private static final int DESIGN_WIDTH = 1280;
    private static final int DESIGN_HEIGHT = 720;

    private static final int PANEL_LEFT = 440;
    private static final int PANEL_TOP = 128;
    private static final int PANEL_RIGHT = 840;
    private static final int PANEL_BOTTOM = 596;

    private static final int BUTTON_LEFT = 464;
    private static final int BUTTON_WIDTH = 352;
    private static final int BUTTON_HEIGHT = 36;
    private static final int BUTTON_GAP = 8;
    private static final int BUTTON_TOP = 200;

    private static final int COLOR_TEXT = GlassTheme.TEXT;
    private static final int COLOR_MUTED = GlassTheme.MUTED;
    private static final int COLOR_DIM = GlassTheme.DIM;
    private static final int COLOR_ACCENT = GlassTheme.ACCENT_HUD;
    private static final int COLOR_ACCENT_SOFT = GlassTheme.ACCENT_SOFT_HUD;

    /** Gap before the destructive exit action, with a 1px separator line. */
    private static final int EXIT_SLOT = 7;

    private static final ButtonSpec[] BUTTONS = {
            new ButtonSpec("ВЕРНУТЬСЯ В ЗОНУ", 0, ButtonAction.RESUME, true),
            new ButtonSpec("ДОСТИЖЕНИЯ", 1, ButtonAction.ADVANCEMENTS, false),
            new ButtonSpec("СТАТИСТИКА", 2, ButtonAction.STATS, false),
            new ButtonSpec("НАСТРОЙКИ", 3, ButtonAction.OPTIONS, false),
            new ButtonSpec("МОДЫ", 4, ButtonAction.MODS, false),
            new ButtonSpec("ОТКРЫТЬ В ЛОКАЛЬНУЮ СЕТЬ", 5, ButtonAction.LAN, false),
            new ButtonSpec("ВЫЙТИ В ГЛАВНОЕ МЕНЮ", EXIT_SLOT, ButtonAction.QUIT_TO_TITLE, false),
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
        // visible under the shared dark-glass wash from the style guide.
        GlassTheme.drawBackdrop(graphics, width, height);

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
        GlassTheme.drawMinimalPanel(modern, PANEL_LEFT, PANEL_TOP, PANEL_RIGHT, PANEL_BOTTOM);

        drawText(graphics, "СЕАНС ПРИОСТАНОВЛЕН", PANEL_LEFT + 24, PANEL_TOP + 22, COLOR_TEXT, 15);
        graphics.fill(PANEL_LEFT + 24, PANEL_TOP + 52, PANEL_RIGHT - 24,
                PANEL_TOP + 53, COLOR_ACCENT_SOFT);

        for (int index = 0; index < BUTTONS.length; index++) {
            ButtonSpec button = BUTTONS[index];
            drawMinimalButton(graphics, modern, button, index == focusedButton,
                    inside(mouseX, mouseY, button.left(), button.top(), button.right(), button.bottom()),
                    isEnabled(button.action()));
        }

        // Quiet separator ahead of the destructive action instead of a
        // dedicated section header that would leave a hollow gap in the stack.
        int separatorY = slotTop(EXIT_SLOT) - 12;
        graphics.fill(BUTTON_LEFT, separatorY, BUTTON_LEFT + BUTTON_WIDTH,
                separatorY + 1, GlassTheme.LINE);

        drawText(graphics, "PROJECT Y", PANEL_LEFT + 24,
                PANEL_BOTTOM - 24, COLOR_DIM, 8);
        drawText(graphics, "ESC  ПРОДОЛЖИТЬ", PANEL_RIGHT - 118,
                PANEL_BOTTOM - 24, COLOR_MUTED, 8);
    }

    private void drawMinimalButton(GuiGraphics graphics, ExtendedGuiGraphics modern, ButtonSpec button,
                                   boolean focused, boolean hovered, boolean enabled) {
        boolean active = enabled && (focused || hovered);
        GlassTheme.drawMinimalButton(modern, button.left(), button.top(),
                button.right(), button.bottom(), active, enabled, button.primary(),
                COLOR_ACCENT, COLOR_ACCENT_SOFT);

        int textColor = !enabled ? COLOR_DIM : active || button.primary() ? COLOR_TEXT : COLOR_MUTED;
        drawTextCentered(graphics, button.label(), button.left(), button.right(),
                button.top() + 12, textColor, 11);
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

    private static int slotTop(int slot) {
        return BUTTON_TOP + slot * (BUTTON_HEIGHT + BUTTON_GAP);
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

    private record ButtonSpec(String label, int slot, ButtonAction action, boolean primary) {
        int left() {
            return BUTTON_LEFT;
        }

        int top() {
            return slotTop(slot);
        }

        int right() {
            return BUTTON_LEFT + BUTTON_WIDTH;
        }

        int bottom() {
            return top() + BUTTON_HEIGHT;
        }
    }

    private enum ButtonAction {
        RESUME, ADVANCEMENTS, STATS, OPTIONS, MODS, LAN, QUIT_TO_TITLE
    }
}
