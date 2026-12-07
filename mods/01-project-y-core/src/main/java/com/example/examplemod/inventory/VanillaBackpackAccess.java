package com.example.examplemod.inventory;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.function.Predicate;

/** Bridges ordinary item grants, inventory returns and /clear to the backpack. */
public final class VanillaBackpackAccess {
    private VanillaBackpackAccess() {
    }

    public static boolean usesBackpack(Inventory inventory) {
        return inventory.player instanceof ServerPlayer;
    }

    public static boolean add(Inventory inventory, ItemStack stack) {
        int before = stack.getCount();
        if (stack.isEmpty()) {
            return false;
        }
        ItemStack remainder = ProjectYPickupRelay.addBackpackFirst(inventory, stack, false);
        if (remainder.getCount() == before) {
            return false;
        }
        if (!remainder.isEmpty()) {
            stack.setTag(remainder.getTag());
        }
        stack.setCount(remainder.getCount());
        return true;
    }

    public static void returnItem(Inventory inventory, ItemStack stack, boolean sendUpdate) {
        add(inventory, stack);
        if (!stack.isEmpty()) {
            inventory.player.drop(stack, false);
        }
        if (sendUpdate && inventory.player instanceof ServerPlayer player && player.connection != null) {
            BackpackExtraSync.syncPlayer(player);
        }
    }

    public static int clearOrCount(Inventory inventory, Predicate<ItemStack> matches, int limit, boolean countOnly) {
        // Force migration first so legacy stacks are counted and removed only once.
        var backpack = usesBackpack(inventory) ? ProjectYBackpackInventory.of(inventory.player) : null;
        int total = ContainerHelper.clearOrCountMatchingItems(inventory, matches, limit, countOnly);
        if (backpack == null) {
            return total;
        }
        for (int slot = 1; slot < backpack.getContainerSize() && (limit < 0 || countOnly || total < limit); slot++) {
            ItemStack stack = backpack.getItem(slot);
            if (!stack.isEmpty() && matches.test(stack)) {
                if (countOnly) {
                    total += stack.getCount();
                } else {
                    total += backpack.removeItem(slot, limit < 0 ? stack.getCount() : limit - total).getCount();
                }
            }
        }
        return total;
    }
}
