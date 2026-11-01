package com.example.examplemod.network;

import com.example.examplemod.inventory.ProjectYInventoryMenu;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Requests an exact portion of a backpack stack on the menu cursor. */
public record SplitInventoryStackPacket(int containerId, int slot, int amount, int expectedCount, ItemStack expected) {
    public static void encode(SplitInventoryStackPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.containerId);
        buffer.writeVarInt(packet.slot);
        buffer.writeVarInt(packet.amount);
        buffer.writeVarInt(packet.expectedCount);
        buffer.writeItem(packet.expected);
    }

    public static SplitInventoryStackPacket decode(FriendlyByteBuf buffer) {
        return new SplitInventoryStackPacket(buffer.readVarInt(), buffer.readVarInt(),
                buffer.readVarInt(), buffer.readVarInt(), buffer.readItem());
    }

    public static void handle(SplitInventoryStackPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> {
                if (!(player.containerMenu instanceof ProjectYInventoryMenu menu)
                        || menu.containerId != packet.containerId || !menu.stillValid(player)) return;
                menu.splitBackpackStack(player, packet.slot, packet.amount, packet.expectedCount, packet.expected);
                // The client does not predict this operation; also correct stale requests.
                menu.broadcastFullState();
            });
        }
        context.setPacketHandled(true);
    }
}
