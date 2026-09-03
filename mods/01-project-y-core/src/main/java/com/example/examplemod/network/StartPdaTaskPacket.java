package com.example.examplemod.network;

import com.example.examplemod.pda.ProjectYQuestDirector;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Client request to accept the selected PDA task at the safe zone. */
public record StartPdaTaskPacket(String taskId) {
    public static void encode(StartPdaTaskPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUtf(packet.taskId(), 32);
    }

    public static StartPdaTaskPacket decode(FriendlyByteBuf buffer) {
        return new StartPdaTaskPacket(buffer.readUtf(32));
    }

    public static void handle(StartPdaTaskPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> {
                ProjectYQuestDirector.TaskResult result =
                        ProjectYQuestDirector.start(player, packet.taskId());
                if (!result.ok()) {
                    player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                            "[Project Y] " + result.message()));
                }
            });
        }
        context.setPacketHandled(true);
    }
}
