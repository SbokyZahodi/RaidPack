package com.example.examplemod.network;

import com.example.examplemod.inventory.ProjectYInventoryLayout;
import com.example.examplemod.inventory.ProjectYInventoryMenu;
import com.example.examplemod.trade.ProjectYFenceMenu;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.Map;
import java.util.function.Supplier;

/** Client request to pin one inventory stack to a chosen grid cell. */
public record SetInventoryGridPositionPacket(int menuSlot, int x, int y) {
    public static void encode(SetInventoryGridPositionPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.menuSlot);
        buffer.writeVarInt(packet.x);
        buffer.writeVarInt(packet.y);
    }

    public static SetInventoryGridPositionPacket decode(FriendlyByteBuf buffer) {
        return new SetInventoryGridPositionPacket(buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt());
    }

    public static void handle(SetInventoryGridPositionPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> {
                if (!(player.containerMenu instanceof ProjectYInventoryMenu)
                        && !(player.containerMenu instanceof ProjectYFenceMenu)) {
                    return;
                }
                Map<Integer, ProjectYInventoryLayout.Placement> layout =
                        ProjectYInventoryLayout.place(player, packet.menuSlot, packet.x, packet.y);
                if (player.containerMenu instanceof ProjectYInventoryMenu menu) menu.applyLayout(layout);
                if (player.containerMenu instanceof ProjectYFenceMenu menu) menu.applyLayout(layout);
                player.containerMenu.broadcastChanges();
                ModNetworking.sendToPlayer(player,
                        new SyncInventoryGridLayoutPacket(player.containerMenu.containerId, layout));
            });
        }
        context.setPacketHandled(true);
    }
}
