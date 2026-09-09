package com.example.examplemod.network;

import com.example.examplemod.client.ProjectYArmorClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Server push of another player's detached armor card, keyed by entity id so
 * every client can render remote armor without touching vanilla inventories.
 */
public record SyncRemoteArmorPacket(int entityId, ItemStack armor) {
    public static void encode(SyncRemoteArmorPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.entityId);
        buffer.writeItem(packet.armor);
    }

    public static SyncRemoteArmorPacket decode(FriendlyByteBuf buffer) {
        return new SyncRemoteArmorPacket(buffer.readVarInt(), buffer.readItem());
    }

    public static void handle(SyncRemoteArmorPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> ProjectYArmorClient.acceptRemote(packet)));
        context.setPacketHandled(true);
    }
}
