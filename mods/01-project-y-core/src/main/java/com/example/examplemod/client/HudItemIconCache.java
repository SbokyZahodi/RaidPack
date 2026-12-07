package com.example.examplemod.client;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Fast weapon-panel icon renderer for {@link StalkerHud}.
 *
 * <p>TaCZ's {@code ItemDisplayContext.GUI} path renders a single 16x16 quad
 * textured with {@code GunDisplayInstance#getSlotTexture()} inside
 * {@code ItemRenderer}, flushing global render buffers on every cell. Blitting
 * that texture directly avoids per-frame {@code SlotModel} / {@code endBatch}
 * overhead without relying on offscreen FBO captures; other items reuse
 * {@link InventoryItemIconCache} with live fallback.
 */
final class HudItemIconCache {
    private static boolean taczUnavailable;

    private HudItemIconCache() { }

    static void draw(GuiGraphics graphics, ItemStack stack, int x, int y) {
        ResourceLocation slotTexture = taczSlotTexture(stack);
        if (slotTexture != null) {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            graphics.blit(slotTexture, x, y, 16, 16, 0.0F, 0.0F, 16, 16, 16, 16);
            return;
        }
        if (InventoryItemIconCache.draw(graphics, stack, x + 8, y + 8, 1.0F)) {
            return;
        }
        graphics.renderItem(stack, x, y);
    }

    private static ResourceLocation taczSlotTexture(ItemStack stack) {
        if (taczUnavailable) {
            return null;
        }
        try {
            if (com.tacz.guns.api.item.IGun.getIGunOrNull(stack) == null) {
                return null;
            }
            return com.tacz.guns.api.TimelessAPI.getGunDisplay(stack)
                    .map(com.tacz.guns.client.resource.GunDisplayInstance::getSlotTexture)
                    .orElse(null);
        } catch (LinkageError ignored) {
            taczUnavailable = true;
            return null;
        } catch (RuntimeException ignored) {
            return null;
        }
    }
}