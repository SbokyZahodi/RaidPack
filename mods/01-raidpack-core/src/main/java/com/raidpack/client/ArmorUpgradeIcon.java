package com.raidpack.client;

import com.raidpack.armor.ArmorModifications;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Modification mark for upgraded suits and unique weapons.
 *
 * <p>One white gear texture is tinted per call site, so the hover card, the
 * inventory armor/weapon cards and the workshop list all show the same mark.
 * The glyph lives in {@code textures/gui/upgrade/upgrade.png} and is rebuilt by
 * {@code _dev/assets-source/ui/upgrade/generate-upgrade-icon.py}.</p>
 */
public final class ArmorUpgradeIcon {
    public static final ResourceLocation TEXTURE =
            new ResourceLocation("raidpack", "textures/gui/upgrade/upgrade.png");
    /** Bookkeeping size of the source PNG; every blit scales from it. */
    public static final int SOURCE_SIZE = 64;
    /** Modification mark: muted sand matching the matte inventory theme. */
    public static final int COLOR = FieldInventoryTheme.ACCENT;
    /** Soft silhouette under the glyph so it reads on bright item icons. */
    private static final int SHADOW = 0x90000000;

    private ArmorUpgradeIcon() {
    }

    /** True when the stack carries a fitted suit module. */
    public static boolean hasModule(ItemStack stack) {
        return stack != null && !stack.isEmpty() && (com.raidpack.armor.ArmorProgression.state(stack).count() > 0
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
        drawBadge(graphics, right, top, size, 1.0F);
    }

    /** Corner badge faded by {@code alpha} for animated cards. */
    public static void drawBadge(GuiGraphics graphics, int right, int top, int size, float alpha) {
        if (graphics == null || size <= 0 || alpha <= 0.01F) {
            return;
        }
        int shadow = size >= 12 ? 1 : 0;
        draw(graphics, right - size + shadow, top + shadow, size, GlassTheme.withAlpha(SHADOW, alpha));
        draw(graphics, right - size, top, size, GlassTheme.withAlpha(COLOR, alpha));
    }

    /**
     * Corner badge for an item cell (backpack, loot, carried stack, trader
     * stock). Shares the contract star's sizing and top-right anchor; when a
     * stack needs both marks, the chevron shifts one badge left of the star
     * instead of covering it.
     */
    public static void drawCellBadge(GuiGraphics graphics, ItemStack stack,
                                     int left, int top, int right, int bottom) {
        if (graphics == null || !hasModule(stack)) {
            return;
        }
        int cell = Math.max(1, Math.min(right - left, bottom - top));
        int size = Math.max(9, Math.min(13, cell / 4));
        int rightAnchor = right - 4;
        if (ContractItemMarker.needed(stack)) {
            int starSize = Math.max(9, Math.min(13, cell / 4));
            rightAnchor -= starSize + 2;
        }
        drawBadge(graphics, rightAnchor, top + 4, size);
    }

    /** True when the stack is a fixed unique weapon with locked attachments. */
    public static boolean isUniqueWeapon(ItemStack stack) {
        return stack != null && !stack.isEmpty()
                && com.raidpack.compat.tacz.UniqueWeapons.of(stack) != null;
    }

    /**
     * Unique-weapon corner badge, placed left of any contract star. The
     * {@code (right, top)} overload suits open card areas such as the hover
     * card's weapon band, where a full cell rectangle is unavailable.
     */
    public static void drawUniqueBadge(GuiGraphics graphics, ItemStack stack, int right, int top, int size) {
        drawUniqueBadge(graphics, stack, right, top, size, 1.0F);
    }

    public static void drawUniqueBadge(GuiGraphics graphics, ItemStack stack, int right, int top, int size, float alpha) {
        if (graphics == null || !isUniqueWeapon(stack)) {
            return;
        }
        drawBadge(graphics, right, top, size, alpha);
    }

    /** Cell badge for quick slots, weapon cards and backpack/loose guns. */
    public static void drawUniqueBadge(GuiGraphics graphics, ItemStack stack,
                                       int left, int top, int right, int bottom) {
        if (graphics == null || !isUniqueWeapon(stack)) {
            return;
        }
        int cell = Math.max(1, Math.min(right - left, bottom - top));
        int size = Math.max(9, Math.min(13, cell / 4));
        int rightAnchor = right - 4;
        if (ContractItemMarker.needed(stack)) {
            int starSize = Math.max(9, Math.min(13, cell / 4));
            rightAnchor -= starSize + 2;
        }
        drawBadge(graphics, rightAnchor, top + 4, size);
    }
}
