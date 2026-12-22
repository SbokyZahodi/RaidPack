package com.raidpack.client;

import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

abstract class ProjectYMenuDialog extends Screen {
    static final int PADDING = 16;
    static final int BUTTON_HEIGHT = 24;
    static final int BUTTON_GAP = 8;

    final int panelWidth;
    private final UiAnim.FrameClock frameClock = new UiAnim.FrameClock();
    private float openElapsed;
    private float lastFrameDt;
    private float panelReveal = 1.0F;

    ProjectYMenuDialog(Component title, int panelWidth) {
        super(title);
        this.panelWidth = panelWidth;
    }

    abstract int panelHeight();

    abstract void renderContent(GuiGraphics graphics);

    float dialogFrameDt() {
        return lastFrameDt;
    }

    float dialogReveal() {
        return panelReveal;
    }

    void renderBackdrop(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        ProjectYMenuArt.background(graphics, width, height);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        lastFrameDt = frameClock.step();
        openElapsed = Math.min(1.0F, openElapsed + Math.max(lastFrameDt, openElapsed == 0.0F ? 1.0F / 120.0F : 0.0F));
        panelReveal = UiAnim.easeOutCubic(openElapsed / 0.135F);

        renderBackdrop(graphics, mouseX, mouseY, partialTick);
        graphics.flush();
        float animScale = UiAnim.lerp(0.972F, 1.0F, panelReveal);
        float offsetY = (1.0F - panelReveal) * 4.5F;
        float baseScale = scale();
        float cx = panelWidth * 0.5F;
        float cy = panelHeight() * 0.5F;
        graphics.pose().pushPose();
        // Keep the dialog above the 3D figures on the character selection screen.
        graphics.pose().translate(left(), top() + offsetY * baseScale, 200);
        graphics.pose().scale(baseScale, baseScale, 1);
        graphics.pose().translate(cx, cy, 0);
        graphics.pose().scale(animScale, animScale, 1);
        graphics.pose().translate(-cx, -cy, 0);
        try {
            GlassTheme.drawMinimalPanel(new ExtendedGuiGraphics(graphics), 0, 0, panelWidth, panelHeight());
            renderContent(graphics);
            super.render(graphics, (int) Math.floor(localX(mouseX)), (int) Math.floor(localY(mouseY)), partialTick);
        } finally {
            graphics.pose().popPose();
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        return super.mouseClicked(localX(mouseX), localY(mouseY), button);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        return super.mouseReleased(localX(mouseX), localY(mouseY), button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        return super.mouseDragged(localX(mouseX), localY(mouseY), button, dragX / scale(), dragY / scale());
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        super.mouseMoved(localX(mouseX), localY(mouseY));
    }

    private float scale() {
        return Math.min(width / 960.0F, height / 540.0F);
    }

    private float left() {
        return (width - panelWidth * scale()) / 2;
    }

    private float top() {
        return (height - panelHeight() * scale()) / 2;
    }

    private double localX(double mouseX) {
        return (mouseX - left()) / scale();
    }

    private double localY(double mouseY) {
        return (mouseY - top()) / scale();
    }

    void drawLabel(GuiGraphics graphics, Component text, float x, float y, int color, float size) {
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0);
        graphics.pose().scale(size / 9, size / 9, 1);
        graphics.drawString(font, text, 0, 0, color, false);
        graphics.pose().popPose();
    }

    int buttonWidth() {
        return (panelWidth - 2 * PADDING - BUTTON_GAP) / 2;
    }

    enum ButtonStyle { PRIMARY, SECONDARY, DESTRUCTIVE }

    final class DialogButton extends AbstractButton {
        private final ButtonStyle style;
        private final Runnable action;
        private float hoverProgress;

        DialogButton(int x, int y, Component message, ButtonStyle style, Runnable action) {
            super(x, y, buttonWidth(), BUTTON_HEIGHT, message);
            this.style = style;
            this.action = action;
        }

        @Override
        public void onPress() {
            action.run();
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            boolean highlighted = isActive() && isHoveredOrFocused();
            hoverProgress = UiAnim.approach(hoverProgress, highlighted ? 1.0F : 0.0F, dialogFrameDt(), 18.0F);
            int right = getX() + getWidth();
            int bottom = getY() + getHeight();
            if (style == ButtonStyle.PRIMARY) {
                ProjectYMenuArt.primaryButton(graphics, getX(), getY(), right, bottom,
                        hoverProgress, isFocused(), isActive(), 1.0F);
            } else if (style == ButtonStyle.DESTRUCTIVE) {
                ProjectYMenuArt.dangerActionButton(graphics, getX(), getY(), right, bottom,
                        hoverProgress, isFocused(), isActive(), 1.0F);
            } else {
                ProjectYMenuArt.menuActionButton(graphics, getX(), getY(), right, bottom,
                        hoverProgress, isFocused(), isActive(), 1.0F);
            }
            int color = !isActive() ? ProjectYMenuArt.DISABLED_TEXT : switch (style) {
                case PRIMARY -> ProjectYMenuArt.ON_AMBER;
                case SECONDARY -> UiAnim.lerpArgb(ProjectYMenuArt.TEXT, ProjectYMenuArt.AMBER, hoverProgress);
                case DESTRUCTIVE -> UiAnim.lerpArgb(ProjectYMenuArt.DANGER, ProjectYMenuArt.DANGER_HOVER, hoverProgress);
            };
            drawLabel(graphics, getMessage(), getX() + (getWidth() - font.width(getMessage())) / 2.0F,
                    getY() + (getHeight() - 9) / 2.0F, color, 9);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }
}
