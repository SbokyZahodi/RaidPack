package com.example.examplemod.network;

import com.example.examplemod.hub.HubTravel;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** -2 refresh, -1 return, 0..2 faction visit. Coordinates never cross this boundary. */
public record HubTravelPacket(int faction) {
    public static void encode(HubTravelPacket p, FriendlyByteBuf b) { b.writeVarInt(p.faction()); }
    public static HubTravelPacket decode(FriendlyByteBuf b) { return new HubTravelPacket(b.readVarInt()); }
    public static void handle(HubTravelPacket p, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        var player = context.getSender();
        if (player != null) context.enqueueWork(() -> HubTravel.request(player, p.faction()));
        context.setPacketHandled(true);
    }
}
