package com.example.examplemod.network;

import com.example.examplemod.inventory.ProjectYInventoryMenu;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server-authoritative transfer from the Project Y backpack to a loot cache. */
public record TransferInventoryItemPacket(int sourceMenuSlot, int targetLootSlot) {
    public static void encode(TransferInventoryItemPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.sourceMenuSlot);
        buffer.writeVarInt(packet.targetLootSlot);
    }

    public static TransferInventoryItemPacket decode(FriendlyByteBuf buffer) {
        return new TransferInventoryItemPacket(buffer.readVarInt(), buffer.readVarInt());
    }

    public static void handle(TransferInventoryItemPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> {
                if (player.containerMenu instanceof ProjectYInventoryMenu menu
                        && menu.stillValid(player)) {
                    menu.transferToLoot(player, packet.sourceMenuSlot(), packet.targetLootSlot());
                }
            });
        }
        context.setPacketHandled(true);
    }
}
