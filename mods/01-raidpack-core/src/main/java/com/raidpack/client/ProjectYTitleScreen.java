package com.raidpack.client;

import net.minecraft.client.resources.language.I18n;

import com.raidpack.ExampleMod;
import icyllis.modernui.graphics.text.OutlineFont;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import icyllis.modernui.mc.text.GlyphManager;
import icyllis.modernui.mc.text.TextLayout;
import icyllis.modernui.mc.text.TextLayoutEngine;
import icyllis.modernui.mc.text.TextLayoutProcessor;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.OptionsScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.gui.ModListScreen;
import org.lwjgl.glfw.GLFW;

import java.util.Map;
import java.util.WeakHashMap;

/** Left-aligned navigation over the Project Y backdrop, on frosted glass plates. */
public final class ProjectYTitleScreen extends Screen {
    private static final int DESIGN_WIDTH = 1280;
    private static final int DESIGN_HEIGHT = 720;
    private static final ResourceLocation WORDMARK = new ResourceLocation(
            ExampleMod.MODID, "textures/gui/raidpack_wordmark.png");

    private static final ButtonSpec[] BUTTONS = {
            new ButtonSpec("menu.raidpack.title.enter_zone", 64, 206, 348, 66, ButtonAction.SINGLEPLAYER),
            new ButtonSpec("menu.raidpack.title.multiplayer", 64, 284, 348, 66, ButtonAction.MULTIPLAYER),
            new ButtonSpec("menu.raidpack.title.options", 64, 362, 348, 66, ButtonAction.OPTIONS),
            new ButtonSpec("menu.raidpack.title.mods", 64, 440, 348, 66, ButtonAction.MODS),
            new ButtonSpec("menu.raidpack.title.quit", 64, 584, 348, 52, ButtonAction.QUIT),
    };
    private static final int QUIT_TEXT_REST = 0xFFD4D8D5;
    private static final float ICON_CENTER_INSET = 32.0F;

    private static String tr(String key, Object... args) {
        return I18n.get(key, args);
    }

    private final Map<TextLayout, LabelInk> labelInkCache = new WeakHashMap<>();
    private final UiAnim.FrameClock frameClock = new UiAnim.FrameClock();
    private final float[] buttonHover = new float[BUTTONS.length];
    private float openElapsed;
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
        labelInkCache.clear();
        focusedButton = 0;
        keyboardFocus = false;
        frameClock.reset();
        openElapsed = 0.0F;
        java.util.Arrays.fill(buttonHover, 0.0F);
        // The main menu opens long before the character list, so the skin request
        // starts here and is usually resolved by the time the grid is drawn.
        ProjectYMenuFigure.preload(minecraft);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.graphics = graphics;
        updateLayout();
        float dt = frameClock.step();
        openElapsed = Math.min(1.0F, openElapsed + Math.max(dt, openElapsed == 0.0F ? 1.0F / 120.0F : 0.0F));
        ProjectYMenuArt.titleBackground(graphics, width, height, mouseX, mouseY);

        int hoveredIndex = buttonAt(toDesignX(mouseX), toDesignY(mouseY));
        int activeIndex = hoveredIndex >= 0 ? hoveredIndex : (keyboardFocus ? focusedButton : -1);
        UiAnim.stepHoverArray(buttonHover, activeIndex, dt, 18.0F);
        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            for (int index = 0; index < BUTTONS.length; index++) {
                drawButtonPlate(index);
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
        return UiAnim.easeOutCubic(openElapsed / 0.165F);
    }

    private float buttonReveal(int index) {
        return UiAnim.easeOutCubic((openElapsed - 0.025F - index * 0.022F) / 0.145F);
    }

    private void drawHeader(GuiGraphics graphics) {
        float reveal = headerReveal();
        if (reveal <= 0.01F) return;
        float slideX = -(1.0F - reveal) * 5.0F;
        graphics.pose().pushPose();
        graphics.pose().translate(slideX, 0.0F, 0.0F);
        try {
            // Preserve the approved artwork's aspect ratio with mipmapped filtering for crisp edges.
            SmoothGuiTextures.draw(graphics, WORDMARK, reveal, () ->
                    graphics.blit(WORDMARK, 52, 74, 360, 120,
                            0, 0, 2172, 724, 2172, 724));
        } finally {
            graphics.pose().popPose();
        }
    }

    private void drawButtonPlate(int index) {
        float reveal = buttonReveal(index);
        if (reveal <= 0.01F) return;
        ButtonSpec button = BUTTONS[index];
        float hover = buttonHover[index];
        boolean focused = keyboardFocus && index == focusedButton;
        int slideX = Math.round(-(1.0F - reveal) * 6.0F);
        if (button.action() == ButtonAction.SINGLEPLAYER) {
            ProjectYMenuArt.primaryButton(graphics, button.left() + slideX, button.top(),
                    button.right() + slideX, button.bottom(), hover, focused, true, reveal);
        } else {
            ProjectYMenuArt.menuActionButton(graphics, button.left() + slideX, button.top(),
                    button.right() + slideX, button.bottom(), hover, focused, true, reveal);
        }
    }

    private void drawButtonLabel(GuiGraphics graphics, int index) {
        float reveal = buttonReveal(index);
        if (reveal < 0.05F) return;
        ButtonSpec button = BUTTONS[index];
        float hover = buttonHover[index];
        boolean primary = button.action() == ButtonAction.SINGLEPLAYER;
        boolean quit = button.action() == ButtonAction.QUIT;
        float size = quit ? 15.0F : 18.0F;
        int restColor = primary ? ProjectYMenuArt.ON_AMBER : (quit ? QUIT_TEXT_REST : ProjectYMenuArt.TEXT);
        int targetColor = primary ? ProjectYMenuArt.ON_AMBER : ProjectYMenuArt.AMBER;
        int color = UiAnim.scaleAlpha(UiAnim.lerpArgb(restColor, targetColor, hover), reveal);
        float centerY = button.top() + button.height() / 2.0F;
        float slideX = -(1.0F - reveal) * 6.0F;
        drawCenteredBaselineText(graphics, tr(button.label()), button.left() + 28.0F + slideX, centerY, color, size, primary);
        // Align every right-hand glyph on the same vertical axis across all menu buttons.
        float iconSize = quit ? 20.0F : primary ? 24.0F : 22.0F;
        float iconLeft = button.right() - ICON_CENTER_INSET - iconSize / 2.0F + slideX;
        PauseMenuGlyphs.Icon icon = switch (button.action()) {
            case SINGLEPLAYER -> PauseMenuGlyphs.Icon.ZONE;
            case MULTIPLAYER -> PauseMenuGlyphs.Icon.NETWORK;
            case OPTIONS -> PauseMenuGlyphs.Icon.SETTINGS;
            case MODS -> PauseMenuGlyphs.Icon.MODS;
            case QUIT -> PauseMenuGlyphs.Icon.EXIT;
        };
        PauseMenuGlyphs.draw(new ExtendedGuiGraphics(graphics), icon,
                iconLeft, centerY - iconSize / 2.0F, iconSize, color);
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

    private record LabelInk(float top, float bottom) {}

    private void drawCenteredBaselineText(GuiGraphics graphics, String text, float x, float centerY,
                                          int color, float size, boolean bold) {
        Component styled = Component.literal(text).withStyle(style -> style.withBold(bold));
        TextLayout layout = TextLayoutEngine.getInstance().lookupFormattedLayout(styled);
        LabelInk ink = labelInkCache.computeIfAbsent(layout, this::measureLabelInk);
        float scale = size / 9.0F;
        float y = centerY - (TextLayout.sBaselineOffset + (ink.top() + ink.bottom()) / 2.0F) * scale;
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, styled, 0, 0, color, false);
        graphics.pose().popPose();
    }

    private LabelInk measureLabelInk(TextLayout layout) {
        int density = TextLayoutEngine.getInstance().getResLevel();
        int fontSize = TextLayoutProcessor.computeFontSize(density);
        var context = new java.awt.font.FontRenderContext(null,
                GlyphManager.sAntiAliasing, GlyphManager.sFractionalMetrics);
        float top = Float.POSITIVE_INFINITY;
        float bottom = Float.NEGATIVE_INFINITY;
        int[] glyphs = layout.getGlyphs();
        float[] positions = layout.getPositions();
        for (int index = 0; index < glyphs.length; index++) {
            if (!(layout.getFont(index) instanceof OutlineFont outline)) {
                return new LabelInk(-TextLayoutProcessor.sBaseFontSize, 0.0F);
            }
            var vector = outline.chooseFont(fontSize).createGlyphVector(context, new int[]{glyphs[index]});
            var bounds = vector.getGlyphVisualBounds(0).getBounds2D();
            if (bounds.isEmpty()) continue;
            float gy = positions[index * 2 + 1];
            top = Math.min(top, gy + (float) bounds.getMinY() / density);
            bottom = Math.max(bottom, gy + (float) bounds.getMaxY() / density);
        }
        return Float.isFinite(top) ? new LabelInk(top, bottom)
                : new LabelInk(-TextLayoutProcessor.sBaseFontSize, 0.0F);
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
