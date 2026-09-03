package com.example.examplemod.network;

import com.example.examplemod.client.PdaClient;
import com.example.examplemod.pda.ProjectYPdaCatalog;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Server snapshot for PDA trader reputations and completed prototype tasks. */
public record SyncPdaReputationPacket(int[] reputation, List<String> completedTasks,
                                      List<TaskSnapshot> activeTasks) {
    private static final int MAX_COMPLETED_TASKS = 64;
    private static final int MAX_ACTIVE_TASKS = 64;

    public static void encode(SyncPdaReputationPacket packet, FriendlyByteBuf buffer) {
        int count = Math.min(ProjectYPdaCatalog.TRADERS.size(), packet.reputation().length);
        buffer.writeVarInt(count);
        for (int index = 0; index < count; index++) {
            buffer.writeVarInt(packet.reputation()[index]);
        }

        int completedCount = Math.min(MAX_COMPLETED_TASKS, packet.completedTasks().size());
        buffer.writeVarInt(completedCount);
        for (int index = 0; index < completedCount; index++) {
            buffer.writeUtf(packet.completedTasks().get(index), 32);
        }
        int activeCount = Math.min(MAX_ACTIVE_TASKS, packet.activeTasks().size());
        buffer.writeVarInt(activeCount);
        for (int index = 0; index < activeCount; index++) {
            TaskSnapshot task = packet.activeTasks().get(index);
            buffer.writeUtf(task.taskId(), 32);
            buffer.writeVarInt(Math.max(0, task.progress()));
            buffer.writeVarInt(Math.max(0, task.required()));
            buffer.writeUtf(task.target(), 64);
            buffer.writeInt(task.targetX());
            buffer.writeInt(task.targetY());
            buffer.writeInt(task.targetZ());
            buffer.writeVarInt(Math.max(0, task.targetRadius()));
        }
    }

    public static SyncPdaReputationPacket decode(FriendlyByteBuf buffer) {
        int reputationCount = Math.min(ProjectYPdaCatalog.TRADERS.size(), Math.max(0, buffer.readVarInt()));
        int[] reputation = new int[reputationCount];
        for (int index = 0; index < reputationCount; index++) {
            reputation[index] = buffer.readVarInt();
        }

        int completedCount = Math.min(MAX_COMPLETED_TASKS, Math.max(0, buffer.readVarInt()));
        List<String> completedTasks = new ArrayList<>(completedCount);
        for (int index = 0; index < completedCount; index++) {
            completedTasks.add(buffer.readUtf(32));
        }
        int activeCount = Math.min(MAX_ACTIVE_TASKS, Math.max(0, buffer.readVarInt()));
        List<TaskSnapshot> activeTasks = new ArrayList<>(activeCount);
        for (int index = 0; index < activeCount; index++) {
            activeTasks.add(new TaskSnapshot(
                    buffer.readUtf(32),
                    Math.max(0, buffer.readVarInt()),
                    Math.max(0, buffer.readVarInt()),
                    buffer.readUtf(64),
                    buffer.readInt(), buffer.readInt(), buffer.readInt(),
                    Math.max(0, buffer.readVarInt())));
        }
        return new SyncPdaReputationPacket(reputation, completedTasks, activeTasks);
    }

    public static void handle(SyncPdaReputationPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> PdaClient.acceptSync(packet.reputation(), packet.completedTasks(),
                        packet.activeTasks())));
        context.setPacketHandled(true);
    }

    public record TaskSnapshot(String taskId, int progress, int required, String target,
                               int targetX, int targetY, int targetZ, int targetRadius) {
    }
}
