package com.example.examplemod.network;

import com.example.examplemod.client.BackpackExtraClient;
import com.example.examplemod.inventory.ProjectYBackpackInventory;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Server push of the fifteen extra backpack cells. They live outside the
 * vanilla player item handler, so the client needs an explicit mirror for
 * TaCZ's local reload and ammunition checks.
 */
public record SyncBackpackExtraPacket(ItemStack[] stacks) {
    public static void encode(SyncBackpackExtraPacket packet, FriendlyByteBuf buffer) {
        buffer.writeByte(packet.stacks.length);
        for (ItemStack stack : packet.stacks) {
            buffer.writeItem(stack);
        }
    }

    public static SyncBackpackExtraPacket decode(FriendlyByteBuf buffer) {
        int count = buffer.readUnsignedByte();
        ItemStack[] stacks = new ItemStack[ProjectYBackpackInventory.EXTRA_SLOTS];
        for (int slot = 0; slot < stacks.length; slot++) {
            stacks[slot] = slot < count ? buffer.readItem() : ItemStack.EMPTY;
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
