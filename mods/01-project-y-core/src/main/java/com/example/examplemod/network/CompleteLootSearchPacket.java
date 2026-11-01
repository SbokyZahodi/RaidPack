package com.example.examplemod.network;

import com.example.examplemod.inventory.ProjectYInventoryMenu;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Only the same, still open menu may commit its completed search. */
public record CompleteLootSearchPacket(int containerId) {
    public static void encode(CompleteLootSearchPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.containerId());
    }

    public static CompleteLootSearchPacket decode(FriendlyByteBuf buffer) {
        return new CompleteLootSearchPacket(buffer.readVarInt());
    }

    public static void handle(CompleteLootSearchPacket packet, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        var player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> {
                if (player.containerMenu instanceof ProjectYInventoryMenu menu
                        && menu.containerId == packet.containerId()) {
                    menu.completeLootSearch(player);
                }
            });
        }
        context.setPacketHandled(true);
    }
}
