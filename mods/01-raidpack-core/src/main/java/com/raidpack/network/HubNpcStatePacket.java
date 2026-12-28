package com.raidpack.network;

import com.raidpack.client.HubNpcScreen;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

public record HubNpcStatePacket(int entity, int faction, String station, int roubles, String message,
                                boolean opening, int serviceCost, boolean canAct) {
    public HubNpcStatePacket(int entity, int faction, String station, int roubles, String message, boolean opening) {
        this(entity, faction, station, roubles, message, opening, 0, true);
    }

    public static void encode(HubNpcStatePacket p, FriendlyByteBuf b) {
        b.writeVarInt(p.entity()); b.writeVarInt(p.faction()); b.writeUtf(p.station(), 28);
        b.writeVarInt(p.roubles()); b.writeUtf(p.message(), 120); b.writeBoolean(p.opening());
        b.writeVarInt(p.serviceCost()); b.writeBoolean(p.canAct());
    }
    public static HubNpcStatePacket decode(FriendlyByteBuf b) {
        return new HubNpcStatePacket(b.readVarInt(), b.readVarInt(), b.readUtf(28),
                b.readVarInt(), b.readUtf(120), b.readBoolean(), b.readVarInt(), b.readBoolean());
    }
    public static void handle(HubNpcStatePacket p, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> HubNpcScreen.accept(p)));
        context.setPacketHandled(true);
    }
}
