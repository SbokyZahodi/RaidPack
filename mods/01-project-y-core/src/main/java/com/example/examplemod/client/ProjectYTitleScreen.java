package com.example.examplemod.client;

import com.example.examplemod.client.menu.ProjectYMenuVideo;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.OptionsScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.gui.ModListScreen;
import org.lwjgl.glfw.GLFW;

/** Left-aligned Modern UI navigation over a looping courtyard recording. */
public final class ProjectYTitleScreen extends Screen {
    private static final int DESIGN_WIDTH = 1280;
    private static final int DESIGN_HEIGHT = 720;

    private static final ButtonSpec[] BUTTONS = {
            new ButtonSpec("ВОЙТИ В ЗОНУ", 64, 206, 348, 66, ButtonAction.SINGLEPLAYER),
            new ButtonSpec("СЕТЕВАЯ ИГРА", 64, 284, 348, 66, ButtonAction.MULTIPLAYER),
            new ButtonSpec("НАСТРОЙКИ", 64, 362, 348, 66, ButtonAction.OPTIONS),
            new ButtonSpec("МОДЫ", 64, 440, 348, 66, ButtonAction.MODS),
            new ButtonSpec("ВЫХОД", 64, 594, 260, 42, ButtonAction.QUIT),
    };

    private float layoutScale = 1.0F;
    private float originX;
    private float originY;
    private int focusedButton;
    private boolean keyboardFocus;
    private long openedAtMillis;
    private final ProjectYMenuVideo menuVideo = new ProjectYMenuVideo(this);

    public ProjectYTitleScreen(Screen vanillaTitleScreen) {
        super(Component.literal("Project Y"));
    }

    @Override
    protected void init() {
        long window = minecraft.getWindow().getWindow();
        GLFW.glfwSetInputMode(window, GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_NORMAL);
        GLFW.glfwSetCursor(window, 0L);
        updateLayout();
        focusedButton = 0;
        keyboardFocus = false;
        if (openedAtMillis == 0L) {
            openedAtMillis = System.currentTimeMillis();
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        updateLayout();
        float time = (System.currentTimeMillis() - openedAtMillis) / 1000.0F;
        float parallaxX = mouseX / (float) Math.max(1, width) - 0.5F;
        float parallaxY = mouseY / (float) Math.max(1, height) - 0.5F;
        if (menuVideo.draw(graphics, width, height)) {
            graphics.fillGradient(0, 0, width, height, 0x28080D10, 0x60060B0D);
        } else {
            ProjectYMenuArt.backgroundAnimated(graphics, width, height, time, parallaxX, parallaxY);
        }

        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            drawHeader(graphics);
            drawMenu(graphics, modern, toDesignX(mouseX), toDesignY(mouseY));
        } finally {
            graphics.pose().popPose();
        }
    }

    @Override
    public void removed() {
        menuVideo.close();
        super.removed();
    }

    private void drawHeader(GuiGraphics graphics) {
        int titleSize = 40;
        String project = "PROJECT";
        String mark = "Y";
        int titleGap = 16;

        int titleLeft = 64;
        int titleY = 98;
        drawText(graphics, project, titleLeft, titleY, ProjectYMenuArt.TEXT, titleSize);
        drawText(graphics, mark, titleLeft + textWidth(project, titleSize) + titleGap, titleY,
                ProjectYMenuArt.AMBER, titleSize);
    }

    private void drawMenu(GuiGraphics graphics, ExtendedGuiGraphics modern, double mouseX, double mouseY) {
        int activeIndex = keyboardFocus ? focusedButton : buttonAt(mouseX, mouseY);
        for (int index = 0; index < BUTTONS.length; index++) {
            ButtonSpec button = BUTTONS[index];
            boolean active = index == activeIndex;
            boolean primary = button.action() == ButtonAction.SINGLEPLAYER;
            ProjectYMenuArt.navigationButton(modern, button.left(), button.top(),
                    button.right(), button.bottom(), primary, active);
            int size = button.action() == ButtonAction.QUIT ? 12 : 18;
            int color = primary || active ? ProjectYMenuArt.AMBER : ProjectYMenuArt.TEXT;
            int y = button.top() + (button.height() - size) / 2 - 1;
            drawText(graphics, button.label(), button.left() + 28, y, color, size);
            drawText(graphics, "→", button.right() - 38, y, color, size);
        }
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
    public void mouseMoved(double mouseX, double mouseY) {
        keyboardFocus = false;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            keyboardFocus = false;
            activate(buttonAt(toDesignX(mouseX), toDesignY(mouseY)));
        }
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_TAB || keyCode == GLFW.GLFW_KEY_DOWN || keyCode == GLFW.GLFW_KEY_RIGHT
                || keyCode == GLFW.GLFW_KEY_UP || keyCode == GLFW.GLFW_KEY_LEFT) {
            int direction = keyCode == GLFW.GLFW_KEY_UP || keyCode == GLFW.GLFW_KEY_LEFT
                    || (keyCode == GLFW.GLFW_KEY_TAB && hasShiftDown()) ? -1 : 1;
            if (keyboardFocus) {
                focusedButton = Math.floorMod(focusedButton + direction, BUTTONS.length);
            } else {
                focusedButton = direction > 0 ? 0 : BUTTONS.length - 1;
            }
            keyboardFocus = true;
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER || keyCode == GLFW.GLFW_KEY_SPACE) {
            activate(focusedButton);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private int buttonAt(double mouseX, double mouseY) {
        for (int index = 0; index < BUTTONS.length; index++) {
            ButtonSpec button = BUTTONS[index];
            if (mouseX >= button.left() && mouseX < button.right()
                    && mouseY >= button.top() && mouseY < button.bottom()) {
                return index;
            }
        }
        return -1;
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

    private void drawCentered(GuiGraphics graphics, String text, int centerX, int y, int color, int size) {
        drawText(graphics, text, centerX - textWidth(text, size) / 2, y, color, size);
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

    private record ButtonSpec(String label, int left, int top, int width, int height, ButtonAction action) {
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
