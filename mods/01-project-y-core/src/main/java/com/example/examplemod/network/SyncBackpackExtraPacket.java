package com.example.examplemod.network;

import com.example.examplemod.client.BackpackExtraClient;
import com.example.examplemod.inventory.ProjectYBackpackInventory;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** A null entry is unchanged; an empty stack explicitly clears a cell. */
public record SyncBackpackExtraPacket(ItemStack[] stacks) {
    public static void encode(SyncBackpackExtraPacket packet, FriendlyByteBuf buffer) {
        long changed = 0;
        for (int slot = 0; slot < packet.stacks.length; slot++) {
            if (packet.stacks[slot] != null) {
                changed |= 1L << slot;
            }
        }
        buffer.writeLong(changed);
        for (ItemStack stack : packet.stacks) {
            if (stack != null) {
                buffer.writeItem(stack);
            }
        }
    }

    public static SyncBackpackExtraPacket decode(FriendlyByteBuf buffer) {
        long changed = buffer.readLong();
        ItemStack[] stacks = new ItemStack[ProjectYBackpackInventory.BACKPACK_SLOTS];
        for (int slot = 0; slot < stacks.length; slot++) {
            if ((changed & (1L << slot)) != 0) {
                stacks[slot] = buffer.readItem();
            }
        }
        return new SyncBackpackExtraPacket(stacks);
    }

    public static void handle(SyncBackpackExtraPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> BackpackExtraClient.accept(packet.stacks)));
        context.setPacketHandled(true);
    }
}
