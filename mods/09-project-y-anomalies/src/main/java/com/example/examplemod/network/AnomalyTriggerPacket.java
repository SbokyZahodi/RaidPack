package com.example.examplemod.network;

import com.example.examplemod.client.AnomalyTriggerClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Server signal for an anomaly field event at a position: either the WINDUP
 * warning before a trap strikes or the DISCHARGE itself. Drives the
 * client-side sound and the transient active-state visual.
 */
public record AnomalyTriggerPacket(String typeId, double x, double y, double z, boolean windup) {
    private static final int MAX_TYPE_ID_LENGTH = 32;

    public static void encode(AnomalyTriggerPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUtf(packet.typeId(), MAX_TYPE_ID_LENGTH);
        buffer.writeDouble(packet.x());
        buffer.writeDouble(packet.y());
        buffer.writeDouble(packet.z());
        buffer.writeBoolean(packet.windup());
    }

    public static AnomalyTriggerPacket decode(FriendlyByteBuf buffer) {
        return new AnomalyTriggerPacket(buffer.readUtf(MAX_TYPE_ID_LENGTH),
                buffer.readDouble(), buffer.readDouble(), buffer.readDouble(),
                buffer.readBoolean());
    }

    public static void handle(AnomalyTriggerPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> AnomalyTriggerClient.onTrigger(
                        packet.typeId(), packet.x(), packet.y(), packet.z(), packet.windup())));
        context.setPacketHandled(true);
    }
}
