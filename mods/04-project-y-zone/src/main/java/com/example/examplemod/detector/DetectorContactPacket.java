package com.example.examplemod.detector;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Transient contact state; never stored on the item or in saved inventories. */
public record DetectorContactPacket(int entityId, boolean contact) {
    public static void encode(DetectorContactPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.entityId());
        buffer.writeBoolean(packet.contact());
    }

    public static DetectorContactPacket decode(FriendlyByteBuf buffer) {
        return new DetectorContactPacket(buffer.readVarInt(), buffer.readBoolean());
    }

    public static void handle(DetectorContactPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> DetectorContactClient.accept(packet)));
        context.setPacketHandled(true);
    }
}
