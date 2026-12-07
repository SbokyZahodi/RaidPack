package com.example.examplemod.network;

import com.example.examplemod.inventory.ProjectYInventoryMenu;
import com.example.examplemod.inventory.WeaponLoadoutSync;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server-authoritative request to move one owned consumable into the hand. */
public record UseInventoryConsumablePacket(int containerId, int menuSlot, boolean furniture) {
    public UseInventoryConsumablePacket(int containerId, int menuSlot) {
        this(containerId, menuSlot, false);
    }
    public static void encode(UseInventoryConsumablePacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.containerId());
        buffer.writeVarInt(packet.menuSlot());
        buffer.writeBoolean(packet.furniture());
    }

    public static UseInventoryConsumablePacket decode(FriendlyByteBuf buffer) {
        return new UseInventoryConsumablePacket(buffer.readVarInt(), buffer.readVarInt(), buffer.readBoolean());
    }

    public static void handle(UseInventoryConsumablePacket packet,
                              Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> {
                if (!(player.containerMenu instanceof ProjectYInventoryMenu menu)
                        || menu.containerId != packet.containerId()
                        || !menu.stillValid(player) || !menu.getCarried().isEmpty()
                        || packet.menuSlot() < 0
                        || packet.menuSlot() >= ProjectYInventoryMenu.PLAYER_SLOT_COUNT) {
                    return;
                }
                if (!menu.moveItemToHand(player, packet.menuSlot(), packet.furniture())) return;
                // The rendered hand comes from the player's own inventory menu,
                // which the open Project Y menu never updates. Broadcast both so
                // the client sees the moved stack before its delayed use fires.
                if (player.containerMenu != player.inventoryMenu) {
                    player.inventoryMenu.broadcastChanges();
                }
                ModNetworking.sendToPlayer(player,
                        new SyncInventoryGridLayoutPacket(menu.containerId, menu.getLayout()));
                WeaponLoadoutSync.syncPlayer(player);
            });
        }
        context.setPacketHandled(true);
    }
}
