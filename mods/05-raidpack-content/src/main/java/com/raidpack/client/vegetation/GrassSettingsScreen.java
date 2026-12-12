package com.raidpack.client.vegetation;

import com.raidpack.client.GlassTheme;
import com.raidpack.content.GrassConfig;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Local grass quality control using the same Modern UI geometry as Project Y menus. */
public final class GrassSettingsScreen extends Screen {
    private final Screen parent;
    private DensitySlider slider;
    private double draft;
    private int left, top, panelWidth;

    public GrassSettingsScreen(Screen parent) {
        super(Component.translatable("g6.grass.title"));
        this.parent = parent;
        draft = GrassConfig.DENSITY.get();
    }
    @Override protected void init() {
        panelWidth = Math.min(360, width - 24);
        left = (width - panelWidth) / 2;
        top = Math.max(8, (height - 226) / 2);
        slider = addRenderableWidget(new DensitySlider(left + 18, top + 70, panelWidth - 36));
        int buttonWidth = (panelWidth - 44) / 2;
        addRenderableWidget(new ModernButton(left + 18, top + 148, buttonWidth, Component.translatable("g6.grass.defaults"), () -> {
            draft = GrassDensity.DEFAULT;
            slider.resetValue();
        }));
        addRenderableWidget(new ModernButton(left + 26 + buttonWidth, top + 148, buttonWidth, Component.translatable("g6.grass.apply"), () -> {
            GrassConfig.DENSITY.set(draft);
            GrassConfig.DENSITY.save();
            onClose();
        }));
        addRenderableWidget(new ModernButton(left + 18, top + 186, panelWidth - 36, Component.translatable("g6.grass.back"), this::onClose));
    }
    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
        GlassTheme.drawMinimalPanel(modern, left, top, left + panelWidth, top + 226);
        graphics.drawString(font, tr("g6.grass.heading"), left + 18, top + 20, GlassTheme.TEXT, false);
        graphics.drawString(font, tr("g6.grass.subtitle"), left + 18, top + 42, GlassTheme.MUTED, false);
        graphics.drawWordWrap(font, Component.translatable("g6.grass.hint"),
                left + 18, top + 110, panelWidth - 36, GlassTheme.MUTED);
        super.render(graphics, mouseX, mouseY, partialTick);
    }
    @Override public void onClose() { minecraft.setScreen(parent); }
    private static String tr(String key, Object... args) { return I18n.get(key, args); }

    static final class ModernButton extends AbstractButton {
        private final Runnable action;
        ModernButton(int x, int y, int width, Component label, Runnable action) {
            super(x, y, width, 24, label);
            this.action = action;
        }
        @Override public void onPress() { action.run(); }
        @Override protected void updateWidgetNarration(NarrationElementOutput output) { defaultButtonNarrationText(output); }
        @Override public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            GlassTheme.drawMinimalButton(new ExtendedGuiGraphics(graphics), getX(), getY(), getX() + width, getY() + height,
                    isHoveredOrFocused(), active, false, GlassTheme.ACCENT_HUD, GlassTheme.ACCENT_SOFT_HUD);
            graphics.drawCenteredString(Minecraft.getInstance().font, getMessage(), getX() + width / 2, getY() + 8, GlassTheme.TEXT);
        }
    }
    private final class DensitySlider extends AbstractSliderButton {
        DensitySlider(int x, int y, int width) {
            super(x, y, width, 28, Component.empty(), (draft - GrassDensity.MIN) / (GrassDensity.MAX - GrassDensity.MIN));
            updateMessage();
        }
        void resetValue() {
            value = (draft - GrassDensity.MIN) / (GrassDensity.MAX - GrassDensity.MIN);
            updateMessage();
        }
        @Override protected void updateMessage() { setMessage(Component.translatable("g6.grass.density", Math.round(draft * 100))); }
        @Override protected void applyValue() {
            draft = Math.round((GrassDensity.MIN + value * (GrassDensity.MAX - GrassDensity.MIN)) * 20) / 20.0;
        }
        @Override public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            GlassTheme.drawMinimalButton(modern, getX(), getY(), getX() + width, getY() + height,
                    isHoveredOrFocused(), true, false, GlassTheme.ACCENT_HUD, GlassTheme.ACCENT_SOFT_HUD);
            int handle = getX() + 4 + (int) (value * (width - 12));
            modern.setColor(GlassTheme.ACCENT_HUD);
            modern.fillRoundRect(handle, getY() + 3, handle + 4, getY() + height - 3, 2);
            graphics.drawCenteredString(font, getMessage(), getX() + width / 2, getY() + 10, GlassTheme.TEXT);
        }
    }
}
