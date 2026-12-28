package com.raidpack.client;

import net.minecraft.client.resources.language.I18n;

import com.raidpack.ExampleMod;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.GenericDirtMessageScreen;
import net.minecraft.client.gui.screens.OptionsScreen;
import net.minecraft.client.gui.screens.Screen;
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
            new ButtonSpec("menu.raidpack.pause.resume", 64, 206, 348, 66, ButtonAction.RESUME),
            new ButtonSpec("menu.raidpack.pause.options", 64, 284, 348, 66, ButtonAction.OPTIONS),
            new ButtonSpec("menu.raidpack.pause.lan", 64, 362, 348, 66, ButtonAction.LAN),
            new ButtonSpec("menu.raidpack.pause.quit_to_title", 64, 584, 348, 52, ButtonAction.QUIT_TO_TITLE),
    };

    private static String tr(String key, Object... args) {
        return I18n.get(key, args);
    }

    private final UiAnim.FrameClock frameClock = new UiAnim.FrameClock();
    private final float[] buttonHover = new float[BUTTONS.length];
    private float openElapsed;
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
        frameClock.reset();
        openElapsed = 0.0F;
        java.util.Arrays.fill(buttonHover, 0.0F);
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
        float dt = frameClock.step();
        openElapsed = Math.min(1.0F, openElapsed + Math.max(dt, openElapsed == 0.0F ? 1.0F / 120.0F : 0.0F));
        float bgAlpha = UiAnim.easeOutCubic(openElapsed / 0.13F);
        double designMouseX = toDesignX(mouseX);
        double designMouseY = toDesignY(mouseY);

        // The standard background enters Modern UI's configured blur pipeline.
        // Do not stack the old opaque GlassTheme backdrop over the blurred world.
        renderBackground(graphics);
        graphics.fill(0, 0, width, height, UiAnim.scaleAlpha(0x44050607, bgAlpha));
        graphics.fillGradient(0, 0, width, height / 4, UiAnim.scaleAlpha(0x50000000, bgAlpha), 0x00000000);
        graphics.fillGradient(0, height * 3 / 4, width, height, 0x00000000, UiAnim.scaleAlpha(0x60000000, bgAlpha));

        int hoveredIndex = buttonAt(designMouseX, designMouseY);
        int activeIndex = hoveredIndex >= 0 ? hoveredIndex : (keyboardFocus ? focusedButton : -1);
        UiAnim.stepHoverArray(buttonHover, activeIndex, dt, 18.0F);

        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            for (int index = 0; index < BUTTONS.length; index++) {
                drawButtonPlate(graphics, index);
            }
            drawHeader(graphics);
            for (int index = 0; index < BUTTONS.length; index++) {
                drawButtonLabel(graphics, index);
            }
        } finally {
            graphics.pose().popPose();
        }
    }

    private float headerReveal() {
        return UiAnim.easeOutCubic(openElapsed / 0.145F);
    }

    private float buttonReveal(int index) {
        return UiAnim.easeOutCubic((openElapsed - 0.02F - index * 0.02F) / 0.13F);
    }

    private void drawHeader(GuiGraphics graphics) {
        float reveal = headerReveal();
        if (reveal <= 0.01F) return;
        graphics.pose().pushPose();
        graphics.pose().translate(-(1.0F - reveal) * 4.5F, 0.0F, 0.0F);
        try {
            // Same approved artwork and mipmapped filtering as the title screen header.
            SmoothGuiTextures.draw(graphics, WORDMARK, reveal, () ->
                    graphics.blit(WORDMARK, 52, 74, 360, 120,
                            0, 0, 2172, 724, 2172, 724));
        } finally {
            graphics.pose().popPose();
        }
    }

    private void drawButtonPlate(GuiGraphics graphics, int index) {
        float reveal = buttonReveal(index);
        if (reveal <= 0.01F) return;
        ButtonSpec button = BUTTONS[index];
        float hover = buttonHover[index];
        boolean focused = keyboardFocus && index == focusedButton;
        boolean enabled = isEnabled(button.action());
        int slideX = Math.round(-(1.0F - reveal) * 5.0F);
        if (button.action() == ButtonAction.RESUME) {
            ProjectYMenuArt.primaryButton(graphics, button.left() + slideX, button.top(),
                    button.right() + slideX, button.bottom(), hover, focused, enabled, reveal);
        } else {
            ProjectYMenuArt.menuActionButton(graphics, button.left() + slideX, button.top(),
                    button.right() + slideX, button.bottom(), hover, focused, enabled, reveal);
        }
    }

    private void drawButtonLabel(GuiGraphics graphics, int index) {
        float reveal = buttonReveal(index);
        if (reveal < 0.05F) return;
        ButtonSpec button = BUTTONS[index];
        boolean enabled = isEnabled(button.action());
        boolean primary = button.action() == ButtonAction.RESUME;
        boolean quit = button.action() == ButtonAction.QUIT_TO_TITLE;
        float hover = enabled ? buttonHover[index] : 0.0F;
        String hint = hint(button);
        String labelKey = button.action() == ButtonAction.QUIT_TO_TITLE && !minecraft.isLocalServer()
                ? "menu.raidpack.pause.disconnect"
                : button.label();
        String bi = tr(labelKey);
        int size = quit ? 14 : 18;
        int availableWidth = button.width() - (quit ? 76 : 78);
        while (size > 10 && Math.round(font.width(bi) * (size / 9.0F)) > availableWidth) {
            size--;
        }
        int baseColor = !enabled ? ProjectYMenuArt.DISABLED_TEXT : primary ? ProjectYMenuArt.ON_AMBER
                : UiAnim.lerpArgb(ProjectYMenuArt.TEXT, ProjectYMenuArt.AMBER, hover);
        int color = UiAnim.scaleAlpha(baseColor, reveal);
        int y = button.top() + (button.height() - size) / 2 - 1;
        if (!hint.isEmpty()) {
            y -= 7;
        }
        int slideX = Math.round(-(1.0F - reveal) * 5.0F);
        drawText(graphics, bi, button.left() + 28 + slideX, y, color, size);
        if (!hint.isEmpty()) {
            drawText(graphics, hint, button.left() + 28 + slideX, y + size + 3,
                    UiAnim.scaleAlpha(enabled ? ProjectYMenuArt.MUTED : ProjectYMenuArt.DISABLED_TEXT, reveal), 10);
        }
        int iconSize = quit ? 20 : 22;
        float iconLeft = button.right() - 32.0F - iconSize / 2.0F - (1.0F - reveal) * 5.0F;
        PauseMenuGlyphs.Icon icon = switch (button.action()) {
            case RESUME -> PauseMenuGlyphs.Icon.PLAY;
            case OPTIONS -> PauseMenuGlyphs.Icon.SETTINGS;
            case LAN -> PauseMenuGlyphs.Icon.NETWORK;
            case QUIT_TO_TITLE -> PauseMenuGlyphs.Icon.EXIT;
        };
        PauseMenuGlyphs.draw(new ExtendedGuiGraphics(graphics), icon,
                iconLeft, button.top() + (button.height() - iconSize) / 2.0F,
                iconSize, color);
    }

    // ---- state and labels ----

    private String hint(ButtonSpec button) {
        if (button.action() == ButtonAction.LAN) {
            return tr("menu.raidpack.pause.lan_unavailable");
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
            case LAN -> {}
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
        return action != ButtonAction.LAN;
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
