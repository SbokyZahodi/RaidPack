package com.raidpack.client;

import net.minecraft.client.resources.language.I18n;

import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineLabel;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.concurrent.CompletionException;

/** Character creation backed by a fresh copy of the base map. */
public final class ProjectYCharacterCreationScreen extends ProjectYMenuDialog {
    private static String tr(String key, Object... args) {
        return I18n.get(key, args);
    }

    private static final Component TITLE = Component.translatable("menu.raidpack.creation.title");
    private static final Component CALLSIGN = Component.translatable("menu.raidpack.creation.callsign");
    private static final Component CREATING = Component.translatable("menu.raidpack.creation.creating");
    private static final int FIELD_TOP = 51;
    private static final int FIELD_HEIGHT = 22;
    private static final int BUTTON_TOP = 85;
    private static final int FORM_HEIGHT = BUTTON_TOP + BUTTON_HEIGHT + PADDING;

    private final Screen parent;
    private EditBox nameEdit;
    private DialogButton createButton;
    private DialogButton backButton;
    private MultiLineLabel error = MultiLineLabel.EMPTY;
    private boolean busy;

    public ProjectYCharacterCreationScreen(Screen parent) {
        super(TITLE, 320);
        this.parent = parent;
    }

    @Override
    protected void init() {
        String name = nameEdit == null ? minecraft.getUser().getName() : nameEdit.getValue();
        nameEdit = addRenderableWidget(new CallsignField());
        nameEdit.setMaxLength(40);
        nameEdit.setValue(name);
        nameEdit.setResponder(value -> updateCreateButton());

        createButton = addRenderableWidget(new DialogButton(PADDING, BUTTON_TOP, Component.translatable("menu.raidpack.creation.create"),
                ButtonStyle.PRIMARY, this::createCharacter));
        backButton = addRenderableWidget(new DialogButton(PADDING + buttonWidth() + BUTTON_GAP, BUTTON_TOP,
                Component.translatable("menu.raidpack.creation.back"), ButtonStyle.SECONDARY, this::onClose));
        setInputsVisible(!busy);
        if (!busy) {
            setInitialFocus(nameEdit);
        }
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
        // While the copy runs the panel becomes a waiting state: rotor and status only.
        setInputsVisible(false);
        updateCreateButton();
        ProjectYMapSnapshot.prepareAsync(minecraft, nameEdit.getValue()).whenComplete((prepared, error) ->
                minecraft.execute(() -> {
                    if (error != null) {
                        fail(messageFor(error));
                        return;
                    }
                    try {
                        prepared.open(minecraft);
                    } catch (RuntimeException exception) {
                        fail(messageFor(exception));
                    }
                }));
    }

    private void fail(String message) {
        busy = false;
        error = MultiLineLabel.create(font, Component.literal(message), panelWidth - 2 * PADDING);
        setInputsVisible(true);
        updateCreateButton();
    }

    private void setInputsVisible(boolean visible) {
        if (nameEdit == null || createButton == null || backButton == null) {
            return;
        }
        nameEdit.setVisible(visible);
        createButton.visible = visible;
        backButton.visible = visible;
        if (!visible) {
            nameEdit.setFocused(false);
            setFocused(null);
        }
    }

    private static String messageFor(Throwable error) {
        Throwable cause = error;
        while ((cause instanceof CompletionException || cause instanceof RuntimeException)
                && cause.getCause() != null) {
            cause = cause.getCause();
        }
        String message = cause.getMessage();
        return message == null || message.isBlank() ? tr("menu.raidpack.creation.error") : message;
    }

    @Override
    public void tick() {
        nameEdit.tick();
    }

    @Override
    int panelHeight() {
        return busy || error.getLineCount() == 0 ? FORM_HEIGHT : FORM_HEIGHT + 10 * error.getLineCount();
    }

    @Override
    void renderContent(GuiGraphics graphics) {
        if (busy) {
            ProjectYVanillaLoading.drawRotor(graphics, panelWidth / 2, 49, 0.7F);
            drawLabel(graphics, CREATING, (panelWidth - font.width(CREATING)) / 2.0F, 88, ProjectYMenuArt.AMBER, 9);
            return;
        }
        drawLabel(graphics, Component.translatable("menu.raidpack.creation.heading"), PADDING, PADDING,
                ProjectYMenuArt.TEXT, 12);
        drawLabel(graphics, CALLSIGN, PADDING, 38, ProjectYMenuArt.MUTED, 8);
        error.renderLeftAlignedNoShadow(graphics, PADDING, BUTTON_TOP + BUTTON_HEIGHT + 8,
                10, ProjectYMenuArt.DANGER);
    }

    @Override
    public void onClose() {
        if (!busy) {
            minecraft.setScreen(parent);
        }
    }

    private final class CallsignField extends EditBox {
        private static final int INSET = 7;

        CallsignField() {
            super(ProjectYCharacterCreationScreen.this.font, PADDING, FIELD_TOP,
                    panelWidth - 2 * PADDING, FIELD_HEIGHT, CALLSIGN);
            setBordered(false);
            setTextColor(ProjectYMenuArt.TEXT);
        }

        @Override
        public int getInnerWidth() {
            return super.getInnerWidth() - 2 * INSET;
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            super.onClick(mouseX - INSET, mouseY);
        }

        @Override
        public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            int right = getX() + getWidth();
            int bottom = getY() + getHeight();
            modern.setColor(0xE5182023);
            modern.fillRoundRect(getX(), getY(), right, bottom, 3);
            modern.setColor(isFocused() ? ProjectYMenuArt.AMBER : 0x996A7376);
            modern.setStrokeWidth(0.65F);
            modern.strokeRoundRect(getX() + 0.5F, getY() + 0.5F, right - 0.5F, bottom - 0.5F, 3);
            graphics.pose().pushPose();
            graphics.pose().translate(INSET, (getHeight() - font.lineHeight) / 2.0F, 0);
            try {
                super.renderWidget(graphics, mouseX - INSET, mouseY, partialTick);
            } finally {
                graphics.pose().popPose();
            }
        }
    }
}
