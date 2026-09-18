package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.glfw.GLFW;

import java.util.concurrent.CompletionException;

/** Character creation screen backed by a fresh copy of the base map. */
public final class ProjectYCharacterCreationScreen extends Screen {
    private static final ResourceLocation BACKGROUND = new ResourceLocation(
            ExampleMod.MODID, "textures/gui/project_y_title_background.png");
    private static final int BACKGROUND_WIDTH = 1536;
    private static final int BACKGROUND_HEIGHT = 1024;
    private static final int DESIGN_WIDTH = 1280;
    private static final int DESIGN_HEIGHT = 720;
    private static final int PANEL_WIDTH = 620;
    private static final int PANEL_HEIGHT = 310;
    private static final int ACCENT = 0xFFFFB347;
    private static final int TEXT = 0xFFF2EEE5;
    private static final int MUTED = 0xFFB0B9B2;
    private static final int DIM = 0xFF74817A;

    private final Screen parent;
    private EditBox nameEdit;
    private GlassButton createButton;
    private String status = "КАРТА БУДЕТ СКОПИРОВАНА ИЗ STALCRAFT ZONE";
    private boolean busy;
    private float layoutScale = 1.0F;
    private float originX;
    private float originY;

    public ProjectYCharacterCreationScreen(Screen parent) {
        super(Component.literal("Создание персонажа"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        updateLayout();
        int left = (DESIGN_WIDTH - PANEL_WIDTH) / 2;
        int top = (DESIGN_HEIGHT - PANEL_HEIGHT) / 2;
        nameEdit = new EditBox(font, left + 35, top + 108, PANEL_WIDTH - 70, 28,
                Component.literal("Позывной"));
        nameEdit.setMaxLength(40);
        nameEdit.setValue(minecraft.getUser().getName());
        nameEdit.setResponder(value -> updateCreateButton());
        addRenderableWidget(nameEdit);

        createButton = new GlassButton(left + 35, top + 170, 265, 44,
                Component.literal("СОЗДАТЬ ПЕРСОНАЖА"), this::createCharacter);
        addRenderableWidget(createButton);
        addRenderableWidget(new GlassButton(left + 320, top + 170, 265, 44,
                Component.literal("НАЗАД"), this::onClose));
        setInitialFocus(nameEdit);
        updateCreateButton();
    }

    private void updateCreateButton() {
        if (createButton != null) {
            createButton.active = !busy && nameEdit != null && !nameEdit.getValue().trim().isEmpty();
        }
    }

    private void createCharacter() {
        if (busy) {
            return;
        }
        busy = true;
        status = "КОПИРОВАНИЕ КАРТЫ... ЭТО МОЖЕТ ЗАНЯТЬ ВРЕМЯ";
        updateCreateButton();
        ProjectYMapSnapshot.prepareAsync(minecraft, nameEdit.getValue()).whenComplete((prepared, error) ->
                minecraft.execute(() -> {
                    if (error != null) {
                        busy = false;
                        status = messageFor(error);
                        updateCreateButton();
                        return;
                    }
                    try {
                        prepared.open(minecraft);
                    } catch (RuntimeException exception) {
                        busy = false;
                        status = messageFor(exception);
                        updateCreateButton();
                    }
                }));
    }

    private static String messageFor(Throwable error) {
        Throwable cause = error;
        while ((cause instanceof CompletionException || cause instanceof RuntimeException)
                && cause.getCause() != null) {
            cause = cause.getCause();
        }
        String message = cause.getMessage();
        return message == null || message.isBlank() ? "ОШИБКА СОЗДАНИЯ ПЕРСОНАЖА" : message;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        updateLayout();
        double designMouseX = toDesignX(mouseX);
        double designMouseY = toDesignY(mouseY);
        drawBackground(graphics);
        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            int left = (DESIGN_WIDTH - PANEL_WIDTH) / 2;
            int top = (DESIGN_HEIGHT - PANEL_HEIGHT) / 2;
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            GlassTheme.drawMenuPanel(modern, graphics, left, top, left + PANEL_WIDTH, top + PANEL_HEIGHT);
            drawText(graphics, "СОЗДАНИЕ ПЕРСОНАЖА", left + 35, top + 30, TEXT, 18);
            drawText(graphics, "ОДНА ЗОНА  //  ОТДЕЛЬНОЕ СОХРАНЕНИЕ ПРОГРЕССА", left + 36,
                    top + 56, ACCENT, 8);
            graphics.fill(left + 35, top + 73, left + PANEL_WIDTH - 35, top + 74, 0xFF9A6A35);
            drawText(graphics, "ПОЗЫВНОЙ", left + 36, top + 93, MUTED, 8);
            drawText(graphics, status, left + 36, top + 237, busy ? ACCENT : DIM, 8);
            drawText(graphics, "Снимок карты не включает игрока и его прогресс.", left + 36,
                    top + 258, DIM, 8);
            super.render(graphics, (int) Math.round(designMouseX), (int) Math.round(designMouseY),
                    partialTick);
        } finally {
            graphics.pose().popPose();
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        return super.mouseClicked(toDesignX(mouseX), toDesignY(mouseY), button);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        return super.mouseReleased(toDesignX(mouseX), toDesignY(mouseY), button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        return super.mouseDragged(toDesignX(mouseX), toDesignY(mouseY), button,
                dragX / layoutScale, dragY / layoutScale);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        return super.mouseScrolled(toDesignX(mouseX), toDesignY(mouseY), delta);
    }

    private void drawBackground(GuiGraphics graphics) {
        graphics.fill(0, 0, width, height, 0xFF080D0E);
        float scale = Math.max(width / (float) BACKGROUND_WIDTH, height / (float) BACKGROUND_HEIGHT);
        graphics.pose().pushPose();
        graphics.pose().translate(width * 0.5F, height * 0.5F, 0.0F);
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.blit(BACKGROUND, -BACKGROUND_WIDTH / 2, -BACKGROUND_HEIGHT / 2, 0,
                0, 0, BACKGROUND_WIDTH, BACKGROUND_HEIGHT, BACKGROUND_WIDTH, BACKGROUND_HEIGHT);
        graphics.pose().popPose();
        graphics.fill(0, 0, width, height, 0xA0071012);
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
        graphics.drawString(font, Component.literal(text), Math.round(x / scale), Math.round(y / scale), color, true);
        graphics.pose().popPose();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && !busy) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        if (!busy) {
            minecraft.setScreen(parent);
        }
    }

    private static final class GlassButton extends AbstractButton {
        private final PressAction action;

        private GlassButton(int x, int y, int width, int height, Component message, PressAction action) {
            super(x, y, width, height, message);
            this.action = action;
        }

        @Override
        public void onPress() {
            action.press();
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            boolean activeButton = isActive() && isHoveredOrFocused();
            GlassTheme.drawMenuButton(modern, graphics, getX(), getY(), getX() + getWidth(), getY() + getHeight(),
                    activeButton, isActive(), ACCENT, 0xFF9A6A35);
            int color = !isActive() ? DIM : activeButton ? TEXT : MUTED;
            int textWidth = Minecraft.getInstance().font.width(getMessage());
            graphics.drawString(Minecraft.getInstance().font, getMessage(),
                    getX() + (getWidth() - textWidth) / 2, getY() + 17, color, true);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }

        @FunctionalInterface
        private interface PressAction {
            void press();
        }
    }

}
