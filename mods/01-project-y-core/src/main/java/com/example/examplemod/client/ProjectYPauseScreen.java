package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.mojang.blaze3d.systems.RenderSystem;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.GenericDirtMessageScreen;
import net.minecraft.client.gui.screens.OptionsScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.ShareToLanScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.glfw.GLFW;

/** Pause navigation using the same layout and controls as the title screen. */
public final class ProjectYPauseScreen extends Screen {
    private static final int DESIGN_WIDTH = 1280;
    private static final int DESIGN_HEIGHT = 720;
    private static final ResourceLocation WORDMARK = new ResourceLocation(
            ExampleMod.MODID, "textures/gui/raidpack_wordmark.png");

    private static final ButtonSpec[] BUTTONS = {
            new ButtonSpec("ВЕРНУТЬСЯ В ЗОНУ", 64, 206, 348, 66, ButtonAction.RESUME),
            new ButtonSpec("НАСТРОЙКИ", 64, 284, 348, 66, ButtonAction.OPTIONS),
            new ButtonSpec("ОТКРЫТЬ В ЛОКАЛЬНУЮ СЕТЬ", 64, 362, 348, 66, ButtonAction.LAN),
            new ButtonSpec("ВЫЙТИ В ГЛАВНОЕ МЕНЮ", 64, 594, 348, 42, ButtonAction.QUIT_TO_TITLE),
    };

    private float layoutScale = 1.0F;
    private float originX;
    private float originY;
    private int focusedButton;
    private boolean keyboardFocus;

    public ProjectYPauseScreen() {
        super(Component.literal("RaidPack — Pause"));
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
            int hoveredIndex = buttonAt(designMouseX, designMouseY);
            for (int index = 0; index < BUTTONS.length; index++) {
                drawButtonPlate(graphics, index, hoveredIndex);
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
        // Same approved artwork and placement as the title screen header.
        graphics.flush();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        graphics.blit(WORDMARK, 52, 74, 360, 120,
                0, 0, 2172, 724, 2172, 724);
        graphics.flush();
        RenderSystem.disableBlend();
    }

    private void drawButtonPlate(GuiGraphics graphics, int index, int hoveredIndex) {
        ButtonSpec button = BUTTONS[index];
        boolean hovered = index == hoveredIndex;
        boolean focused = keyboardFocus && index == focusedButton;
        boolean enabled = isEnabled(button.action());
        if (button.action() == ButtonAction.RESUME) {
            ProjectYMenuArt.primaryButton(graphics, button.left(), button.top(),
                    button.right(), button.bottom(), hovered, focused, enabled);
        } else {
            ProjectYMenuArt.menuActionButton(graphics, button.left(), button.top(),
                    button.right(), button.bottom(), hovered, focused, enabled);
        }
    }

    private void drawButtonLabel(GuiGraphics graphics, int index, int hoveredIndex) {
        ButtonSpec button = BUTTONS[index];
        boolean enabled = isEnabled(button.action());
        boolean primary = button.action() == ButtonAction.RESUME;
        boolean quit = button.action() == ButtonAction.QUIT_TO_TITLE;
        String hint = hint(button);
        int size = quit ? 12 : 18;
        int availableWidth = button.width() - (quit ? 74 : 78);
        while (size > 10 && Math.round(font.width(button.label()) * (size / 9.0F)) > availableWidth) {
            size--;
        }
        int color = !enabled ? ProjectYMenuArt.DISABLED_TEXT : primary ? ProjectYMenuArt.ON_AMBER
                : index == hoveredIndex ? ProjectYMenuArt.AMBER : ProjectYMenuArt.TEXT;
        int y = button.top() + (button.height() - size) / 2 - 1;
        if (!hint.isEmpty()) {
            y -= 7;
        }
        drawText(graphics, button.label(), button.left() + 28, y, color, size);
        if (!hint.isEmpty()) {
            drawText(graphics, hint, button.left() + 28, y + size + 3,
                    enabled ? ProjectYMenuArt.MUTED : ProjectYMenuArt.DISABLED_TEXT, 10);
        }
        int iconSize = quit ? 18 : 22;
        int iconInset = quit ? 40 : 42;
        PauseMenuGlyphs.Icon icon = switch (button.action()) {
            case RESUME -> PauseMenuGlyphs.Icon.PLAY;
            case OPTIONS -> PauseMenuGlyphs.Icon.SETTINGS;
            case LAN -> PauseMenuGlyphs.Icon.NETWORK;
            case QUIT_TO_TITLE -> PauseMenuGlyphs.Icon.EXIT;
        };
        PauseMenuGlyphs.draw(new ExtendedGuiGraphics(graphics), icon,
                button.right() - iconInset, button.top() + (button.height() - iconSize) / 2.0F,
                iconSize, color);
    }

    // ---- state and labels ----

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
        return "";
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

    private record ButtonSpec(String label, int left, int top, int width, int height, ButtonAction action) {
        int right() {
            return left + width;
        }

        int bottom() {
            return top + height;
        }
    }

    private enum ButtonAction {
        RESUME, OPTIONS, LAN, QUIT_TO_TITLE
    }
}
