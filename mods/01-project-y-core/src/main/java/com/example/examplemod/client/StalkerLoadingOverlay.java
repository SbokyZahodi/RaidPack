package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.util.Mth;
import net.minecraftforge.fml.earlydisplay.DisplayWindow;

import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Project Y's Forge startup surface. This is deliberately self-contained:
 * Forge constructs it before normal client screens and resource reloads have
 * completed, so it must not depend on the rest of the HUD or title-screen UI.
 */
public final class StalkerLoadingOverlay extends LoadingOverlay {
    private static final ResourceLocation BACKGROUND = new ResourceLocation(
            ExampleMod.MODID, "textures/gui/project_y_title_background.png");
    private static final int BACKGROUND_WIDTH = 1536;
    private static final int BACKGROUND_HEIGHT = 1024;
    private static final int DESIGN_WIDTH = 1280;
    private static final int DESIGN_HEIGHT = 720;

    private static final int TEXT = 0xFFF0E9D6;
    private static final int MUTED = 0xFFB7B8A6;
    private static final int DIM = 0xFF6D7569;
    private static final int RADIOACTIVE = 0xFFD2C35A;
    private static final int RADIOACTIVE_BRIGHT = 0xFFFFE68A;
    private static final int PANEL = 0xC20A1211;
    private static final int PANEL_EDGE = 0xA17A7847;
    private static final int TRACK = 0xB3262C25;

    private final Minecraft minecraft;
    private final ReloadInstance reload;
    private final Consumer<Optional<Throwable>> onFinish;
    private final DisplayWindow displayWindow;
    private final net.minecraft.client.gui.Font font;
    private float currentProgress;
    private long fadeOutStart = -1L;
    private boolean finishCallbackSent;

    public StalkerLoadingOverlay(Minecraft minecraft, ReloadInstance reload,
                                 Consumer<Optional<Throwable>> onFinish,
                                 DisplayWindow displayWindow) {
        super(minecraft, reload, onFinish, false);
        this.minecraft = minecraft;
        this.reload = reload;
        this.onFinish = onFinish;
        this.displayWindow = displayWindow;
        this.font = minecraft.font;
    }

    /** Entry point used by Forge's early display provider. */
    public static Supplier<LoadingOverlay> newInstance(Supplier<Minecraft> minecraft,
                                                        Supplier<ReloadInstance> reload,
                                                        Consumer<Optional<Throwable>> onFinish,
                                                        DisplayWindow displayWindow) {
        return () -> new StalkerLoadingOverlay(minecraft.get(), reload.get(), onFinish, displayWindow);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        long now = Util.getMillis();
        float fadeOut = fadeOutStart == -1L ? -1.0F : (now - fadeOutStart) / 1000.0F;
        float alpha = fadeOut < 0.0F ? 1.0F : 1.0F - Mth.clamp(fadeOut, 0.0F, 1.0F);

        if (fadeOut >= 1.0F && minecraft.screen != null) {
            minecraft.screen.render(graphics, mouseX, mouseY, partialTick);
        }

        drawBackground(graphics, alpha);
        graphics.pose().pushPose();
        float layoutScale = Math.min(graphics.guiWidth() / (float) DESIGN_WIDTH,
                graphics.guiHeight() / (float) DESIGN_HEIGHT);
        float originX = (graphics.guiWidth() - DESIGN_WIDTH * layoutScale) * 0.5F;
        float originY = (graphics.guiHeight() - DESIGN_HEIGHT * layoutScale) * 0.5F;
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        drawInterface(graphics, now, alpha);
        graphics.pose().popPose();
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);

        if (fadeOut >= 2.0F) {
            minecraft.setOverlay(null);
            displayWindow.close();
        }

        currentProgress = Mth.clamp(currentProgress * 0.92F
                + reload.getActualProgress() * 0.08F, 0.0F, 1.0F);
        if (fadeOutStart == -1L && reload.isDone()) {
            fadeOutStart = now;
            try {
                reload.checkExceptions();
                onFinish.accept(Optional.empty());
            } catch (Throwable throwable) {
                onFinish.accept(Optional.of(throwable));
            }
            finishCallbackSent = true;
            if (minecraft.screen != null) {
                minecraft.screen.init(minecraft, graphics.guiWidth(), graphics.guiHeight());
            }
        }
    }

    private void drawBackground(GuiGraphics graphics, float alpha) {
        graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), withAlpha(0xFF060B0B, alpha));
        float scale = Math.max(graphics.guiWidth() / (float) BACKGROUND_WIDTH,
                graphics.guiHeight() / (float) BACKGROUND_HEIGHT);
        int scaledWidth = Math.round(BACKGROUND_WIDTH * scale);
        int scaledHeight = Math.round(BACKGROUND_HEIGHT * scale);
        graphics.setColor(1.0F, 1.0F, 1.0F, alpha);
        graphics.blit(BACKGROUND, (graphics.guiWidth() - scaledWidth) / 2,
                (graphics.guiHeight() - scaledHeight) / 2, 0, 0, 0,
                BACKGROUND_WIDTH, BACKGROUND_HEIGHT, BACKGROUND_WIDTH, BACKGROUND_HEIGHT);
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), withAlpha(0xA607100F, alpha));
        graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), withAlpha(0x301B2A22, alpha));
    }

    private void drawInterface(GuiGraphics graphics, long now, float alpha) {
        int panelLeft = 362;
        int panelTop = 106;
        int panelRight = 918;
        int panelBottom = 614;
        int colorPanel = withAlpha(PANEL, alpha);
        int colorEdge = withAlpha(PANEL_EDGE, alpha);
        int colorText = withAlpha(TEXT, alpha);
        int colorMuted = withAlpha(MUTED, alpha);
        int colorDim = withAlpha(DIM, alpha);

        graphics.fill(panelLeft - 2, panelTop - 2, panelRight + 2, panelBottom + 2, colorEdge);
        graphics.fill(panelLeft, panelTop, panelRight, panelBottom, colorPanel);
        graphics.fill(panelLeft + 20, panelTop + 20, panelRight - 20, panelTop + 21,
                withAlpha(0x826C7042, alpha));
        graphics.fill(panelLeft + 20, panelBottom - 21, panelRight - 20, panelBottom - 20,
                withAlpha(0x4B6C7042, alpha));

        drawText(graphics, "PROJECT Y // THE ZONE", 48, 40, colorText, 14);
        drawText(graphics, "EARLY BOOT SEQUENCE", 49, 64, withAlpha(RADIOACTIVE, alpha), 9);
        drawText(graphics, "BUILD 1.20.1  //  FML 47", 48, 682, colorDim, 8);
        drawText(graphics, "KEEP YOUR FILTERS CLOSED", 1016, 682, colorDim, 8);

        drawTextCentered(graphics, "ВХОД В ЗОНУ", panelLeft, panelRight, panelTop + 31,
                colorText, 18);
        drawTextCentered(graphics, "СИНХРОНИЗАЦИЯ СНАРЯЖЕНИЯ И АНОМАЛИЙ", panelLeft, panelRight,
                panelTop + 61, colorMuted, 8);

        drawRadiationSpinner(graphics, 640, 310, (now % 1800L) / 1800.0F * 360.0F, alpha);
        drawTextCentered(graphics, finishCallbackSent ? "ЗОНА ДОСТУПНА" : "ПОДГОТОВКА К ВЫХОДУ",
                panelLeft, panelRight, 411, colorMuted, 10);

        int barLeft = 438;
        int barTop = 478;
        int barRight = 842;
        int barBottom = 490;
        graphics.fill(barLeft, barTop, barRight, barBottom, withAlpha(TRACK, alpha));
        graphics.fill(barLeft + 2, barTop + 2,
                barLeft + 2 + Math.round((barRight - barLeft - 4) * currentProgress),
                barBottom - 2, withAlpha(RADIOACTIVE, alpha));
        graphics.fill(barLeft, barTop - 3, barLeft + 44, barTop - 1, withAlpha(RADIOACTIVE, alpha));
        graphics.fill(barRight - 44, barBottom + 1, barRight, barBottom + 3, withAlpha(0x526C7042, alpha));

        int percent = Math.round(currentProgress * 100.0F);
        drawText(graphics, String.format("%02d%%", percent), barRight + 17, barTop - 1, colorText, 10);
        drawText(graphics, "ЗАГРУЗКА РЕСУРСОВ", barLeft, barBottom + 25, colorDim, 8);
        drawText(graphics, "NO SIGNAL // NO SAFE ROUTE", 452, 571,
                withAlpha(0x857C805B, alpha), 8);
    }

    private void drawRadiationSpinner(GuiGraphics graphics, int centerX, int centerY,
                                      float angle, float alpha) {
        int glow = withAlpha(0x303B3D20, alpha);
        int color = withAlpha(RADIOACTIVE, alpha);
        int bright = withAlpha(RADIOACTIVE_BRIGHT, alpha);

        fillOctagon(graphics, centerX, centerY, 75, glow);
        graphics.pose().pushPose();
        graphics.pose().translate(centerX, centerY, 0.0F);
        graphics.pose().mulPose(Axis.ZP.rotationDegrees(angle));
        for (int index = 0; index < 3; index++) {
            graphics.pose().pushPose();
            graphics.pose().mulPose(Axis.ZP.rotationDegrees(index * 120.0F));
            graphics.fill(-9, -59, 9, -22, color);
            graphics.fill(-17, -61, 17, -53, bright);
            graphics.pose().popPose();
        }
        graphics.fill(-18, -18, 18, 18, bright);
        graphics.fill(-9, -9, 9, 9, withAlpha(0xFF34351F, alpha));
        graphics.pose().popPose();

        fillOctagonOutline(graphics, centerX, centerY, 70, 3, withAlpha(0xC4D2C35A, alpha));
        drawTextCentered(graphics, "☢", centerX - 30, centerX + 30, centerY + 82,
                withAlpha(0xBFD2C35A, alpha), 9);
    }

    private static void fillOctagon(GuiGraphics graphics, int centerX, int centerY,
                                    int radius, int color) {
        int cut = radius / 3;
        graphics.fill(centerX - radius + cut, centerY - radius,
                centerX + radius - cut, centerY + radius, color);
        graphics.fill(centerX - radius, centerY - radius + cut,
                centerX + radius, centerY + radius - cut, color);
    }

    private static void fillOctagonOutline(GuiGraphics graphics, int centerX, int centerY,
                                           int radius, int thickness, int color) {
        int cut = radius / 3;
        graphics.fill(centerX - radius + cut, centerY - radius,
                centerX + radius - cut, centerY - radius + thickness, color);
        graphics.fill(centerX - radius + cut, centerY + radius - thickness,
                centerX + radius - cut, centerY + radius, color);
        graphics.fill(centerX - radius, centerY - radius + cut,
                centerX - radius + thickness, centerY + radius - cut, color);
        graphics.fill(centerX + radius - thickness, centerY - radius + cut,
                centerX + radius, centerY + radius - cut, color);
    }

    private void drawText(GuiGraphics graphics, String text, int x, int y, int color, int size) {
        graphics.pose().pushPose();
        float scale = size / 9.0F;
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, Component.literal(text), Math.round(x / scale),
                Math.round(y / scale), color, true);
        graphics.pose().popPose();
    }

    private void drawTextCentered(GuiGraphics graphics, String text, int left, int right,
                                  int y, int color, int size) {
        int textWidth = Math.round(font.width(text) * (size / 9.0F));
        drawText(graphics, text, left + (right - left - textWidth) / 2, y, color, size);
    }

    private static int withAlpha(int color, float alpha) {
        int baseAlpha = (color >>> 24) & 0xFF;
        int resultAlpha = Math.round(baseAlpha * Mth.clamp(alpha, 0.0F, 1.0F));
        return (resultAlpha << 24) | (color & 0x00FFFFFF);
    }
}
