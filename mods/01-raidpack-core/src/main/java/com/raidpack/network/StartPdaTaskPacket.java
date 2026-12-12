package com.raidpack.network;

import com.raidpack.pda.ProjectYQuestDirector;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Client request to accept one board offer at the safe zone. */
public record StartPdaTaskPacket(String taskId) {
    public static void encode(StartPdaTaskPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUtf(packet.taskId(), 64);
    }

    public static StartPdaTaskPacket decode(FriendlyByteBuf buffer) {
        return new StartPdaTaskPacket(buffer.readUtf(64));
    }

    public static void handle(StartPdaTaskPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> {
                ProjectYQuestDirector.TaskResult result =
                        ProjectYQuestDirector.start(player, packet.taskId());
                ModNetworking.sendToPlayer(player, new PdaTaskResultPacket(result.ok() ? Component.empty() : result.message()));
                com.raidpack.pda.ProjectYRating.sync(player);
            });
        }
        context.setPacketHandled(true);
    }
}
