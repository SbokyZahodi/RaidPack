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

    ProjectYMenuDialog(Component title, int panelWidth) {
        super(title);
        this.panelWidth = panelWidth;
    }

    abstract int panelHeight();

    abstract void renderContent(GuiGraphics graphics);

    void renderBackdrop(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        ProjectYMenuArt.background(graphics, width, height);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackdrop(graphics, mouseX, mouseY, partialTick);
        graphics.flush();
        graphics.pose().pushPose();
        // Keep the dialog above the 3D figures on the character selection screen.
        graphics.pose().translate(left(), top(), 200);
        graphics.pose().scale(scale(), scale(), 1);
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
            int right = getX() + getWidth();
            int bottom = getY() + getHeight();
            if (style == ButtonStyle.PRIMARY) {
                ProjectYMenuArt.primaryButton(graphics, getX(), getY(), right, bottom,
                        highlighted, isFocused(), isActive());
            } else if (style == ButtonStyle.DESTRUCTIVE) {
                ProjectYMenuArt.dangerActionButton(graphics, getX(), getY(), right, bottom,
                        highlighted, isFocused(), isActive());
            } else {
                ProjectYMenuArt.menuActionButton(graphics, getX(), getY(), right, bottom,
                        highlighted, isFocused(), isActive());
            }
            int color = !isActive() ? ProjectYMenuArt.DISABLED_TEXT : switch (style) {
                case PRIMARY -> ProjectYMenuArt.ON_AMBER;
                case SECONDARY -> highlighted ? ProjectYMenuArt.AMBER : ProjectYMenuArt.TEXT;
                case DESTRUCTIVE -> highlighted ? ProjectYMenuArt.DANGER_HOVER : ProjectYMenuArt.DANGER;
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
