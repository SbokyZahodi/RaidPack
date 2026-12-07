package com.example.examplemod.extraction;

import com.example.examplemod.network.ProjectYNotifications;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Client request to deploy into a randomly selected location of one tier.
 * The server owns the roll; the client only sends the tier number.
 */
public record StartRaidTierPacket(int tier) {
    public static void encode(StartRaidTierPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.tier());
    }

    public static StartRaidTierPacket decode(FriendlyByteBuf buffer) {
        return new StartRaidTierPacket(buffer.readVarInt());
    }

    public static void handle(StartRaidTierPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> {
                AgropromRaid.StartResult result = AgropromRaid.startTier(player, packet.tier());
                if (!result.ok()) {
                    ProjectYNotifications.notify(player, result.message());
                }
            });
        }
        context.setPacketHandled(true);
    }
}
