package com.example.examplemod.inventory;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import com.tacz.guns.api.item.IGun;

/**
 * Resolves the footprint used by the visual backpack grid.
 *
 * The vanilla inventory still owns the actual stack. The footprint is only
 * presentation metadata until the dedicated extraction inventory is added.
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

        // Armor carried in the backpack and compact weapons get a larger
        // footprint, while ordinary loot keeps the default 1x1 cell.
        if (stack.getItem() instanceof ArmorItem) {
            return new InventoryItemSize(2, 2);
        }
        if (stack.getItem() instanceof IGun) {
            // Guns use a compact 2x2 footprint in the backpack.
            return new InventoryItemSize(2, 2);
        }
        if (stack.isDamageableItem()) {
            return new InventoryItemSize(2, 1);
        }
        if (stack.getItem() instanceof BlockItem && stack.getMaxStackSize() <= 16) {
            return new InventoryItemSize(2, 2);
        }
        return new InventoryItemSize(1, 1);
    }

    private static int clamp(int value) {
        return Math.max(1, Math.min(4, value));
    }
}
