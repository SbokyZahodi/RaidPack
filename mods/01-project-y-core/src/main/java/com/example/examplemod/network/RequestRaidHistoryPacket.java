package com.example.examplemod.network;

import com.example.examplemod.pda.ProjectYRaidHistory;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Asks the server for the caller's raid archive snapshot. */
public record RequestRaidHistoryPacket() {
    public static void encode(RequestRaidHistoryPacket packet, net.minecraft.network.FriendlyByteBuf buffer) {
    }

    public static RequestRaidHistoryPacket decode(net.minecraft.network.FriendlyByteBuf buffer) {
        return new RequestRaidHistoryPacket();
    }

    public static void handle(RequestRaidHistoryPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> ProjectYRaidHistory.sync(player));
        }
        context.setPacketHandled(true);
    }
}
