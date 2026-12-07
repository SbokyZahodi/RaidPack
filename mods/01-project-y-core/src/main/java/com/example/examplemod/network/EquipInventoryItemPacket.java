package com.example.examplemod.network;

import com.example.examplemod.inventory.ProjectYArmorSync;
import com.example.examplemod.inventory.ProjectYInventoryMenu;
import com.example.examplemod.inventory.ProjectYNvgSync;
import com.example.examplemod.inventory.WeaponLoadoutSync;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Exchanges items between Project Y backpack and equipment slots. */
public record EquipInventoryItemPacket(int sourceMenuSlot, int targetMenuSlot) {
    public static void encode(EquipInventoryItemPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.sourceMenuSlot);
        buffer.writeVarInt(packet.targetMenuSlot);
    }

    public static EquipInventoryItemPacket decode(FriendlyByteBuf buffer) {
        return new EquipInventoryItemPacket(buffer.readVarInt(), buffer.readVarInt());
    }

    public static void handle(EquipInventoryItemPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> {
                if (!(player.containerMenu instanceof ProjectYInventoryMenu menu)
                        || !menu.equipFromInventory(player, packet.sourceMenuSlot, packet.targetMenuSlot)) {
                    return;
                }
                ModNetworking.sendToPlayer(player,
                        new SyncInventoryGridLayoutPacket(menu.containerId, menu.getLayout()));
                ProjectYArmorSync.syncPlayer(player);
                ProjectYNvgSync.syncPlayer(player);
                WeaponLoadoutSync.syncPlayer(player);
            });
        }
        context.setPacketHandled(true);
    }
}
