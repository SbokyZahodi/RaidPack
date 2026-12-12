package com.raidpack.client;

import com.mojang.math.Axis;
import com.raidpack.ExampleMod;
import com.raidpack.trade.ProjectYTradeCatalog;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

import java.util.EnumMap;
import java.util.Map;

/**
 * Category pictograms for the merchant sidebar.
 *
 * <p>Each white 128x128 silhouette lives under {@code textures/gui/trader/}
 * and is rebuilt by {@code _dev/assets-source/ui/trader/build-category-icons.py}.
 * Rendering tints the texture cleanly for muted, hovered and selected states.</p>
 */
final class TraderCategoryIcons {
    private static final int SOURCE_SIZE = 128;
    private static final Map<ProjectYTradeCatalog.Category, ResourceLocation> TEXTURES =
            new EnumMap<>(ProjectYTradeCatalog.Category.class);

    static {
        TEXTURES.put(ProjectYTradeCatalog.Category.WEAPONS, texture("weapons"));
        TEXTURES.put(ProjectYTradeCatalog.Category.ARMOR, texture("armor"));
        TEXTURES.put(ProjectYTradeCatalog.Category.CONSUMABLES, texture("consumables"));
        TEXTURES.put(ProjectYTradeCatalog.Category.FURNITURE, texture("furniture"));
        TEXTURES.put(ProjectYTradeCatalog.Category.DEVICES, texture("devices"));
    }

    private TraderCategoryIcons() { }

    private static ResourceLocation texture(String name) {
        return new ResourceLocation(ExampleMod.MODID, "textures/gui/trader/" + name + ".png");
    }

    static void draw(GuiGraphics graphics, ProjectYTradeCatalog.Category category,
                     int x, int y, int size, int argb) {
        ResourceLocation texture = TEXTURES.get(category);
        if (graphics == null || texture == null || size <= 0) {
            return;
        }
        float alpha = ((argb >>> 24) & 0xFF) / 255.0F;
        float red = ((argb >>> 16) & 0xFF) / 255.0F;
        float green = ((argb >>> 8) & 0xFF) / 255.0F;
        float blue = (argb & 0xFF) / 255.0F;
        SmoothGuiTextures.drawTinted(graphics, texture, red, green, blue, alpha, () ->
                graphics.blit(texture, x, y, size, size,
                        0.0F, 0.0F, SOURCE_SIZE, SOURCE_SIZE, SOURCE_SIZE, SOURCE_SIZE));
    }

    static void drawClose(ExtendedGuiGraphics ui, float x, float y, float size, int color) {
        ui.pose().pushPose();
        ui.pose().translate(x, y, 0);
        ui.pose().scale(size / 24.0F, size / 24.0F, 1);
        ui.setColor(color);
        line(ui, 5, 5, 19, 19);
        line(ui, 19, 5, 5, 19);
        ui.pose().popPose();
    }

    private static void line(ExtendedGuiGraphics ui, float x1, float y1, float x2, float y2) {
        float length = (float) Math.hypot(x2 - x1, y2 - y1);
        ui.pose().pushPose();
        ui.pose().translate(x1, y1, 0);
        ui.pose().mulPose(Axis.ZP.rotation((float) Math.atan2(y2 - y1, x2 - x1)));
        ui.fillRoundRect(-0.75F, -0.75F, length + 0.75F, 0.75F, 0.75F);
        ui.pose().popPose();
    }
}
