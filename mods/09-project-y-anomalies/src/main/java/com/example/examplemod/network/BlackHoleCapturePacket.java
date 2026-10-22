package com.example.examplemod.network;

import com.example.examplemod.client.BlackHoleCaptureOverlay;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** Sent only to the captured player; nearby observers never black out. */
public record BlackHoleCapturePacket(boolean active) {
    public static void encode(BlackHoleCapturePacket packet, FriendlyByteBuf buffer) { buffer.writeBoolean(packet.active); }
    public static BlackHoleCapturePacket decode(FriendlyByteBuf buffer) { return new BlackHoleCapturePacket(buffer.readBoolean()); }
    public static void handle(BlackHoleCapturePacket packet, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> BlackHoleCaptureOverlay.setActive(packet.active)));
        context.setPacketHandled(true);
    }
}
