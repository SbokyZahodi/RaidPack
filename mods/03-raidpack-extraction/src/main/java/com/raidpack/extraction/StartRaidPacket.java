package com.raidpack.extraction;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Client request to deploy from the safe zone into the selected raid. */
public record StartRaidPacket(String locationId) {
    public StartRaidPacket() { this("agroprom"); }

    public static void encode(StartRaidPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUtf(packet.locationId(), 32);
    }

    public static StartRaidPacket decode(FriendlyByteBuf buffer) {
        return new StartRaidPacket(buffer.readUtf(32));
    }

    public static void handle(StartRaidPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> {
                AgropromRaid.StartResult result = AgropromRaid.start(player, packet.locationId());
                if (!result.ok()) {
                    if (result.message().getContents() instanceof TranslatableContents tc
                            && tc.getKey().startsWith("raid.raidpack.missing_")) {
                        player.sendSystemMessage(result.message());
                    } else {
                        player.displayClientMessage(result.message(), true);
                    }
                }
            });
        }
        context.setPacketHandled(true);
    }
}
