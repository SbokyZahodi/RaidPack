package com.example.examplemod.content.watch;

import com.example.examplemod.client.watch.WatchClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import java.util.UUID;
import java.util.function.Supplier;

public record WatchInspectSyncPacket(UUID player, boolean looking) {
    public static void encode(WatchInspectSyncPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUUID(packet.player);
        buffer.writeBoolean(packet.looking);
    }
    public static WatchInspectSyncPacket decode(FriendlyByteBuf buffer) {
        return new WatchInspectSyncPacket(buffer.readUUID(), buffer.readBoolean());
    }
    public static void handle(WatchInspectSyncPacket packet, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> WatchClient.acceptSync(packet.player, packet.looking)));
        context.setPacketHandled(true);
    }
}
