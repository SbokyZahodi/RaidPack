package com.raidpack.client;

import com.raidpack.ExampleMod;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

import java.util.EnumMap;
import java.util.Map;

/**
 * Monochrome tactical pictograms for the inventory and fence screens.
 *
 * <p>Shares the exact flat-white silhouette language of {@link TraderCategoryIcons}
 * (reusing the trader armor and medkit glyphs for the gear tab and medical filter).
 * Inventory-specific glyphs live under {@code textures/gui/inventory/icons/} and
 * are rebuilt by {@code _dev/assets-source/ui/inventory/build-inventory-icons.py}.</p>
 */
final class InventoryUiIcons {
    enum Icon {
        GEAR,
        STATS,
        ALL,
        AMMO,
        MEDICAL,
        CRATE,
        SORT,
        BACKPACK,
        SAFE,
        CLAWS
    }

    private static final int SOURCE_SIZE = 128;
    private static final Map<Icon, ResourceLocation> TEXTURES = new EnumMap<>(Icon.class);

    static {
        TEXTURES.put(Icon.GEAR, new ResourceLocation(ExampleMod.MODID, "textures/gui/trader/armor.png"));
        TEXTURES.put(Icon.STATS, icon("stats"));
        TEXTURES.put(Icon.ALL, icon("all"));
        TEXTURES.put(Icon.AMMO, icon("ammo"));
        TEXTURES.put(Icon.MEDICAL, new ResourceLocation(ExampleMod.MODID, "textures/gui/trader/consumables.png"));
        TEXTURES.put(Icon.CRATE, icon("crate"));
        TEXTURES.put(Icon.SORT, icon("sort"));
        TEXTURES.put(Icon.BACKPACK, icon("backpack"));
        TEXTURES.put(Icon.SAFE, icon("safe"));
        TEXTURES.put(Icon.CLAWS, icon("claws"));
    }

    private InventoryUiIcons() { }

    private static ResourceLocation icon(String name) {
        return new ResourceLocation(ExampleMod.MODID, "textures/gui/inventory/icons/" + name + ".png");
    }

    static void draw(GuiGraphics graphics, Icon icon, int x, int y, int size, int argb) {
        ResourceLocation texture = TEXTURES.get(icon);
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
}
