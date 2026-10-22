package com.example.examplemod.network;

import com.example.examplemod.client.InfectionHealthClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Ordered before vanilla health sync, identifying only the silent infection loss. */
public record SyncInfectionHealthPacket(int entityId, float before, float after) {
    public static void encode(SyncInfectionHealthPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.entityId());
        buffer.writeFloat(packet.before());
        buffer.writeFloat(packet.after());
    }

    public static SyncInfectionHealthPacket decode(FriendlyByteBuf buffer) {
        return new SyncInfectionHealthPacket(buffer.readVarInt(), buffer.readFloat(), buffer.readFloat());
    }

    public static void handle(SyncInfectionHealthPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> InfectionHealthClient.accept(packet)));
        context.setPacketHandled(true);
    }
}
