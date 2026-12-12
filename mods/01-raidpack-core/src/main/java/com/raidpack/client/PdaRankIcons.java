package com.raidpack.client;

import com.raidpack.pda.RatingProgression;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

/** Tactical rank insignia, selected from the synchronized player rank. */
final class PdaRankIcons {
    private static final int SOURCE_SIZE = 256;
    private static final Map<RatingProgression.Rank, ResourceLocation> TEXTURES =
            new EnumMap<>(RatingProgression.Rank.class);

    static {
        for (RatingProgression.Rank rank : RatingProgression.Rank.values()) {
            TEXTURES.put(rank, new ResourceLocation("raidpack", "textures/gui/pda/ranks/"
                    + rank.name().toLowerCase(Locale.ROOT) + ".png"));
        }
    }

    private PdaRankIcons() {}

    static void draw(GuiGraphics graphics, RatingProgression.Rank rank, int x, int y, int size) {
        ResourceLocation texture = TEXTURES.get(rank);
        // Finish Modern UI batches before setting blend state for the transparent PNG.
        graphics.flush();
        Minecraft.getInstance().getTextureManager().getTexture(texture).setFilter(true, false);
        graphics.setColor(1, 1, 1, 1);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        try {
            graphics.blit(texture, x, y, size, size, 0, 0,
                    SOURCE_SIZE, SOURCE_SIZE, SOURCE_SIZE, SOURCE_SIZE);
        } finally {
            RenderSystem.disableBlend();
            graphics.setColor(1, 1, 1, 1);
        }
    }

    /** Mipmapped draw for small insignia (10–24px) where 256px source textures would otherwise shimmer. */
    static void drawSmooth(GuiGraphics graphics, RatingProgression.Rank rank, float x, float y, float size) {
        if (rank == null) return;
        ResourceLocation texture = TEXTURES.get(rank);
        int drawSize = Math.max(1, Math.round(size));
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(x, y, 0.0F);
            SmoothGuiTextures.draw(graphics, texture, 1.0F, () ->
                    graphics.blit(texture, 0, 0, drawSize, drawSize, 0, 0,
                            SOURCE_SIZE, SOURCE_SIZE, SOURCE_SIZE, SOURCE_SIZE));
        } finally {
            graphics.pose().popPose();
        }
    }
}
