package com.example.examplemod.network;

import com.example.examplemod.ai.hub.HubNpcDirector;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

public record HubNpcActionPacket(int entity, int action) {
    public static void encode(HubNpcActionPacket p, FriendlyByteBuf b) { b.writeVarInt(p.entity()); b.writeVarInt(p.action()); }
    public static HubNpcActionPacket decode(FriendlyByteBuf b) { return new HubNpcActionPacket(b.readVarInt(), b.readVarInt()); }
    public static void handle(HubNpcActionPacket p, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        var player = context.getSender();
        if (player != null) context.enqueueWork(() -> HubNpcDirector.action(player, p.entity(), p.action()));
        context.setPacketHandled(true);
    }
}
