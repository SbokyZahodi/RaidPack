package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.mojang.blaze3d.systems.RenderSystem;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.OptionsScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.gui.ModListScreen;
import org.lwjgl.glfw.GLFW;

/** Left-aligned navigation over the Project Y backdrop, on frosted glass plates. */
public final class ProjectYTitleScreen extends Screen {
    private static final int DESIGN_WIDTH = 1280;
    private static final int DESIGN_HEIGHT = 720;
    private static final ResourceLocation WORDMARK = new ResourceLocation(
            ExampleMod.MODID, "textures/gui/raidpack_wordmark.png");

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
    /** The buffer of the frame being drawn: plates and labels run in separate passes. */
    private GuiGraphics graphics;
    private int focusedButton;
    private boolean keyboardFocus;

    public ProjectYTitleScreen(Screen vanillaTitleScreen) {
        super(Component.literal("RaidPack"));
    }

    @Override
    protected void init() {
        long window = minecraft.getWindow().getWindow();
        GLFW.glfwSetInputMode(window, GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_NORMAL);
        GLFW.glfwSetCursor(window, 0L);
        updateLayout();
        focusedButton = 0;
        keyboardFocus = false;
        // The main menu opens long before the character list, so the skin request
        // starts here and is usually resolved by the time the grid is drawn.
        ProjectYMenuFigure.preload(minecraft);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.graphics = graphics;
        updateLayout();
        ProjectYMenuArt.background(graphics, width, height);

        int hoveredIndex = buttonAt(toDesignX(mouseX), toDesignY(mouseY));
        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            for (int index = 0; index < BUTTONS.length; index++) {
                drawButtonPlate(index, hoveredIndex);
            }
            drawHeader(graphics);
            for (int index = 0; index < BUTTONS.length; index++) {
                drawButtonLabel(graphics, index, hoveredIndex);
            }
        } finally {
            graphics.pose().popPose();
        }
    }

    private void drawHeader(GuiGraphics graphics) {
        // Preserve the approved artwork's aspect ratio and transparent margins.
        graphics.flush();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        graphics.blit(WORDMARK, 52, 74, 360, 120,
                0, 0, 2172, 724, 2172, 724);
        graphics.flush();
        RenderSystem.disableBlend();
    }

    private void drawButtonPlate(int index, int hoveredIndex) {
        ButtonSpec button = BUTTONS[index];
        boolean hovered = index == hoveredIndex;
        boolean focused = keyboardFocus && index == focusedButton;
        if (button.action() == ButtonAction.SINGLEPLAYER) {
            ProjectYMenuArt.primaryButton(graphics, button.left(), button.top(),
                    button.right(), button.bottom(), hovered, focused, true);
        } else {
            ProjectYMenuArt.menuActionButton(graphics, button.left(), button.top(),
                    button.right(), button.bottom(), hovered, focused, true);
        }
    }

    private void drawButtonLabel(GuiGraphics graphics, int index, int hoveredIndex) {
        ButtonSpec button = BUTTONS[index];
        boolean hovered = index == hoveredIndex;
        boolean primary = button.action() == ButtonAction.SINGLEPLAYER;
        boolean quit = button.action() == ButtonAction.QUIT;
        int size = quit ? 12 : 18;
        int color = primary ? ProjectYMenuArt.ON_AMBER
                : hovered ? ProjectYMenuArt.AMBER : ProjectYMenuArt.TEXT;
        int y = button.top() + (button.height() - size) / 2 - 1;
        drawText(graphics, button.label(), button.left() + 28, y, color, size);
        // The primary action carries the Zone radiation emblem, the small quit plate a compact exit glyph.
        int iconSize = quit ? 18 : primary ? 24 : 22;
        int iconInset = quit ? 40 : primary ? 44 : 42;
        PauseMenuGlyphs.Icon icon = switch (button.action()) {
            case SINGLEPLAYER -> PauseMenuGlyphs.Icon.ZONE;
            case MULTIPLAYER -> PauseMenuGlyphs.Icon.NETWORK;
            case OPTIONS -> PauseMenuGlyphs.Icon.SETTINGS;
            case MODS -> PauseMenuGlyphs.Icon.MODS;
            case QUIT -> PauseMenuGlyphs.Icon.EXIT;
        };
        PauseMenuGlyphs.draw(new ExtendedGuiGraphics(graphics), icon,
                button.right() - iconInset, button.top() + (button.height() - iconSize) / 2.0F,
                iconSize, color);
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

    private void drawText(GuiGraphics graphics, String text, int x, int y, int color, int size) {
        graphics.pose().pushPose();
        float scale = size / 9.0F;
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, Component.literal(text), Math.round(x / scale), Math.round(y / scale), color, false);
        graphics.pose().popPose();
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
