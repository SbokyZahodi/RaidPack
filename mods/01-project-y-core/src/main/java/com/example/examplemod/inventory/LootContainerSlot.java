package com.example.examplemod.inventory;

import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Shared admission check for cursor placement, swaps, drag and shift-click. */
public final class LootContainerSlot extends Slot {
    private final int lootSlot;
    private final Consumer<ItemStack> onTaken;

    public LootContainerSlot(Container container, int slot) {
        this(container, slot, stack -> {});
    }

    LootContainerSlot(Container container, int slot, Consumer<ItemStack> onTaken) {
        super(container, slot, 0, 0);
        lootSlot = slot;
        this.onTaken = onTaken;
    }

    @Override
    public void onTake(Player player, ItemStack stack) {
        super.onTake(player, stack);
        if (!player.level().isClientSide && !stack.isEmpty()) onTaken.accept(stack);
    }

    @Override
    public boolean mayPlace(ItemStack incoming) {
        if (!container.canPlaceItem(lootSlot, incoming)) return false;
        if (incoming.isEmpty()) return true;
        ItemStack existing = getItem();
        // Increasing a compatible stack count needs no additional grid cells,
        // including when old loot is already over capacity. The raid mark is
        // ignored so looted and purchased items still share one cell.
        if (!existing.isEmpty() && RaidLootTracker.compatible(existing, incoming)) return true;
        List<InventoryItemSize> sizes = new ArrayList<>();
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            sizes.add(stack.isEmpty() ? null : InventoryItemSize.resolve(stack));
        }
        return LootGridLayout.canInsert(LootGridLayout.COLUMNS, sizes, lootSlot,
                InventoryItemSize.resolve(incoming));
    }
}
