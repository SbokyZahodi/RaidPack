package com.raidpack.inventory;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** Owned inventory items that can open a container without being equipped. */
public interface InventoryOpenableItem {
    enum Result {
        OPENED, HIDEOUT_REQUIRED, EMPTY, UNAVAILABLE, BACKPACK_FULL;

        public String translationKey() {
            return "ui.raidpack.inventory.open." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    Result openFromInventory(ServerPlayer player, ItemStack stack);
}
