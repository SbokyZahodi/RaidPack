package com.example.examplemod.network;

import com.example.examplemod.inventory.ProjectYInventoryMenu;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Client request to move every stack of the open loot container into the backpack. */
public record TakeAllLootPacket(int containerId) {
    public static void encode(TakeAllLootPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.containerId());
    }

    public static TakeAllLootPacket decode(FriendlyByteBuf buffer) {
        return new TakeAllLootPacket(buffer.readVarInt());
    }

    public static void handle(TakeAllLootPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> {
                if (player.containerMenu instanceof ProjectYInventoryMenu menu
                        && menu.containerId == packet.containerId()
                        && menu.stillValid(player)) {
                    int moved = menu.takeAllLoot(player);
                    // The screen only enables the button after the search has
                    // finished, so an empty result means the backpack had no
                    // room left for the remaining stacks.
                    if (moved == 0 && menu.countLootItems() > 0) {
                        ProjectYNotifications.event(player, ShowNotificationPacket.Kind.BACKPACK, "Рюкзак полон");
                    }
                }
            });
        }
        context.setPacketHandled(true);
    }
}
