package com.example.examplemod.network;

import com.example.examplemod.client.HubClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** A refusal stays inside the PDA; a completed journey closes it. */
public record HubStatePacket(String current, String unavailable, String message, boolean travelled) {
    public static void encode(HubStatePacket p, FriendlyByteBuf b) {
        b.writeUtf(p.current(), 40); b.writeUtf(p.unavailable(), 120);
        b.writeUtf(p.message(), 120); b.writeBoolean(p.travelled());
    }
    public static HubStatePacket decode(FriendlyByteBuf b) {
        return new HubStatePacket(b.readUtf(40), b.readUtf(120), b.readUtf(120), b.readBoolean());
    }
    public static void handle(HubStatePacket p, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> HubClient.accept(p)));
        context.setPacketHandled(true);
    }
}
