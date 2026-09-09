package com.example.examplemod.network;

import com.example.examplemod.client.TraderClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server snapshot that opens the trader screen on the client. */
public record OpenTraderPacket(String traderId, int traderIndex, int reputation, int roubles) {
    private static final int MAX_TRADER_ID = 32;

    public static void encode(OpenTraderPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUtf(packet.traderId(), MAX_TRADER_ID);
        buffer.writeVarInt(packet.traderIndex());
        buffer.writeVarInt(packet.reputation());
        buffer.writeVarInt(packet.roubles());
    }

    public static OpenTraderPacket decode(FriendlyByteBuf buffer) {
        return new OpenTraderPacket(buffer.readUtf(MAX_TRADER_ID),
                buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt());
    }

    public static void handle(OpenTraderPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> TraderClient.open(packet.traderId(),
                        packet.traderIndex(), packet.reputation(), packet.roubles())));
        context.setPacketHandled(true);
    }
}
