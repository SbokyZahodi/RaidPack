package com.example.examplemod.extraction;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Client confirms its screen reached full black: safe for the teleport now. */
public record RaidFadeCompletePacket() {
    public static void encode(RaidFadeCompletePacket packet, FriendlyByteBuf buffer) {
        // Intentionally empty.
    }

    public static RaidFadeCompletePacket decode(FriendlyByteBuf buffer) {
        return new RaidFadeCompletePacket();
    }

    public static void handle(RaidFadeCompletePacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> AgropromRaid.onClientFadeComplete(player));
        }
        context.setPacketHandled(true);
    }
}
