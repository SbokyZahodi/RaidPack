package com.example.examplemod.network;

import com.example.examplemod.client.TaskNotificationClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Presentation event emitted only after the server converts carried cash. */
public record ShowCashConvertedPacket(int amount) {
    public static void encode(ShowCashConvertedPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.amount());
    }

    public static ShowCashConvertedPacket decode(FriendlyByteBuf buffer) {
        return new ShowCashConvertedPacket(buffer.readVarInt());
    }

    public static void handle(ShowCashConvertedPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> TaskNotificationClient.showCashConverted(packet.amount())));
        context.setPacketHandled(true);
    }
}
