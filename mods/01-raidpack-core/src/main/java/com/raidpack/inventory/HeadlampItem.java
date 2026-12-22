package com.raidpack.inventory;

import net.minecraft.world.item.ItemStack;

/** Contract for wearable headlamps accepted by the head device equipment slot. */
public interface HeadlampItem {
    HeadlampProfile headlampProfile(ItemStack stack);
}
