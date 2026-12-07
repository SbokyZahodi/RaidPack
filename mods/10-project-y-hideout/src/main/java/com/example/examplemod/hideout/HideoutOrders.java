package com.example.examplemod.hideout;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Persisted shipment item serialization for paid orders. */
public final class HideoutOrders {
    private HideoutOrders() { }

    public static CompoundTag order(ServerPlayer player) { return HideoutService.state(player).getCompound("Order"); }

    public static boolean pending(ServerPlayer player) { return !order(player).isEmpty() && !remaining(order(player)).isEmpty(); }

    public static List<ItemStack> remaining(CompoundTag order) {
        List<ItemStack> result = new ArrayList<>();
        ListTag items = order.getList("Items", Tag.TAG_COMPOUND);
        for (int i = 0; i < items.size(); i++) {
            ItemStack stack = ItemStack.of(items.getCompound(i));
            if (!stack.isEmpty()) result.add(stack);
        }
        return result;
    }

    public static void saveRemaining(ServerPlayer player, List<ItemStack> stacks) {
        CompoundTag order = order(player);
        ListTag items = new ListTag();
        for (ItemStack stack : stacks) if (!stack.isEmpty()) items.add(stack.save(new CompoundTag()));
        order.put("Items", items);
        HideoutData.get(player.serverLevel()).setDirty();
    }
}
