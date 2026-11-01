package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.ImageButton;
import net.minecraft.client.gui.components.LockIconButton;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

/**
 * Redraws stock Minecraft widgets as Project Y plates on top of the vanilla ones.
 *
 * <p>The screens themselves are kept - their layout, wording, option binding and
 * input handling stay vanilla. Only the pixels change: every button, cycle
 * button, checkbox and slider is covered by a graphite plate with an amber edge
 * and its label is redrawn in the Project Y type. Because the widget list is
 * walked after the screen rendered, widgets inside a scrolling
 * {@link AbstractSelectionList} are redrawn under that list's own scissor.</p>
 *
 * <p>Reskinning is done here rather than by resource pack because a resource
 * pack that ships {@code textures/gui/widgets.png} (the instance ships one)
 * outranks mod resources. Drawing after the fact is independent of pack order.</p>
 */
final class ProjectYWidgetSkin {
    /** 1.20.1 SRG name of {@code AbstractSliderButton.value}. */
    private static final String SLIDER_VALUE_FIELD = "f_93577_";

    private static final int SLIDER_HANDLE_WIDTH = 6;
    private static final int TEXT_PADDING = 4;
    /** Vanilla draws the checkbox square in a 20x20 widget and its label right of it. */
    private static final int CHECKBOX_BOX = 20;

    private static boolean sliderValueUnavailable;

    private ProjectYWidgetSkin() {
    }

    /** Whether a themed screen can replace this widget's pixels completely. */
    static boolean canReplace(AbstractWidget widget) {
        if (widget instanceof AbstractSliderButton slider) {
            return !Double.isNaN(sliderValue(slider));
        }
        return widget instanceof Checkbox
                || widget instanceof AbstractButton button && !isIconButton(button);
    }

    /** Paints the Project Y widget layer for an already rendered screen. */
    static void render(GuiGraphics graphics, Screen screen, int mouseX, int mouseY) {
        for (GuiEventListener child : screen.children()) {
            if (child instanceof AbstractSelectionList<?> list) {
                renderList(graphics, list, mouseX, mouseY);
            } else if (child instanceof AbstractWidget widget) {
                renderWidget(graphics, widget, mouseX, mouseY);
            }
        }
    }

    /** Entries live inside the list, so they need the list's own clip rectangle. */
    private static void renderList(GuiGraphics graphics, AbstractSelectionList<?> list,
                                   int mouseX, int mouseY) {
        int left = Math.max(0, list.getLeft());
        int top = Math.max(0, list.getTop());
        int right = Math.min(list.getRight(), Minecraft.getInstance().getWindow().getGuiScaledWidth());
        int bottom = Math.min(list.getBottom(), Minecraft.getInstance().getWindow().getGuiScaledHeight());
        if (right <= left || bottom <= top) {
            return;
        }
        graphics.enableScissor(left, top, right, bottom);
        try {
            for (GuiEventListener entry : list.children()) {
                if (entry instanceof ContainerEventHandler container) {
                    for (GuiEventListener rowChild : container.children()) {
                        if (rowChild instanceof AbstractWidget widget) {
                            renderWidget(graphics, widget, mouseX, mouseY);
                        }
                    }
                }
            }
        } finally {
            graphics.disableScissor();
        }
    }

    static void renderWidget(GuiGraphics graphics, AbstractWidget widget,
                                     int mouseX, int mouseY) {
        if (!widget.visible || widget.getWidth() < 8 || widget.getHeight() < 8) {
            return;
        }
        // Vanilla updates hover from the widget's own render pass, so scrolled-out
        // widgets and the mouse leaving the screen are already handled there.
        boolean hovered = widget.isHoveredOrFocused();
        if (widget instanceof AbstractSliderButton slider) {
            renderSlider(graphics, slider, hovered);
        } else if (widget instanceof Checkbox checkbox) {
            renderCheckbox(graphics, checkbox, hovered);
        } else if (widget instanceof AbstractButton button && !isIconButton(button)) {
            renderButton(graphics, button, hovered);
        }
    }

    private static void renderButton(GuiGraphics graphics, AbstractButton button, boolean hovered) {
        plate(graphics, button, hovered);
        drawCentered(graphics, button.getMessage(), button, textColor(button));
    }

    private static void renderCheckbox(GuiGraphics graphics, Checkbox checkbox, boolean hovered) {
        boolean enabled = checkbox.active;
        plate(graphics, checkbox, hovered);
        int boxTop = checkbox.getY() + (checkbox.getHeight() - 14) / 2;
        int boxLeft = checkbox.getX() + 3;
        int boxRight = boxLeft + 14;
        int boxBottom = boxTop + 14;
        graphics.fill(boxLeft, boxTop, boxRight, boxBottom, enabled ? 0x9A0A1011 : 0x60080C0D);
        graphics.fill(boxLeft, boxTop, boxRight, boxTop + 1,
                enabled ? ProjectYMenuArt.AMBER : ProjectYMenuArt.DISABLED_TEXT);
        graphics.fill(boxLeft, boxBottom - 1, boxRight, boxBottom,
                enabled ? 0x996A7376 : 0x60414B4D);
        if (checkbox.selected()) {
            graphics.fill(boxLeft + 3, boxTop + 4, boxRight - 3, boxBottom - 4,
                    enabled ? ProjectYMenuArt.AMBER : 0x776E7C78);
        }
        int textX = checkbox.getX() + CHECKBOX_BOX + TEXT_PADDING;
        int maxWidth = checkbox.getX() + checkbox.getWidth() - textX - TEXT_PADDING;
        drawLeft(graphics, checkbox.getMessage(), textX, textY(checkbox), maxWidth,
                textColor(checkbox));
    }

    private static void renderSlider(GuiGraphics graphics, AbstractSliderButton slider, boolean hovered) {
        double value = sliderValue(slider);
        if (Double.isNaN(value)) {
            // Leave the vanilla slider alone instead of painting a handle in the wrong place.
            return;
        }
        int x = slider.getX();
        int y = slider.getY();
        int width = slider.getWidth();
        int height = slider.getHeight();
        boolean enabled = slider.active;
        plateRect(graphics, slider, x, y, x + width, y + height, hovered, enabled,
                enabled && slider.isFocused());

        int travel = Math.max(1, width - SLIDER_HANDLE_WIDTH - 4);
        int handleX = x + 2 + (int) Math.round(Math.max(0.0, Math.min(1.0, value)) * travel);
        int trackTop = y + height / 2 - 1;
        int trackBottom = y + height / 2 + 1;
        graphics.fill(x + 2, trackTop, x + width - 2, trackBottom,
                enabled ? 0x4AC9D3CD : 0x2A6E7C78);
        if (enabled) {
            graphics.fill(x + 2, trackTop, handleX + SLIDER_HANDLE_WIDTH / 2, trackBottom, 0x8CE7B675);
            graphics.fill(handleX, y + 3, handleX + SLIDER_HANDLE_WIDTH, y + height - 3,
                    hovered ? 0xFFFFC566 : ProjectYMenuArt.AMBER);
            graphics.fill(handleX, y + 3, handleX + SLIDER_HANDLE_WIDTH, y + 4, 0x60FFF3DA);
        }
        drawCentered(graphics, slider.getMessage(), slider, textColor(slider));
    }

    /** The plate shared by every reskinned widget; mirrors {@link ProjectYMenuArt}'s panels. */
    private static void plate(GuiGraphics graphics, AbstractWidget widget, boolean hovered) {
        plateRect(graphics, widget, widget.getX(), widget.getY(),
                widget.getX() + widget.getWidth(), widget.getY() + widget.getHeight(),
                hovered, widget.active, widget.active && widget.isFocused());
    }

    private static void plateRect(GuiGraphics graphics, AbstractWidget widget,
                                  int left, int top, int right, int bottom,
                                  boolean hovered, boolean enabled, boolean focused) {
        ProjectYUiProbe.plate(widget, left, top, right, bottom);
        // The stock art and its own label are still underneath this layer, so an
        // opaque backing keeps the vanilla glyphs from ghosting through the glass.
        graphics.fill(left, top, right, bottom, enabled ? 0xFF0B1112 : 0xFF080C0D);
        ProjectYMenuArt.secondaryButton(graphics, left, top, right, bottom, hovered, focused, enabled);
        // Minecraft batches glyphs separately from fills. Submit the backing now,
        // before queuing the replacement label, so old text cannot reappear above it.
        graphics.flush();
    }

    private static void drawCentered(GuiGraphics graphics, Component text, AbstractWidget widget,
                                     int color) {
        Font font = Minecraft.getInstance().font;
        int maxWidth = widget.getWidth() - TEXT_PADDING * 2;
        Component trimmed = trim(font, text, maxWidth);
        int x = widget.getX() + (widget.getWidth() - font.width(trimmed)) / 2;
        graphics.drawString(font, trimmed, x, textY(widget), color, false);
    }

    private static void drawLeft(GuiGraphics graphics, Component text, int x, int y, int maxWidth,
                                 int color) {
        Font font = Minecraft.getInstance().font;
        graphics.drawString(font, trim(font, text, Math.max(8, maxWidth)), x, y, color, false);
    }

    /** Keeps labels inside their plate; vanilla draws button labels centred without a clip. */
    private static Component trim(Font font, Component text, int maxWidth) {
        if (font.width(text) <= maxWidth) {
            return text;
        }
        String plain = font.plainSubstrByWidth(text.getString(), Math.max(4, maxWidth - 6));
        return Component.literal(plain + "...");
    }

    private static int textY(AbstractWidget widget) {
        return widget.getY() + (widget.getHeight() - 8) / 2;
    }

    private static int textColor(AbstractWidget widget) {
        return widget.active ? ProjectYMenuArt.TEXT : ProjectYMenuArt.DISABLED_TEXT;
    }

    /** Icon-only buttons (image arrows, realm locks) keep their own art. */
    private static boolean isIconButton(AbstractButton button) {
        return button instanceof ImageButton || button instanceof LockIconButton;
    }

    /**
     * Reads the protected slider value; a single failure disables slider skinning
     * for the session so a remapping hiccup can never spam the log.
     */
    private static double sliderValue(AbstractSliderButton slider) {
        if (sliderValueUnavailable) {
            return Double.NaN;
        }
        try {
            Object value = ObfuscationReflectionHelper.getPrivateValue(
                    AbstractSliderButton.class, slider, SLIDER_VALUE_FIELD);
            return value instanceof Double number ? number : Double.NaN;
        } catch (Throwable failure) {
            sliderValueUnavailable = true;
            ExampleMod.LOGGER.warn("Project Y: slider values stay vanilla, cannot read "
                    + SLIDER_VALUE_FIELD, failure);
            return Double.NaN;
        }
    }
}
