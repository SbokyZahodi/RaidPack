package com.example.examplemod.hideout;

import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Withdrawal-only shipment. Both slot extraction and in-place menu mutations update the ledger. */
public final class ShipmentContents implements Container {
    private final List<ItemStack> items = new ArrayList<>(List.of(ItemStack.EMPTY, ItemStack.EMPTY));
    private final Consumer<List<ItemStack>> save;
    private final BooleanSupplier valid;
    public ShipmentContents(List<ItemStack> initial, Consumer<List<ItemStack>> save, BooleanSupplier valid) {
        if (initial.size() > HideoutRules.MAX_ORDER_ITEMS) throw new IllegalArgumentException("Shipment exceeds two entries");
        for (int i = 0; i < initial.size(); i++) items.set(i, initial.get(i).copy());
        this.save = save; this.valid = valid;
    }
    @Override public int getContainerSize() { return 2; }
    @Override public boolean isEmpty() { return items.stream().allMatch(ItemStack::isEmpty); }
    @Override public ItemStack getItem(int slot) { return items.get(slot); }
    @Override public ItemStack removeItem(int slot, int count) {
        if (!valid.getAsBoolean()) return ItemStack.EMPTY;
        ItemStack result = items.get(slot).split(count); setChanged(); return result;
    }
    @Override public ItemStack removeItemNoUpdate(int slot) {
        if (!valid.getAsBoolean()) return ItemStack.EMPTY;
        ItemStack result = items.set(slot, ItemStack.EMPTY); setChanged(); return result;
    }
    @Override public void setItem(int slot, ItemStack stack) { items.set(slot, stack); setChanged(); }
    @Override public boolean canPlaceItem(int slot, ItemStack stack) { return false; }
    @Override public void setChanged() {
        if (valid.getAsBoolean()) save.accept(items.stream().map(ItemStack::copy).toList());
    }
    @Override public boolean stillValid(Player player) { return valid.getAsBoolean(); }
    @Override public void clearContent() { items.replaceAll(ignored -> ItemStack.EMPTY); setChanged(); }
}
