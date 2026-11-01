package com.example.examplemod.network;

import com.example.examplemod.inventory.ProjectYInventoryLayout;
import com.example.examplemod.inventory.ProjectYInventoryMenu;
import com.example.examplemod.trade.ProjectYFenceMenu;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.Map;
import java.util.function.Supplier;

/** Client request to merge stacks and repack the backpack grid. */
public record SortInventoryPacket() {
    public static void encode(SortInventoryPacket packet, FriendlyByteBuf buffer) {
    }

    public static SortInventoryPacket decode(FriendlyByteBuf buffer) {
        return new SortInventoryPacket();
    }

    public static void handle(SortInventoryPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> {
                if (!player.containerMenu.getCarried().isEmpty()) return;
                if (player.containerMenu instanceof ProjectYInventoryMenu menu) {
                    Map<Integer, ProjectYInventoryLayout.Placement> layout = ProjectYInventoryLayout.sort(player);
                    menu.applyLayout(layout);
                    menu.broadcastChanges();
                    ModNetworking.sendToPlayer(player, new SyncInventoryGridLayoutPacket(menu.containerId, layout));
                } else if (player.containerMenu instanceof ProjectYFenceMenu menu && menu.stillValid(player)) {
                    Map<Integer, ProjectYInventoryLayout.Placement> layout = ProjectYInventoryLayout.sort(player);
                    menu.applyLayout(layout);
                    menu.broadcastChanges();
                    ModNetworking.sendToPlayer(player, new SyncInventoryGridLayoutPacket(menu.containerId, layout));
                }
            });
        }
        context.setPacketHandled(true);
    }
}
