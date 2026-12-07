package com.example.examplemod.inventory;

import net.minecraft.world.item.ItemStack;

/** Contract for wearable night-vision devices accepted by the NVG equipment slot. */
public interface NvgItem {
    NvgProfile nvgProfile(ItemStack stack);
}
