package com.example.examplemod.inventory;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Plans a complete pickup without changing slots or accepting partial contents. */
public final class BackpackInsertion {
    private final List<ItemStack> result;

    private BackpackInsertion(List<ItemStack> result) { this.result = result; }

    public static BackpackInsertion prepare(Player player, List<ItemStack> incoming) {
        var layout = ProjectYInventoryLayout.loadFor(player);
        var inventory = ProjectYBackpackInventory.of(player);
        List<ItemStack> current = new ArrayList<>();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) current.add(inventory.getItem(slot));
        return prepare(current, player.getInventory().selected, layout, incoming);
    }

    /** Plan a refit against the post-consumption inventory, returning old parts/ammo atomically. */
    public static BackpackInsertion prepareRefit(Player player, int consumedSlot, ItemStack gun,
                                                 List<ItemStack> returned) {
        return prepareRefit(player, consumedSlot, player.getInventory().selected, gun, returned);
    }

    /** targetSlot -1 keeps all backpack weapons in place (the edited gun is in dedicated equipment). */
    public static BackpackInsertion prepareRefit(Player player, int consumedSlot, int targetSlot, ItemStack gun,
                                                 List<ItemStack> returned) {
        var inventory = ProjectYBackpackInventory.of(player);
        List<ItemStack> current = new ArrayList<>();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) current.add(inventory.getItem(slot).copy());
        return prepareRefit(current, player.getInventory().selected, ProjectYInventoryLayout.loadFor(player), consumedSlot, targetSlot, gun, returned);
    }

    static BackpackInsertion prepareRefit(List<ItemStack> source, int hand,
                                          Map<Integer, ProjectYInventoryLayout.Placement> layout, int consumedSlot,
                                          ItemStack gun, List<ItemStack> returned) {
        return prepareRefit(source, hand, layout, consumedSlot, hand, gun, returned);
    }

    static BackpackInsertion prepareRefit(List<ItemStack> source, int hand,
                                          Map<Integer, ProjectYInventoryLayout.Placement> layout, int consumedSlot,
                                          int targetSlot, ItemStack gun, List<ItemStack> returned) {
        List<ItemStack> current = source.stream().map(ItemStack::copy).collect(java.util.stream.Collectors.toList());
        if (consumedSlot >= 0) {
            if (consumedSlot >= current.size() || current.get(consumedSlot).isEmpty()) return null;
            RaidLootTracker.split(current.get(consumedSlot), 1);
        }
        if (targetSlot >= current.size() || targetSlot < -1 || consumedSlot >= 0 && consumedSlot == targetSlot) return null;
        if (targetSlot >= 0) current.set(targetSlot, gun.copy());
        return prepare(current, hand, layout, returned);
    }

    static BackpackInsertion prepare(List<ItemStack> current, int hand,
                                      Map<Integer, ProjectYInventoryLayout.Placement> layout,
                                      List<ItemStack> incoming) {
        List<ItemStack> planned = current.stream().map(ItemStack::copy).collect(java.util.stream.Collectors.toList());
        for (ItemStack source : incoming) {
            ItemStack remainder = source.copy();
            for (int step = 0; step < planned.size() && !remainder.isEmpty(); step++) {
                int slot = (step + 9) % planned.size();
                ItemStack existing = planned.get(slot);
                if (slot == hand || existing.isEmpty() || !RaidLootTracker.compatible(existing, remainder)) continue;
                int transfer = Math.min(remainder.getCount(), existing.getMaxStackSize() - existing.getCount());
                if (transfer > 0) {
                    RaidLootTracker.mergeInto(existing, remainder, transfer);
                    existing.grow(transfer);
                    remainder.shrink(transfer);
                }
            }
            for (int step = 0; step < planned.size() && !remainder.isEmpty(); step++) {
                int slot = (step + 9) % planned.size();
                if (slot == hand || !planned.get(slot).isEmpty()) continue;
                List<Integer> order = new ArrayList<>();
                Map<Integer, InventoryItemSize> sizes = new HashMap<>();
                for (int occupied = 0; occupied < planned.size(); occupied++) {
                    if (occupied != hand && !planned.get(occupied).isEmpty()) {
                        order.add(occupied);
                        sizes.put(occupied, InventoryItemSize.resolve(planned.get(occupied)));
                    }
                }
                if (!ProjectYInventoryLayout.hasSpace(order, sizes, layout, InventoryItemSize.resolve(remainder))) continue;
                planned.set(slot, RaidLootTracker.split(remainder,
                        Math.min(remainder.getCount(), remainder.getMaxStackSize())));
            }
            if (!remainder.isEmpty()) return null;
        }
        return new BackpackInsertion(planned);
    }

    /** Commit immediately on the same server thread, after the checked world removal succeeds. */
    public void commit(Player player) {
        var inventory = ProjectYBackpackInventory.of(player);
        for (int slot = 0; slot < result.size(); slot++) {
            if (!ItemStack.matches(inventory.getItem(slot), result.get(slot))) {
                inventory.setItem(slot, result.get(slot));
            }
        }
        inventory.setChanged();
        ProjectYInventoryLayout.loadFor(player);
        player.inventoryMenu.broadcastChanges();
    }

    List<ItemStack> result() { return result; }
}
