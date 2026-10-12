package com.example.examplemod.network;

import com.example.examplemod.client.TaskNotificationClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Fence payout confirmed by the server. */
public record ShowSaleCompletedPacket(int amount) {
    public static void encode(ShowSaleCompletedPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.amount());
    }

    public static ShowSaleCompletedPacket decode(FriendlyByteBuf buffer) {
        return new ShowSaleCompletedPacket(buffer.readVarInt());
    }

    public static void handle(ShowSaleCompletedPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> TaskNotificationClient.showSaleCompleted(packet.amount())));
        context.setPacketHandled(true);
    }
}
