package com.example.examplemod.network;

import com.example.examplemod.client.TaskNotificationClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** One-shot server signal for an operator-triggered field notification. */
public record ShowNotificationPacket(String text) {
    private static final int MAX_TEXT_LENGTH = 256;

    public static void encode(ShowNotificationPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUtf(packet.text(), MAX_TEXT_LENGTH);
    }

    public static ShowNotificationPacket decode(FriendlyByteBuf buffer) {
        return new ShowNotificationPacket(buffer.readUtf(MAX_TEXT_LENGTH));
    }

    public static void handle(ShowNotificationPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> TaskNotificationClient.showText(packet.text())));
        context.setPacketHandled(true);
    }
}
