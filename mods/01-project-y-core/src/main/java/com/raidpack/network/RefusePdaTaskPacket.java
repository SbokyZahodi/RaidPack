package com.raidpack.network;

import com.raidpack.pda.ProjectYQuestDirector;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Client request to refuse one accepted contract at the safe zone. */
public record RefusePdaTaskPacket(String taskId, int expectedCompensation) {
    public static void encode(RefusePdaTaskPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUtf(packet.taskId(), 64);
        buffer.writeVarInt(Math.max(0, packet.expectedCompensation()));
    }

    public static RefusePdaTaskPacket decode(FriendlyByteBuf buffer) {
        return new RefusePdaTaskPacket(buffer.readUtf(64), buffer.readVarInt());
    }

    public static void handle(RefusePdaTaskPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> {
                ProjectYQuestDirector.TaskResult result =
                        ProjectYQuestDirector.refuse(player, packet.taskId(),
                                packet.expectedCompensation());
                if (!result.ok()) {
                    ModNetworking.sendToPlayer(player, new PdaTaskResultPacket(result.message()));
                }
                com.raidpack.pda.ProjectYRating.sync(player);
            });
        }
        context.setPacketHandled(true);
    }
}
