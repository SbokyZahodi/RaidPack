package com.example.examplemod.compat.tacz;

import com.example.examplemod.inventory.ProjectYBackpackInventory;
import com.example.examplemod.inventory.RaidLootTracker;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.items.IItemHandler;

import java.util.Iterator;
import java.util.stream.IntStream;

/** Supplies the same backpack to TaCZ's inventory readers and item consumers. */
public final class TaczAmmoInventory {
    private TaczAmmoInventory() {
    }

    public static LazyOptional<IItemHandler> get(Entity entity) {
        if (entity instanceof Player player) {
            return LazyOptional.of(() -> new BackpackHandler(ProjectYBackpackInventory.of(player)));
        }
        return entity.getCapability(ForgeCapabilities.ITEM_HANDLER, null);
    }

    public static int slotCount(Inventory inventory) {
        return ProjectYBackpackInventory.SLOT_COUNT;
    }

    public static ItemStack backpackStack(Inventory inventory, int slot) {
        return slot == ProjectYBackpackInventory.HAND_SLOT
                ? ItemStack.EMPTY : ProjectYBackpackInventory.of(inventory.player).getItem(slot);
    }

    public static Iterator<ItemStack> backpackItems(Inventory inventory) {
        var backpack = ProjectYBackpackInventory.of(inventory.player);
        return IntStream.range(1, backpack.getContainerSize()).mapToObj(backpack::getItem).iterator();
    }

    public static void flushExtraction(int taken, IItemHandler handler) {
        if (taken > 0 && handler instanceof BackpackHandler backpackHandler) {
            backpackHandler.backpack.setChanged();
        }
    }

    private static final class BackpackHandler implements IItemHandler {
        private final ProjectYBackpackInventory backpack;

        private BackpackHandler(ProjectYBackpackInventory backpack) {
            this.backpack = backpack;
        }

        @Override
        public int getSlots() {
            return ProjectYBackpackInventory.SLOT_COUNT - 1;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return valid(slot) ? backpack.getItem(slot + 1) : ItemStack.EMPTY;
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            // TaCZ only needs this view for availability, extraction and in-place ammo box usage.
            return stack;
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            if (!valid(slot) || amount <= 0) {
                return ItemStack.EMPTY;
            }
            ItemStack current = getStackInSlot(slot);
            if (current.isEmpty()) {
                return ItemStack.EMPTY;
            }
            if (simulate) {
                return RaidLootTracker.split(current.copy(), amount);
            }
            return backpack.removeItem(slot + 1, amount);
        }

        @Override
        public int getSlotLimit(int slot) {
            return valid(slot) ? Integer.MAX_VALUE : 0;
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return false;
        }

        private boolean valid(int slot) {
            return slot >= 0 && slot < getSlots();
        }
    }
}
