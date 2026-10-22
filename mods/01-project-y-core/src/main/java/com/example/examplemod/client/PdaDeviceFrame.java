package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** Eight textured slices keep the steel rails thin without stretching the corner screws. */
final class PdaDeviceFrame {
    private static final ResourceLocation TEXTURE = new ResourceLocation(
            ExampleMod.MODID, "textures/gui/pda_metal_bezel.png");
    private static final int TEXTURE_WIDTH = 1672;
    private static final int TEXTURE_HEIGHT = 940;
    private static final int SOURCE_CORNER = 128;
    private static final int CORNER = 32;

    private PdaDeviceFrame() {}

    static void draw(GuiGraphics graphics, int left, int top, int right, int bottom) {
        int[] x = {left, left + CORNER, right - CORNER, right};
        int[] y = {top, top + CORNER, bottom - CORNER, bottom};
        int[] u = {0, SOURCE_CORNER, TEXTURE_WIDTH - SOURCE_CORNER, TEXTURE_WIDTH};
        int[] v = {0, SOURCE_CORNER, TEXTURE_HEIGHT - SOURCE_CORNER, TEXTURE_HEIGHT};
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1, 1, 1, 1);
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                // The center is the live Modern UI display, never a baked screenshot.
                if (row == 1 && column == 1) {
                    continue;
                }
                graphics.blit(TEXTURE, x[column], y[row], x[column + 1] - x[column],
                        y[row + 1] - y[row], (float) u[column], (float) v[row],
                        u[column + 1] - u[column], v[row + 1] - v[row], TEXTURE_WIDTH, TEXTURE_HEIGHT);
            }
        }
        RenderSystem.disableBlend();
    }
}
