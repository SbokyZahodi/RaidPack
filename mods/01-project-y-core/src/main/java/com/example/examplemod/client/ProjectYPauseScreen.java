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

/** Tactical pause surface: smoked glass, neutral actions and an amber resume rail. */
public final class ProjectYPauseScreen extends Screen {
    // ---- design canvas ----
    private static final int DESIGN_WIDTH = 1280;
    private static final int DESIGN_HEIGHT = 720;

    // ---- panel geometry: width fixed, height derived from content ----
    private static final int PANEL_WIDTH = 616;
    private static final int PANEL_LEFT = (DESIGN_WIDTH - PANEL_WIDTH) / 2;
    private static final int PANEL_RIGHT = PANEL_LEFT + PANEL_WIDTH;
    private static final int PAD = 28;

    // Header: title + subtitle + spacing before the first button.
    private static final int HEADER_HEIGHT = 124;
    private static final int TITLE_Y = 43;
    private static final int SUBTITLE_Y = 86;

    // Buttons: three actions, a gap, then the exit action.
    private static final int BUTTON_WIDTH = PANEL_WIDTH - PAD * 2;
    private static final int BUTTON_LEFT = PANEL_LEFT + PAD;
    private static final int BUTTON_HEIGHT = 66;
    private static final int BUTTON_GAP = 12;
    private static final int EXIT_GAP = 30;
    private static final int BUTTONS_HEIGHT =
            4 * BUTTON_HEIGHT + 2 * BUTTON_GAP + EXIT_GAP;

    // Footer: gap, navigation row and bottom padding.
    private static final int FOOTER_GAP = 14;
    private static final int FOOTER_HEIGHT = 54;

    private static final int PANEL_HEIGHT = HEADER_HEIGHT + BUTTONS_HEIGHT + FOOTER_HEIGHT;
    private static final int PANEL_TOP = (DESIGN_HEIGHT - PANEL_HEIGHT) / 2;
    private static final int PANEL_BOTTOM = PANEL_TOP + PANEL_HEIGHT;

    // ---- palette ----
    private static final int COLOR_TEXT = 0xFFF1EEE7;
    private static final int COLOR_MUTED = 0xFFADB2AD;
    private static final int COLOR_DIM = 0xFF7F8983;
    private static final int COLOR_ACCENT = 0xFFE7B675;
    private static final int COLOR_LINE = 0x665A635D;

    private static final ButtonSpec[] BUTTONS = {
            new ButtonSpec("ВЕРНУТЬСЯ В ЗОНУ", "", 0, ButtonAction.RESUME),
            new ButtonSpec("НАСТРОЙКИ", "", 1, ButtonAction.OPTIONS),
            new ButtonSpec("ОТКРЫТЬ В ЛОКАЛЬНУЮ СЕТЬ", "", 2, ButtonAction.LAN),
            new ButtonSpec("ВЫЙТИ В ГЛАВНОЕ МЕНЮ", "Мир будет сохранён", 3, ButtonAction.QUIT_TO_TITLE),
    };

    private float layoutScale = 1.0F;
    private float originX;
    private float originY;
    private int focusedButton;
    private boolean keyboardFocus = true;

    public ProjectYPauseScreen() {
        super(Component.literal("Project Y — Pause"));
    }

    // ---- lifecycle ----

    @Override
    protected void init() {
        updateLayout();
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

        // The standard background enters Modern UI's configured blur pipeline.
        // Do not stack the old opaque GlassTheme backdrop over the blurred world.
        renderBackground(graphics);
        graphics.fill(0, 0, width, height, 0x40070B09);
        graphics.fillGradient(0, 0, width, height / 4, 0x50000000, 0x00000000);
        graphics.fillGradient(0, height * 3 / 4, width, height, 0x00000000, 0x60000000);

        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            drawPanel(modern);
            drawHeader(graphics, modern);
            drawButtons(graphics, modern, designMouseX, designMouseY);
            drawFooter(graphics, modern);
        } finally {
            graphics.pose().popPose();
        }
    }

    // ---- sections ----

    private void drawPanel(ExtendedGuiGraphics modern) {
        modern.setColor(0xDC0E1412);
        modern.fillRoundRect(PANEL_LEFT, PANEL_TOP, PANEL_RIGHT, PANEL_BOTTOM, 2);
        modern.setColor(COLOR_LINE);
        modern.setStrokeWidth(0.8F);
        modern.strokeRoundRect(PANEL_LEFT, PANEL_TOP, PANEL_RIGHT, PANEL_BOTTOM, 2);
        drawCorners(modern, PANEL_LEFT + 2, PANEL_TOP + 2, PANEL_RIGHT - 2,
                PANEL_BOTTOM - 2, COLOR_MUTED);
    }

    private void drawHeader(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        drawText(graphics, Component.literal("ПАУЗА").withStyle(style -> style.withBold(true)),
                BUTTON_LEFT, PANEL_TOP + TITLE_Y, COLOR_TEXT, 40);
        drawText(graphics, worldPaused() ? "С Е А Н С  П Р И О С Т А Н О В Л Е Н"
                        : "С Е А Н С  П Р О Д О Л Ж А Е Т С Я",
                BUTTON_LEFT + 1, PANEL_TOP + SUBTITLE_Y, COLOR_DIM, 9);
        String session = sessionLabel();
        int sessionRight = PANEL_RIGHT - PAD;
        int sessionY = PANEL_TOP + 73;
        drawTextRight(graphics, session, sessionRight, sessionY, COLOR_MUTED, 9);
    }

    private void drawButtons(GuiGraphics graphics, ExtendedGuiGraphics modern,
                             double mouseX, double mouseY) {
        int activeIndex = keyboardFocus ? focusedButton : buttonAt(mouseX, mouseY);
        for (int index = 0; index < BUTTONS.length; index++) {
            ButtonSpec button = BUTTONS[index];
            boolean enabled = isEnabled(button.action());
            boolean active = enabled && index == activeIndex;
            boolean primary = button.action() == ButtonAction.RESUME;
            int border = !enabled ? 0x40464E49 : primary ? active ? COLOR_ACCENT : 0xA68E7148
                    : active ? 0xFFA4B1A7 : COLOR_LINE;
            int body = !enabled ? 0x50151B18 : primary ? active ? 0xB3332919 : 0x90251F15
                    : active ? 0xD0252F29 : 0x95171F1B;
            modern.setColor(body);
            modern.fillRoundRect(button.left(), button.top(), button.right(), button.bottom(), 5);
            modern.setColor(border);
            modern.setStrokeWidth(0.8F);
            modern.strokeRoundRect(button.left(), button.top(), button.right(), button.bottom(), 5);
            if (primary) {
                if (active) {
                    modern.setColor(0x25E7B675);
                    modern.fillRoundRect(button.left() + 1, button.top() + 3,
                            button.left() + 11, button.bottom() - 3, 4);
                    drawCorners(modern, button.left(), button.top(), button.right(), button.bottom(),
                            0xBDE7B675);
                }
                modern.setColor(active ? COLOR_ACCENT : 0xFF94754B);
                modern.fillRoundRect(button.left() + 3, button.top() + 6,
                        button.left() + 7, button.bottom() - 6, 2);
            }
            int labelColor = enabled ? COLOR_TEXT : COLOR_DIM;
            int iconColor = !enabled ? COLOR_DIM : primary ? COLOR_ACCENT
                    : active ? COLOR_TEXT : COLOR_MUTED;
            int hintColor = primary ? 0xFFD6B685 : enabled ? COLOR_MUTED : COLOR_DIM;
            PauseMenuGlyphs.draw(modern, button.action().icon, button.left() + 31,
                    button.top() + 20, 26, iconColor);
            String hint = hint(button);
            drawText(graphics, button.label(), button.left() + 96, button.top() + (hint.isBlank() ? 27 : 18),
                    labelColor, 15);
            if (!hint.isBlank()) {
                drawText(graphics, hint, button.left() + 96, button.top() + 41, hintColor, 10);
            }
            if (primary) {
                drawKeycap(graphics, modern, "ESC", button.right() - 62,
                        button.top() + 22, 42, 22, COLOR_ACCENT);
            } else {
                PauseMenuGlyphs.draw(modern, PauseMenuGlyphs.Icon.CHEVRON,
                        button.right() - 40, button.top() + 23, 20, iconColor);
            }
        }
    }

    private void drawFooter(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        int lineY = buttonsTop() + BUTTONS_HEIGHT + FOOTER_GAP;
        drawText(graphics, "↑  ↓   ВЫБОР", BUTTON_LEFT, lineY + 16, COLOR_MUTED, 9);
        drawKeycap(graphics, modern, "ENTER", BUTTON_LEFT + 114, lineY + 10, 50, 21, COLOR_MUTED);
        drawText(graphics, "ПОДТВЕРДИТЬ", BUTTON_LEFT + 176, lineY + 16, COLOR_DIM, 9);
        // A bounded label also handles long character-world or server names.
        String location = locationLabel();
        int locationSize = 9;
        int available = BUTTON_WIDTH - 302;
        while (!location.isEmpty() && textWidth(location, locationSize) > available) {
            location = location.substring(0, location.offsetByCodePoints(location.length(), -1));
        }
        drawTextRight(graphics, location, PANEL_RIGHT - PAD, lineY + 16, COLOR_DIM, locationSize);
    }

    private void drawKeycap(GuiGraphics graphics, ExtendedGuiGraphics modern, String label,
                            int x, int y, int keyWidth, int keyHeight, int color) {
        modern.setColor(0x600C100E);
        modern.fillRoundRect(x, y, x + keyWidth, y + keyHeight, 2);
        modern.setColor(GlassTheme.withAlpha(color, 0.7F));
        modern.setStrokeWidth(0.8F);
        modern.strokeRoundRect(x, y, x + keyWidth, y + keyHeight, 2);
        drawTextCentered(graphics, label, x, x + keyWidth, y + 5, color, 11);
    }

    private static void rule(ExtendedGuiGraphics modern, float left, float top,
                             float right, float bottom, int color) {
        modern.setColor(color);
        modern.fillRoundRect(left, top, right, bottom, 0);
    }

    private static void drawCorners(ExtendedGuiGraphics modern, int left, int top,
                                    int right, int bottom, int color) {
        float stroke = 0.8F;
        int length = 8;
        rule(modern, left, top, left + length, top + stroke, color);
        rule(modern, left, top, left + stroke, top + length, color);
        rule(modern, right - length, top, right, top + stroke, color);
        rule(modern, right - stroke, top, right, top + length, color);
        rule(modern, left, bottom - stroke, left + length, bottom, color);
        rule(modern, left, bottom - length, left + stroke, bottom, color);
        rule(modern, right - length, bottom - stroke, right, bottom, color);
        rule(modern, right - stroke, bottom - length, right, bottom, color);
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
        return base + 3 * BUTTON_HEIGHT + 2 * BUTTON_GAP + EXIT_GAP;
    }

    // ---- session ----

    private boolean worldPaused() {
        return minecraft.isLocalServer() && minecraft.getSingleplayerServer() != null
                && !minecraft.getSingleplayerServer().isPublished();
    }

    private String hint(ButtonSpec button) {
        if (button.action() == ButtonAction.LAN && !isEnabled(ButtonAction.LAN)) {
            return minecraft.isLocalServer() ? "Мир уже открыт по LAN" : "Доступно в одиночной игре";
        }
        if (button.action() == ButtonAction.QUIT_TO_TITLE && !minecraft.isLocalServer()) {
            return "Отключиться от сервера";
        }
        return button.hint();
    }

    private String locationLabel() {
        if (minecraft.getSingleplayerServer() != null) {
            return minecraft.getSingleplayerServer().getWorldData().getLevelName().toUpperCase(Locale.ROOT);
        }
        return minecraft.getCurrentServer() != null
                ? minecraft.getCurrentServer().name.toUpperCase(Locale.ROOT) : "PROJECT Y";
    }

    private String sessionLabel() {
        String base = worldPaused() ? "ЛОКАЛЬНЫЙ СЕАНС" : "СЕТЕВОЙ СЕАНС";
        if (minecraft.level != null) {
            long dayTime = minecraft.level.getDayTime() % 24000L;
            int hours = (int) ((dayTime / 1000L + 6L) % 24L);
            int minutes = (int) ((dayTime % 1000L) * 60L / 1000L);
            base += String.format(Locale.ROOT, "   |   %02d:%02d", hours, minutes);
        }
        return base;
    }

    // ---- actions ----

    private void activate(int index) {
        if (index < 0 || index >= BUTTONS.length || !isEnabled(BUTTONS[index].action())) {
            return;
        }
        focusedButton = index;
        ProjectYUiSounds.click();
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
    public void mouseMoved(double mouseX, double mouseY) {
        keyboardFocus = false;
        int target = buttonAt(toDesignX(mouseX), toDesignY(mouseY));
        if (target >= 0) {
            focusedButton = target;
        }
        super.mouseMoved(mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return true;
        }
        int target = buttonAt(toDesignX(mouseX), toDesignY(mouseY));
        if (target >= 0) {
            keyboardFocus = false;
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
            keyboardFocus = true;
            focusedButton = nextFocusable(focusedButton, 1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_UP || keyCode == GLFW.GLFW_KEY_LEFT) {
            keyboardFocus = true;
            focusedButton = nextFocusable(focusedButton, -1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_TAB) {
            keyboardFocus = true;
            focusedButton = nextFocusable(focusedButton, hasShiftDown() ? -1 : 1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER
                || keyCode == GLFW.GLFW_KEY_SPACE) {
            keyboardFocus = true;
            activate(focusedButton);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private boolean isEnabled(ButtonAction action) {
        return action != ButtonAction.LAN || worldPaused();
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
        drawText(graphics, Component.literal(text), x, y, color, size);
    }

    private void drawText(GuiGraphics graphics, Component text, int x, int y, int color, int size) {
        graphics.pose().pushPose();
        float scale = size / 9.0F;
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, text, Math.round(x / scale),
                Math.round(y / scale), color, false);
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
        RESUME(PauseMenuGlyphs.Icon.PLAY), OPTIONS(PauseMenuGlyphs.Icon.SETTINGS),
        LAN(PauseMenuGlyphs.Icon.NETWORK), QUIT_TO_TITLE(PauseMenuGlyphs.Icon.EXIT);

        private final PauseMenuGlyphs.Icon icon;

        ButtonAction(PauseMenuGlyphs.Icon icon) {
            this.icon = icon;
        }
    }
}
