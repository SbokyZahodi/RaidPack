package com.example.examplemod.client;

import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.OptionsScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.gui.ModListScreen;
import org.lwjgl.glfw.GLFW;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Project Y's title screen: a live extraction-shooter front end over an
 * animated Zone panorama (slow Ken Burns drift, mouse parallax, fog bands,
 * rising embers, scanlines).
 *
 * <p>Modern UI is intentionally used at the drawing boundary rather than for
 * game flow. ExtendedGuiGraphics supplies the rounded geometry for the glass
 * panels and buttons, while vanilla Screen implementations keep the actual
 * world, server, options and mod-list actions compatible with Forge.</p>
 */
public final class ProjectYTitleScreen extends Screen {
    private static final int DESIGN_WIDTH = 1280;
    private static final int DESIGN_HEIGHT = 720;
    private static final int COLOR_TEXT = ProjectYMenuArt.TEXT;
    private static final int COLOR_MUTED = ProjectYMenuArt.MUTED;
    private static final int COLOR_DIM = ProjectYMenuArt.DIM;
    private static final int COLOR_ACCENT = ProjectYMenuArt.AMBER;
    private static final String TAGLINE = "У ЗОНЫ СВОИ ПРАВИЛА.";
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");

    private static final String[] FIELD_TIPS = {
            "Держи аптечку в быстром слоте — Зона не ждёт.",
            "Шум привлекает. Двигайся тихо рядом с аномалиями.",
            "Проверяй маршрут до выхода до начала рейда.",
            "Тяжёлый лут замедляет. Знай меру — вернись живым.",
            "Сначала детектор, потом оружие.",
            "Выброс не спрашивает. Следи за небом.",
    };

    private static final ButtonSpec[] BUTTONS = {
            new ButtonSpec("ВОЙТИ В ЗОНУ", "ОДИНОЧНАЯ ИГРА / ВЫБОР ПЕРСОНАЖА", 88, 326, 352, 66,
                    ButtonAction.SINGLEPLAYER),
            new ButtonSpec("СЕТЕВАЯ ИГРА", "ПОДКЛЮЧИТЬСЯ К СЕРВЕРУ", 88, 406, 352, 58,
                    ButtonAction.MULTIPLAYER),
            new ButtonSpec("МОДЫ", "", 88, 488, 156, 44, ButtonAction.MODS),
            new ButtonSpec("НАСТРОЙКИ", "", 256, 488, 184, 44, ButtonAction.OPTIONS),
            new ButtonSpec("ВЫХОД", "", 88, 550, 352, 44, ButtonAction.QUIT),
    };

    // Right-hand dossier panel: clear of the left button column.
    private static final int DOSSIER_LEFT = 792;
    private static final int DOSSIER_RIGHT = 1192;
    private static final int DOSSIER_TOP = 104;
    private static final int DOSSIER_PAD = 22;

    private float layoutScale = 1.0F;
    private float originX;
    private float originY;
    private int focusedButton;
    private long openedAtMillis;

    public ProjectYTitleScreen(Screen vanillaTitleScreen) {
        super(Component.literal("Project Y"));
    }

    @Override
    protected void init() {
        restoreNativeCursor();
        updateLayout();
        focusedButton = 0;
        if (openedAtMillis == 0L) {
            openedAtMillis = System.currentTimeMillis();
        }
    }

    /**
     * A screen change normally releases the cursor through MouseHandler, but
     * that method is guarded by its private grabbed flag. A client-side hook
     * can leave GLFW in a hidden/disabled mode while that flag is already
     * false, so explicitly restore both the mode and the default arrow here.
     */
    private void restoreNativeCursor() {
        long window = minecraft.getWindow().getWindow();
        GLFW.glfwSetInputMode(window, GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_NORMAL);
        GLFW.glfwSetCursor(window, 0L);
    }

    private float timeSec() {
        return (System.currentTimeMillis() - openedAtMillis) / 1000.0F;
    }

    /** Intro slide: 0 while waiting, then eases from 1 to 0 over 0.45 s. */
    private static float reveal(float timeSec, float delay) {
        float t = (timeSec - delay) / 0.45F;
        if (t <= 0.0F) {
            return 1.0F;
        }
        if (t >= 1.0F) {
            return 0.0F;
        }
        float eased = 1.0F - (1.0F - t) * (1.0F - t);
        return 1.0F - eased;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        updateLayout();
        float time = timeSec();
        double designMouseX = toDesignX(mouseX);
        double designMouseY = toDesignY(mouseY);

        float parallaxX = (mouseX / (float) Math.max(1, width) - 0.5F) * 24.0F;
        float parallaxY = (mouseY / (float) Math.max(1, height) - 0.5F) * 14.0F;
        ProjectYMenuArt.backgroundAnimated(graphics, width, height, time, parallaxX, parallaxY);

        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            drawHeader(graphics, time);
            drawMenu(graphics, modern, designMouseX, designMouseY, time);
            drawDossier(graphics, modern, time);
            drawFooter(graphics);
        } finally {
            graphics.pose().popPose();
        }
    }

    private void drawHeader(GuiGraphics graphics, float time) {
        int kick = Math.round(-26.0F * reveal(time, 0.05F));
        drawText(graphics, "EXTRACTION / SURVIVAL", 92 + kick, 104, COLOR_ACCENT, 10);

        int titleKick = Math.round(-34.0F * reveal(time, 0.15F));
        boolean lampDim = hash01((int) (time * 7.0F)) < 0.13F;
        drawText(graphics, "PROJECT", 86 + titleKick, 137, COLOR_TEXT, 58);
        drawText(graphics, "Y", 86 + titleKick, 198, lampDim ? 0xFF8A6B42 : COLOR_ACCENT, 72);

        // Typewriter tagline: the Zone states its terms one letter at a time.
        int tagKick = Math.round(-20.0F * reveal(time, 0.35F));
        int visible = Math.round(Math.max(0.0F, Math.min(TAGLINE.length(), (time - 0.55F) / 0.055F)));
        boolean caret = visible < TAGLINE.length() && (time * 1.6F) % 1.0F < 0.6F;
        String shown = TAGLINE.substring(0, Math.min(visible, TAGLINE.length()))
                + (caret ? "_" : "");
        if (visible > 0 || time > 0.55F) {
            drawText(graphics, shown, 92 + tagKick, 286, COLOR_MUTED, 11);
        }

        if (reveal(time, 1.15F) <= 0.0F) {
            boolean blink = (time * 1.4F) % 1.0F < 0.62F;
            int dotX = 92;
            int dotY = 312;
            if (blink) {
                graphics.fill(dotX, dotY, dotX + 5, dotY + 5, 0xFFE7B675);
            } else {
                graphics.fill(dotX, dotY, dotX + 5, dotY + 5, 0xFF4A4438);
            }
            drawText(graphics, "КОНТУР АКТИВЕН // СИГНАЛ СТАБИЛЕН", dotX + 12, dotY - 3, COLOR_DIM, 8);
        }
    }

    private void drawMenu(GuiGraphics graphics, ExtendedGuiGraphics modern,
                          double mouseX, double mouseY, float time) {
        int hoveredIndex = buttonAt(mouseX, mouseY);
        for (int index = 0; index < BUTTONS.length; index++) {
            ButtonSpec button = BUTTONS[index];
            boolean active = index == (hoveredIndex >= 0 ? hoveredIndex : focusedButton);
            float slide = -30.0F * reveal(time, 0.35F + index * 0.09F) + (active ? 5.0F : 0.0F);
            drawGlassButton(graphics, modern, button, active, Math.round(slide), time);
        }
    }

    private void drawGlassButton(GuiGraphics graphics, ExtendedGuiGraphics modern, ButtonSpec button,
                                 boolean active, int slideX, float time) {
        boolean primary = button.action() == ButtonAction.SINGLEPLAYER;
        int left = button.left() + slideX;
        int right = button.right() + slideX;
        ProjectYMenuArt.button(modern, left, button.top(), right, button.bottom(),
                primary, active, true);
        if (active) {
            // Breathing amber rail over the static one: the menu feels alive.
            int pulse = Math.round(120.0F + 110.0F * (0.5F + 0.5F * (float) Math.sin(time * 4.2F)));
            graphics.fill(left, button.top() + 12, left + 3, button.bottom() - 12,
                    (pulse << 24) | 0xE7B675);
        }
        if (primary) {
            int glow = Math.round(26.0F + 20.0F * (0.5F + 0.5F * (float) Math.sin(time * 2.1F)));
            graphics.fill(left - 2, button.top() - 2, right + 2, button.top() - 1,
                    (glow << 24) | 0xE7B675);
        }
        int color = primary ? 0xFF172022 : COLOR_TEXT;
        drawText(graphics, button.label(), left + 22,
                button.top() + (button.hint().isEmpty() ? 15 : 14), color, primary ? 18 : 13);
        if (!button.hint().isEmpty()) {
            drawText(graphics, button.hint(), left + 23, button.bottom() - 18,
                    primary ? 0xFF514936 : COLOR_DIM, 8);
        }
        if (primary || active) {
            drawText(graphics, ">", right - 30, button.top() + 21, color, 15);
        }
    }

    private void drawDossier(GuiGraphics graphics, ExtendedGuiGraphics modern, float time) {
        if (reveal(time, 0.85F) > 0.0F) {
            return;
        }
        String tip = FIELD_TIPS[(int) (time / 7.0F) % FIELD_TIPS.length];
        List<String> tipLines = wrapText(tip, DOSSIER_RIGHT - DOSSIER_LEFT - DOSSIER_PAD * 2, 10);
        int rows = 4;
        int panelHeight = 44 + rows * 26 + 18 + 20 + tipLines.size() * 14 + 34 + DOSSIER_PAD;
        int bottom = Math.min(DOSSIER_TOP + panelHeight, 640);

        GlassTheme.drawMenuPanel(modern, graphics, DOSSIER_LEFT, DOSSIER_TOP, DOSSIER_RIGHT, bottom);
        drawCornerBrackets(graphics, DOSSIER_LEFT, DOSSIER_TOP, DOSSIER_RIGHT, bottom);

        boolean blink = (time * 1.4F) % 1.0F < 0.62F;
        drawText(graphics, "СВОДКА ЗОНЫ // ДОСЬЕ", DOSSIER_LEFT + DOSSIER_PAD, DOSSIER_TOP + 16,
                COLOR_ACCENT, 9);
        int liveX = DOSSIER_RIGHT - DOSSIER_PAD - 34;
        if (blink) {
            graphics.fill(liveX - 10, DOSSIER_TOP + 16, liveX - 5, DOSSIER_TOP + 21, 0xFFE7B675);
        }
        drawText(graphics, "LIVE", liveX, DOSSIER_TOP + 15, blink ? COLOR_MUTED : COLOR_DIM, 9);

        int rowY = DOSSIER_TOP + 44;
        rowY = drawDossierRow(graphics, "СТАТУС ВЫБРОСА", "НЕ ОБНАРУЖЕН", rowY);
        rowY = drawDossierRow(graphics, "АКТИВНОСТЬ", "НИЗКАЯ", rowY);
        rowY = drawDossierRow(graphics, "СЕТЬ", "ЛОКАЛЬНЫЙ КОНТУР", rowY);
        rowY = drawDossierRow(graphics, "СБОРКА", "1.20.1 · FORGE 47", rowY);

        graphics.fill(DOSSIER_LEFT + DOSSIER_PAD, rowY + 8,
                DOSSIER_RIGHT - DOSSIER_PAD, rowY + 9, GlassTheme.LINE);
        drawText(graphics, "ПОЛЕВОЙ СОВЕТ", DOSSIER_LEFT + DOSSIER_PAD, rowY + 18, COLOR_ACCENT, 8);
        int tipY = rowY + 36;
        for (String line : tipLines) {
            drawText(graphics, line, DOSSIER_LEFT + DOSSIER_PAD, tipY, COLOR_MUTED, 10);
            tipY += 14;
        }
        String clock = "ВРЕМЯ КОНТУРА // " + LocalTime.now().format(CLOCK);
        drawText(graphics, clock, DOSSIER_LEFT + DOSSIER_PAD, bottom - 20, COLOR_DIM, 8);
    }

    private int drawDossierRow(GuiGraphics graphics, String label, String value, int y) {
        drawText(graphics, label, DOSSIER_LEFT + DOSSIER_PAD, y, COLOR_DIM, 8);
        int valueWidth = textWidth(value, 11);
        drawText(graphics, value, DOSSIER_RIGHT - DOSSIER_PAD - valueWidth, y - 3, COLOR_TEXT, 11);
        return y + 26;
    }

    private void drawCornerBrackets(GuiGraphics graphics, int left, int top, int right, int bottom) {
        int len = 14;
        int thick = 2;
        int color = 0xFFE7B675;
        graphics.fill(left - 1, top - 1, left + len, top + thick - 1, color);
        graphics.fill(left - 1, top - 1, left + thick - 1, top + len, color);
        graphics.fill(right - len, top - 1, right + 1, top + thick - 1, color);
        graphics.fill(right - thick + 1, top - 1, right + 1, top + len, color);
        graphics.fill(left - 1, bottom - len, left + thick - 1, bottom + 1, color);
        graphics.fill(left - 1, bottom - thick + 1, left + len, bottom + 1, color);
        graphics.fill(right - thick + 1, bottom - len, right + 1, bottom + 1, color);
        graphics.fill(right - len, bottom - thick + 1, right + 1, bottom + 1, color);
    }

    private void drawFooter(GuiGraphics graphics) {
        drawText(graphics, "PROJECT Y  /  THE EXCLUSION ZONE", 90, 664, COLOR_DIM, 8);
        drawText(graphics, "ИССЛЕДУЙ. ВЫЖИВАЙ. ВЕРНИСЬ.", 908, 664, COLOR_MUTED, 9);
    }

    private List<String> wrapText(String text, int maxWidth, int size) {
        List<String> lines = new ArrayList<>();
        float unit = size / 9.0F;
        int limit = Math.round(maxWidth / unit);
        String[] words = text.split(" ");
        StringBuilder current = new StringBuilder();
        for (String word : words) {
            String candidate = current.length() == 0 ? word : current + " " + word;
            if (font.width(candidate) <= limit || current.length() == 0) {
                current = new StringBuilder(candidate);
            } else {
                lines.add(current.toString());
                current = new StringBuilder(word);
                if (lines.size() == 3) {
                    break;
                }
            }
        }
        if (current.length() > 0 && lines.size() < 3) {
            lines.add(current.toString());
        }
        return lines;
    }

    private static float hash01(int n) {
        int h = n * 0x9E3779B1;
        h ^= h >>> 13;
        h *= 0x85EBCA6B;
        h ^= h >>> 16;
        return (h & 0xFFFFFF) / (float) 0x1000000;
    }

    private void activate(int index) {
        if (index < 0 || index >= BUTTONS.length) {
            return;
        }
        focusedButton = index;
        ProjectYUiSounds.click();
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
        if (keyCode == GLFW.GLFW_KEY_TAB) {
            focusedButton = nextFocusable(focusedButton, hasShiftDown() ? -1 : 1);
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
        graphics.drawString(font, Component.literal(text), Math.round(x / scale), Math.round(y / scale), color, false);
        graphics.pose().popPose();
    }

    private int textWidth(String text, int size) {
        return Math.round(font.width(text) * (size / 9.0F));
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
