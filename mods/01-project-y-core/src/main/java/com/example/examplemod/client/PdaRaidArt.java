package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.world.RaidTier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** Decorative terrain plates from the approved raid-card concept, without baked-in UI text. */
final class PdaRaidArt {
    private static final int WIDTH = 1024;
    private static final int HEIGHT = 394;
    private static final int RADIUS = 6;
    private static final ResourceLocation SOUTH = texture("south");
    private static final ResourceLocation MIDDLE = texture("middle");

    private PdaRaidArt() { }

    private static ResourceLocation texture(String name) {
        return new ResourceLocation(ExampleMod.MODID, "textures/gui/pda/raid_" + name + ".png");
    }

    static void draw(GuiGraphics graphics, RaidTier tier, int left, int top, int right, int bottom) {
        ResourceLocation texture = switch (tier) {
            case SOUTH -> SOUTH;
            case MIDDLE -> MIDDLE;
        };
        SmoothGuiTextures.draw(graphics, texture, 1.0F, () -> {
            // Clip only the upper corners: the lower edge meets the card's text section.
            for (int row = 0; row < RADIUS; row++) {
                double dy = RADIUS - row - .5;
                int inset = (int) Math.ceil(RADIUS - Math.sqrt(RADIUS * RADIUS - dy * dy));
                patch(graphics, texture, left, top, right, bottom,
                        left + inset, top + row, right - inset, top + row + 1);
            }
            patch(graphics, texture, left, top, right, bottom, left, top + RADIUS, right, bottom);
        });
    }

    private static void patch(GuiGraphics graphics, ResourceLocation texture,
                              int left, int top, int right, int bottom,
                              int clipLeft, int clipTop, int clipRight, int clipBottom) {
        float scaleX = WIDTH / (float) (right - left);
        float scaleY = HEIGHT / (float) (bottom - top);
        int u = Math.round((clipLeft - left) * scaleX);
        int v = Math.round((clipTop - top) * scaleY);
        int uEnd = Math.round((clipRight - left) * scaleX);
        int vEnd = Math.round((clipBottom - top) * scaleY);
        graphics.blit(texture, clipLeft, clipTop, clipRight - clipLeft, clipBottom - clipTop,
                (float) u, (float) v, uEnd - u, vEnd - v, WIDTH, HEIGHT);
    }
}
