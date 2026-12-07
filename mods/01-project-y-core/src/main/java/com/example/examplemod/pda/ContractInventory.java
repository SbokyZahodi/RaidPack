package com.example.examplemod.pda;

import com.example.examplemod.inventory.ProjectYBackpackInventory;
import com.example.examplemod.inventory.ProjectYWeaponLoadout;
import com.example.examplemod.inventory.RaidLootTracker;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.Set;

/** Consumes only the requested item units, across the actual backpack and stored quick slots. */
final class ContractInventory {
    private ContractInventory() { }

    /** A family order accepts any member, so one hand-in may span several item ids. */
    static int take(ServerPlayer player, Set<String> itemIds, int maximum, int tier) {
        int taken = take(ProjectYBackpackInventory.of(player), itemIds, maximum, tier);
        taken += take(ProjectYWeaponLoadout.loadFor(player), itemIds, maximum - taken, tier);
        player.containerMenu.broadcastChanges();
        return taken;
    }

    static int take(Container inventory, String itemId, int maximum) {
        return take(inventory, Set.of(itemId), maximum);
    }

    static int take(Container inventory, Set<String> itemIds, int maximum) {
        return take(inventory, itemIds, maximum, 1);
    }

    static int take(Container inventory, Set<String> itemIds, int maximum, int tier) {
        if (itemIds == null || itemIds.isEmpty() || maximum <= 0) return 0;
        int taken = 0;
        for (int slot = 0; slot < inventory.getContainerSize() && taken < maximum; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty()) continue;
            String id = String.valueOf(ForgeRegistries.ITEMS.getKey(stack.getItem()));
            if (!itemIds.contains(id) || !ContractLoot.canSubmit(stack, tier)) continue;
            int amount = Math.min(maximum - taken, stack.getCount());
            RaidLootTracker.split(stack, amount);
            inventory.setItem(slot, stack.isEmpty() ? ItemStack.EMPTY : stack);
            taken += amount;
        }
        if (taken > 0) inventory.setChanged();
        return taken;
    }
}
