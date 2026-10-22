package com.example.examplemod.detector;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * One lamp blink, sent together with every audible beep. The client lights the
 * hold-model lens only for a short window after this packet, so the amber lamp
 * flashes in step with the detector tone instead of burning steadily.
 * Transient, never stored on the item or in saved inventories.
 */
public record DetectorFlashPacket(int entityId) {
    public static void encode(DetectorFlashPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.entityId());
    }

    public static DetectorFlashPacket decode(FriendlyByteBuf buffer) {
        return new DetectorFlashPacket(buffer.readVarInt());
    }

    public static void handle(DetectorFlashPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> DetectorContactClient.acceptFlash(packet)));
        context.setPacketHandled(true);
    }
}
