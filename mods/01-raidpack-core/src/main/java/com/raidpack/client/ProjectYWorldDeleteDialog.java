package com.raidpack.client;

import icyllis.modernui.mc.ExtendedGuiGraphics;
import journeymap.client.ui.component.buttons.CheckBox;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.MultiLineLabel;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraftforge.fml.ModList;
import org.lwjgl.glfw.GLFW;

/** Projects the world confirmation into the menu without taking ownership of deletion. */
final class ProjectYWorldDeleteDialog extends ProjectYMenuDialog {
    private static final int DETAILS_TOP = 38;
    private static final int LINE_HEIGHT = 11;
    private static final int CHECKBOX_HEIGHT = 20;
    private static final String DELETE_KEY = "selectWorld.deleteButton";

    private final ProjectYWorldSelectionScreen parent;
    private final ConfirmScreen confirmation;
    private final String worldName;
    private MultiLineLabel details = MultiLineLabel.EMPTY;
    private Button confirmButton;
    private Checkbox mapOption;
    private boolean bound;

    ProjectYWorldDeleteDialog(ProjectYWorldSelectionScreen parent, ConfirmScreen confirmation, String worldName) {
        super(Component.translatable("menu.raidpack.delete_character"), 320);
        this.parent = parent;
        this.confirmation = confirmation;
        this.worldName = worldName;
    }

    static boolean isWorldConfirmation(ConfirmScreen screen) {
        return hasKey(screen.getTitle(), "selectWorld.deleteQuestion");
    }

    private static boolean hasKey(Component text, String key) {
        return text.getContents() instanceof TranslatableContents translation && translation.getKey().equals(key);
    }

    @Override
    protected void init() {
        if (!bound) {
            // Keep the original confirmation's callbacks and checkbox alive for the life of the dialog.
            confirmation.init(minecraft, width, height);
            for (GuiEventListener child : confirmation.children()) {
                if (child instanceof Button button && hasKey(button.getMessage(), DELETE_KEY)) {
                    confirmButton = button;
                    break;
                }
            }
            bound = true;
        }
        details = MultiLineLabel.create(font,
                Component.translatable("menu.raidpack.delete_character_warning", worldName),
                panelWidth - 2 * PADDING, 5);

        mapOption = null;
        if (ModList.get().isLoaded("journeymap")) {
            mapOption = JourneyMapOption.create(this, detailsBottom() + 8);
            if (mapOption != null) {
                addRenderableWidget(mapOption);
            }
        }
        int buttonTop = buttonTop();
        var cancel = addRenderableWidget(new DialogButton(PADDING, buttonTop, CommonComponents.GUI_CANCEL,
                ButtonStyle.SECONDARY, this::onClose));
        if (confirmButton != null) {
            addRenderableWidget(new DialogButton(PADDING + buttonWidth() + BUTTON_GAP, buttonTop,
                    confirmButton.getMessage(), ButtonStyle.DESTRUCTIVE, confirmButton::onPress));
        }
        setInitialFocus(cancel);
    }

    private int detailsBottom() {
        return DETAILS_TOP + details.getLineCount() * LINE_HEIGHT;
    }

    private int buttonTop() {
        return detailsBottom() + (mapOption == null ? 12 : 16 + CHECKBOX_HEIGHT);
    }

    @Override
    int panelHeight() {
        return buttonTop() + BUTTON_HEIGHT + PADDING;
    }

    @Override
    void renderBackdrop(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (parent.width == width && parent.height == height) {
            parent.render(graphics, -1, -1, partialTick);
        } else {
            ProjectYMenuArt.characterSelectionBackground(graphics, width, height);
        }
        graphics.flush();
        graphics.fill(RenderType.guiOverlay(), 0, 0, width, height, 0xA0080D10);
    }

    @Override
    void renderContent(GuiGraphics graphics) {
        drawLabel(graphics, getTitle(), PADDING, PADDING, ProjectYMenuArt.TEXT, 12);
        details.renderLeftAlignedNoShadow(graphics, PADDING, DETAILS_TOP, LINE_HEIGHT, ProjectYMenuArt.MUTED);
    }

    @Override
    public Component getNarrationMessage() {
        return CommonComponents.joinForNarration(getTitle(),
                Component.translatable("menu.raidpack.delete_character_warning", worldName));
    }

    @Override
    public void onClose() {
        confirmation.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0);
    }

    // Resolve the optional JourneyMap widget only when the mod is installed.
    private static final class JourneyMapOption extends Checkbox {
        private final ProjectYWorldDeleteDialog dialog;
        private final CheckBox original;
        private float hoverProgress;
        private float checkProgress;

        private static Checkbox create(ProjectYWorldDeleteDialog dialog, int y) {
            for (GuiEventListener child : dialog.confirmation.children()) {
                if (child instanceof CheckBox checkBox) {
                    return new JourneyMapOption(dialog, y, checkBox);
                }
            }
            return null;
        }

        private JourneyMapOption(ProjectYWorldDeleteDialog dialog, int y, CheckBox original) {
            super(PADDING, y, dialog.panelWidth - 2 * PADDING, CHECKBOX_HEIGHT,
                    Component.translatable("menu.raidpack.delete_journeymap"), original.getToggled());
            this.dialog = dialog;
            this.original = original;
            this.checkProgress = original.getToggled() ? 1.0F : 0.0F;
        }

        @Override
        public void onPress() {
            original.toggle();
            if (selected() != original.getToggled()) {
                super.onPress();
            }
        }

        @Override
        public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            float dt = dialog.dialogFrameDt();
            hoverProgress = UiAnim.approach(hoverProgress, isHoveredOrFocused() ? 1.0F : 0.0F, dt, 18.0F);
            checkProgress = UiAnim.approach(checkProgress, selected() ? 1.0F : 0.0F, dt, 22.0F);
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            int x = getX();
            int y = getY() + 3;
            float highlight = Math.max(hoverProgress, checkProgress);
            int border = UiAnim.lerpArgb(0x996A7376, ProjectYMenuArt.AMBER, highlight);
            modern.setColor(UiAnim.lerpArgb(0xE5182023, 0xE8242B2D, hoverProgress));
            modern.fillRoundRect(x, y, x + 14, y + 14, 3);
            modern.setColor(border);
            modern.setStrokeWidth(UiAnim.lerp(0.65F, 0.85F, highlight));
            modern.strokeRoundRect(x + 0.5F, y + 0.5F, x + 13.5F, y + 13.5F, 3);
            if (checkProgress > 0.02F) {
                int tickColor = UiAnim.scaleAlpha(border, checkProgress);
                FieldHudArt.line(modern, x + 3.5F, y + 7, x + 6, y + 9.5F, 1.2F, tickColor);
                FieldHudArt.line(modern, x + 6, y + 9.5F, x + 10.5F, y + 4.5F, 1.2F, tickColor);
            }
            dialog.drawLabel(graphics, getMessage(), x + 22, y + 2.5F, ProjectYMenuArt.TEXT, 9);
        }
    }
}
