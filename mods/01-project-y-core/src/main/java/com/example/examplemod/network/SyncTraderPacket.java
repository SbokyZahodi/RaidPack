package com.example.examplemod.network;

import com.example.examplemod.client.TraderClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Balance/reputation refresh for an already open trader screen. */
public record SyncTraderPacket(String traderId, int reputation, int roubles) {
    private static final int MAX_TRADER_ID = 32;

    public static void encode(SyncTraderPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUtf(packet.traderId(), MAX_TRADER_ID);
        buffer.writeVarInt(packet.reputation());
        buffer.writeVarInt(packet.roubles());
    }

    public static SyncTraderPacket decode(FriendlyByteBuf buffer) {
        return new SyncTraderPacket(buffer.readUtf(MAX_TRADER_ID),
                buffer.readVarInt(), buffer.readVarInt());
    }

    public static void handle(SyncTraderPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> TraderClient.acceptSync(packet.traderId(),
                        packet.reputation(), packet.roubles())));
        context.setPacketHandled(true);
    }
}
