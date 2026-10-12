package com.example.examplemod.network;

import com.example.examplemod.content.discovery.RaidIntelData;
import com.example.examplemod.discovery.api.RaidIntelEvent;
import com.example.examplemod.inventory.ProjectYInventoryMenu;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Read an owned PDA; container identity and the stack are resolved on the server. */
public record ReadRaidIntelPacket(int containerId, int menuSlot) {
    public static void encode(ReadRaidIntelPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.containerId());
        buffer.writeVarInt(packet.menuSlot());
    }

    public static ReadRaidIntelPacket decode(FriendlyByteBuf buffer) {
        return new ReadRaidIntelPacket(buffer.readVarInt(), buffer.readVarInt());
    }

    public static void handle(ReadRaidIntelPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> {
                if (!(player.containerMenu instanceof ProjectYInventoryMenu menu)
                        || menu.containerId != packet.containerId()
                        || !menu.stillValid(player) || !menu.getCarried().isEmpty()
                        || packet.menuSlot() < 0
                        || packet.menuSlot() >= ProjectYInventoryMenu.MENU_SLOT_COUNT) {
                    return;
                }
                var slot = menu.getSlot(packet.menuSlot());
                if (!RaidIntelData.hasIntel(slot.getItem())) return;
                MinecraftForge.EVENT_BUS.post(new RaidIntelEvent.ReadRequested(player, slot.getItem()));
                slot.setChanged();
                menu.broadcastChanges();
            });
        }
        context.setPacketHandled(true);
    }
}
