package com.example.examplemod.network;

import com.example.examplemod.region.ZoneRegionSync;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Client-to-server request for the current save's region list. */
public record RequestZoneEditorDataPacket() {
    public static void encode(RequestZoneEditorDataPacket packet, FriendlyByteBuf buffer) {
    }

    public static RequestZoneEditorDataPacket decode(FriendlyByteBuf buffer) {
        return new RequestZoneEditorDataPacket();
    }

    public static void handle(RequestZoneEditorDataPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer sender = context.getSender();
        if (sender != null) {
            context.enqueueWork(() -> ZoneRegionSync.sendTo(sender));
        }
        context.setPacketHandled(true);
    }
}
