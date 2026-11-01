package com.example.examplemod.client;

import com.example.examplemod.pda.RatingProgression;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

/** Original full-color field insignia, selected from the synchronized player rank. */
final class PdaRankIcons {
    private static final int SOURCE_SIZE = 1254;
    private static final Map<RatingProgression.Rank, ResourceLocation> TEXTURES =
            new EnumMap<>(RatingProgression.Rank.class);

    static {
        for (RatingProgression.Rank rank : RatingProgression.Rank.values()) {
            TEXTURES.put(rank, new ResourceLocation("examplemod", "textures/gui/pda/ranks/"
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
}
