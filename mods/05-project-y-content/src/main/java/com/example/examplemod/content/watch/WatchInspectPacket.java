package com.example.examplemod.content.watch;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

public record WatchInspectPacket(boolean looking) {
    public static void encode(WatchInspectPacket packet, FriendlyByteBuf buffer) { buffer.writeBoolean(packet.looking); }
    public static WatchInspectPacket decode(FriendlyByteBuf buffer) { return new WatchInspectPacket(buffer.readBoolean()); }
    public static void handle(WatchInspectPacket packet, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        var player = context.getSender();
        if (player != null) context.enqueueWork(() -> WatchInspection.request(player, packet.looking));
        context.setPacketHandled(true);
    }
}
