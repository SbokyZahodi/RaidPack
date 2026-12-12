package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.achievement.AchievementCatalog;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;

/**
 * Duotone outline achievement icons exported as white RGBA masks (128x128)
 * under {@code textures/gui/pda/achievements/<id>.png}. Tinted dynamically so
 * unlocked cards read warm amber and locked cards stay muted graphite.
 */
final class AchievementIcons {
    private static final int SOURCE_SIZE = 128;
    private static final Map<String, ResourceLocation> TEXTURES = new HashMap<>();

    static {
        for (AchievementCatalog.Definition def : AchievementCatalog.all()) {
            TEXTURES.put(def.id(), new ResourceLocation(ExampleMod.MODID,
                    "textures/gui/pda/achievements/" + def.id() + ".png"));
        }
    }

    private AchievementIcons() {}

    static ResourceLocation texture(String achievementId) {
        return achievementId == null ? null : TEXTURES.get(achievementId);
    }

    static void drawTinted(GuiGraphics graphics, String achievementId, int x, int y,
                           int size, int argbColor, float alphaMultiplier) {
        ResourceLocation tex = texture(achievementId);
        if (tex == null || size <= 0 || alphaMultiplier <= 0.01F) return;
        float a = (((argbColor >>> 24) & 0xFF) / 255.0F) * Math.max(0.0F, Math.min(1.0F, alphaMultiplier));
        float r = ((argbColor >>> 16) & 0xFF) / 255.0F;
        float g = ((argbColor >>> 8) & 0xFF) / 255.0F;
        float b = (argbColor & 0xFF) / 255.0F;
        SmoothGuiTextures.drawTinted(graphics, tex, r, g, b, a, () ->
                graphics.blit(tex, x, y, size, size, 0.0F, 0.0F,
                        SOURCE_SIZE, SOURCE_SIZE, SOURCE_SIZE, SOURCE_SIZE));
    }
}
