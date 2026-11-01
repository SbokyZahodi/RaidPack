package com.example.examplemod.compat.tacz;

import com.example.examplemod.inventory.ProjectYBackpackInventory;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

/**
 * TaCZ scans only the player's vanilla item handler, which covers the main
 * inventory, armor and offhand. Project Y keeps fifteen extra backpack cells
 * outside that handler, so ammunition stored there looked absent to every
 * reload and fire check. The coremod routes TaCZ's item-handler lookups
 * through this bridge, which appends the extra cells for players without
 * changing the player capability seen by other mods.
 */
public final class TaczAmmoInventory {
    private TaczAmmoInventory() {
    }

    public static LazyOptional<IItemHandler> get(Entity entity) {
        LazyOptional<IItemHandler> vanilla =
                entity.getCapability(ForgeCapabilities.ITEM_HANDLER, null);
        if (!(entity instanceof Player player)) {
            return vanilla;
        }
        return vanilla.lazyMap(handler -> new BackpackHandler(player, handler));
    }

    private static final class BackpackHandler implements IItemHandler {
        private final IItemHandler vanilla;
        private final ProjectYBackpackInventory backpack;
        private final int vanillaSlots;

        private BackpackHandler(Player player, IItemHandler vanilla) {
            this.vanilla = vanilla;
            this.backpack = ProjectYBackpackInventory.of(player);
            this.vanillaSlots = vanilla.getSlots();
        }

        @Override
        public int getSlots() {
            return vanillaSlots + ProjectYBackpackInventory.EXTRA_SLOTS;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            if (slot < vanillaSlots) {
                return vanilla.getStackInSlot(slot);
            }
            return backpack.getItem(extraIndex(slot));
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (slot < vanillaSlots) {
                return vanilla.insertItem(slot, stack, simulate);
            }
            if (stack.isEmpty()) {
                return ItemStack.EMPTY;
            }
            int extraSlot = extraIndex(slot);
            ItemStack current = backpack.getItem(extraSlot);
            if (current.isEmpty()) {
                if (!simulate) {
                    backpack.setItem(extraSlot, stack.copy());
                    backpack.setChanged();
                }
                return ItemStack.EMPTY;
            }
            if (!ItemHandlerHelper.canItemStacksStack(current, stack)) {
                return stack;
            }
            int room = Math.min(stack.getMaxStackSize(), getSlotLimit(slot)) - current.getCount();
            if (room <= 0) {
                return stack;
            }
            int moved = Math.min(room, stack.getCount());
            if (!simulate) {
                current.grow(moved);
                backpack.setItem(extraSlot, current);
                backpack.setChanged();
            }
            ItemStack remainder = stack.copy();
            remainder.shrink(moved);
            return remainder;
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            if (slot < vanillaSlots) {
                return vanilla.extractItem(slot, amount, simulate);
            }
            if (amount <= 0) {
                return ItemStack.EMPTY;
            }
            int extraSlot = extraIndex(slot);
            ItemStack current = backpack.getItem(extraSlot);
            if (current.isEmpty()) {
                return ItemStack.EMPTY;
            }
            int taken = Math.min(amount, current.getCount());
            if (simulate) {
                return current.copyWithCount(taken);
            }
            return backpack.removeItem(extraSlot, taken);
        }

        @Override
        public int getSlotLimit(int slot) {
            if (slot < vanillaSlots) {
                return vanilla.getSlotLimit(slot);
            }
            return Integer.MAX_VALUE;
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return slot < vanillaSlots ? vanilla.isItemValid(slot, stack) : true;
        }

        private int extraIndex(int slot) {
            return ProjectYBackpackInventory.VANILLA_SLOTS + slot - vanillaSlots;
        }
    }
}
