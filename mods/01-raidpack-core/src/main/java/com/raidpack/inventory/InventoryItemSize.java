package com.raidpack.inventory;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;

/**
 * Resolves the footprint used by the visual backpack grid.
 *
 * <p>The combined backpack inventory owns the actual stack. The footprint is
 * used by placement and server-side admission checks.
 * TaCZ pistols stay 1×1; other guns use a 3×2 landscape footprint (three cells
 * long, two tall) so the 3D model fits the card without spilling into
 * neighbours.</p>
 */
public record InventoryItemSize(int width, int height) {
    public InventoryItemSize {
        width = clamp(width);
        height = clamp(height);
    }

    public static InventoryItemSize resolve(ItemStack stack) {
        if (stack.isEmpty()) {
            return new InventoryItemSize(1, 1);
        }

        CompoundTag tag = stack.getTag();
        if (tag != null) {
            int customWidth = tag.getInt("project_y_size_w");
            int customHeight = tag.getInt("project_y_size_h");
            if (customWidth > 0 || customHeight > 0) {
                return new InventoryItemSize(customWidth > 0 ? customWidth : 1,
                        customHeight > 0 ? customHeight : 1);
            }
        }

        if (stack.getItem() instanceof com.raidpack.content.TradeLootContent.LootItem loot
                && loot.isBulky()) {
            return new InventoryItemSize(2, 2);
        }
        if (stack.getItem() instanceof com.raidpack.content.ModificationKitContent.SmallKitItem) {
            return new InventoryItemSize(2, 1);
        }
        if (stack.getItem() instanceof com.raidpack.content.ModificationKitContent.KitItem
                || stack.getItem() instanceof ArmorItem
                || stack.getItem() instanceof com.raidpack.ai.events.AnomalousContainerItem
                || stack.getItem() instanceof com.raidpack.content.artefact.ArtefactContainerItem) {
            return new InventoryItemSize(2, 2);
        }
        if (stack.getItem() instanceof IGun) {
            return isPistol(stack) ? new InventoryItemSize(1, 1) : new InventoryItemSize(3, 2);
        }
        if (stack.isDamageableItem()) {
            return new InventoryItemSize(2, 1);
        }
        if (stack.getItem() instanceof BlockItem && stack.getMaxStackSize() <= 16) {
            return new InventoryItemSize(2, 2);
        }
        return new InventoryItemSize(1, 1);
    }

    public static boolean isPistol(ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null) {
            return false;
        }
        try {
            return TimelessAPI.getCommonGunIndex(gun.getGunId(stack))
                    .map(index -> "pistol".equalsIgnoreCase(index.getType()))
                    .orElse(false);
        } catch (LinkageError | RuntimeException ignored) {
            return false;
        }
    }

    private static int clamp(int value) {
        return Math.max(1, Math.min(4, value));
    }
}
