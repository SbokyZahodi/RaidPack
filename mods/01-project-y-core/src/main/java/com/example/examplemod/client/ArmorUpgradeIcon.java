package com.example.examplemod.client;

import com.example.examplemod.armor.ArmorModifications;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * STALKER-style "this suit is upgraded" mark.
 *
 * <p>One white double-chevron texture is tinted per call site, so the hover
 * card, the inventory armor card and the workshop list all show the same mark.
 * The glyph lives in {@code textures/gui/upgrade/upgrade.png} and is rebuilt by
 * {@code _dev/assets-source/ui/upgrade/generate-upgrade-icon.py}.</p>
 */
public final class ArmorUpgradeIcon {
    public static final ResourceLocation TEXTURE =
            new ResourceLocation("examplemod", "textures/gui/upgrade/upgrade.png");
    /** Bookkeeping size of the source PNG; every blit scales from it. */
    public static final int SOURCE_SIZE = 64;
    /** Suit upgrade mark: the same amber the workshop and hover rows use. */
    public static final int COLOR = GlassTheme.ACCENT;
    /** Soft silhouette under the glyph so it reads on bright item icons. */
    private static final int SHADOW = 0x90000000;

    private ArmorUpgradeIcon() {
    }

    /** True when the stack carries a fitted suit module. */
    public static boolean hasModule(ItemStack stack) {
        return stack != null && !stack.isEmpty() && (com.example.examplemod.armor.ArmorProgression.state(stack).count() > 0
                || !ArmorModifications.module(stack).isEmpty());
    }

    /** Blits the glyph into an exact square, tinted by {@code argb}. */
    public static void draw(GuiGraphics graphics, int x, int y, int size, int argb) {
        if (graphics == null || size <= 0) {
            return;
        }
        float alpha = ((argb >>> 24) & 0xFF) / 255.0F;
        float red = ((argb >>> 16) & 0xFF) / 255.0F;
        float green = ((argb >>> 8) & 0xFF) / 255.0F;
        float blue = (argb & 0xFF) / 255.0F;
        // Flush Modern UI batches before this immediate blit: their render types
        // can clear blend state when the batch ends.
        graphics.flush();
        // GUI textures otherwise use nearest sampling, which breaks the
        // antialiased silhouette at small or fractional GUI scales.
        Minecraft.getInstance().getTextureManager().getTexture(TEXTURE).setFilter(true, false);
        graphics.setColor(red, green, blue, alpha);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        try {
            graphics.blit(TEXTURE, x, y, size, size,
                    0.0F, 0.0F, SOURCE_SIZE, SOURCE_SIZE, SOURCE_SIZE, SOURCE_SIZE);
        } finally {
            RenderSystem.disableBlend();
            graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    /** Small corner badge; {@code right}/{@code top} are its top-right anchor. */
    public static void drawBadge(GuiGraphics graphics, int right, int top, int size) {
        if (graphics == null || size <= 0) {
            return;
        }
        int shadow = size >= 12 ? 1 : 0;
        draw(graphics, right - size + shadow, top + shadow, size, SHADOW);
        draw(graphics, right - size, top, size, COLOR);
    }
}
