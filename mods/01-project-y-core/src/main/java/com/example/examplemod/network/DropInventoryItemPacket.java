package com.example.examplemod.network;

import com.example.examplemod.inventory.ProjectYArmorSync;
import com.example.examplemod.inventory.ProjectYInventoryMenu;
import com.example.examplemod.inventory.WeaponLoadoutSync;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server-authoritative request to discard one owned inventory stack. */
public record DropInventoryItemPacket(int menuSlot) {
    public static void encode(DropInventoryItemPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.menuSlot);
    }

    public static DropInventoryItemPacket decode(FriendlyByteBuf buffer) {
        return new DropInventoryItemPacket(buffer.readVarInt());
    }

    public static void handle(DropInventoryItemPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> {
                if (!(player.containerMenu instanceof ProjectYInventoryMenu menu)
                        || !menu.dropOwnedItem(player, packet.menuSlot)) {
                    return;
                }
                ModNetworking.sendToPlayer(player,
                        new SyncInventoryGridLayoutPacket(menu.containerId, menu.getLayout()));
                ProjectYArmorSync.syncPlayer(player);
                WeaponLoadoutSync.syncPlayer(player);
            });
        }
        context.setPacketHandled(true);
    }
}
