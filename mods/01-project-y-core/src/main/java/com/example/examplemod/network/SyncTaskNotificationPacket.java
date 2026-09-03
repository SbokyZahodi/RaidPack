package com.example.examplemod.network;

import com.example.examplemod.client.TaskNotificationClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** One-shot server signal for a task completion field notification. */
public record SyncTaskNotificationPacket(String taskId, int reputationDelta, int moneyDelta) {
    public static void encode(SyncTaskNotificationPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUtf(packet.taskId(), 32);
        buffer.writeVarInt(packet.reputationDelta());
        buffer.writeVarInt(packet.moneyDelta());
    }

    public static SyncTaskNotificationPacket decode(FriendlyByteBuf buffer) {
        return new SyncTaskNotificationPacket(buffer.readUtf(32), buffer.readVarInt(),
                buffer.readVarInt());
    }

    public static void handle(SyncTaskNotificationPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> TaskNotificationClient.showTaskCompleted(
                        packet.taskId(), packet.reputationDelta(), packet.moneyDelta())));
        context.setPacketHandled(true);
    }
}
