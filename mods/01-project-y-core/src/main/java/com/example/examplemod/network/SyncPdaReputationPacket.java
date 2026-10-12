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

/** Server snapshot for PDA trader reputations, offers and active quests. */
public record SyncPdaReputationPacket(int[] reputation, List<String> completedTasks,
                                      List<TaskSnapshot> activeTasks, List<OfferSnapshot> offers,
                                      long nextRotationAt, long boardRevision,
                                      int refreshPrice, int roubles, boolean refreshAllowed) {
    private static final int MAX_COMPLETED_TASKS = 64;
    private static final int MAX_ACTIVE_TASKS = 64;
    private static final int MAX_OFFERS = 32;
    private static final int MAX_ITEMS = 8;
    private static final int MAX_POINTS = 8;
    private static final int MAX_TARGET_CHARS = 256;
    private static final int MAX_ID_CHARS = 64;
    private static final int MAX_TYPE_CHARS = 32;

    /** Truncates defensively so an over-long string can never crash the server tick. */
    private static String clamp(String value, int maxBytes) {
        if (value == null) {
            return "";
        }
        String candidate = value;
        while (candidate.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > maxBytes
                && !candidate.isEmpty()) {
            candidate = candidate.substring(0, candidate.length() - 1);
        }
        return candidate;
    }

    private static void writeClampedUtf(FriendlyByteBuf buffer, String value, int maxBytes) {
        buffer.writeUtf(clamp(value, maxBytes), maxBytes);
    }

    public SyncPdaReputationPacket(int[] reputation, List<String> completedTasks,
                                   List<TaskSnapshot> activeTasks) {
        this(reputation, completedTasks, activeTasks, List.of(), 0L, 0L, 10_000, 0, false);
    }

    public static void encode(SyncPdaReputationPacket packet, FriendlyByteBuf buffer) {
        int count = Math.min(ProjectYPdaCatalog.TRADERS.size(), packet.reputation().length);
        buffer.writeVarInt(count);
        for (int index = 0; index < count; index++) {
            buffer.writeVarInt(packet.reputation()[index]);
        }

        int completedCount = Math.min(MAX_COMPLETED_TASKS, packet.completedTasks().size());
        buffer.writeVarInt(completedCount);
        for (int index = 0; index < completedCount; index++) {
            writeClampedUtf(buffer, packet.completedTasks().get(index), MAX_ID_CHARS);
        }
        int activeCount = Math.min(MAX_ACTIVE_TASKS, packet.activeTasks().size());
        buffer.writeVarInt(activeCount);
        for (int index = 0; index < activeCount; index++) {
            TaskSnapshot task = packet.activeTasks().get(index);
            writeClampedUtf(buffer, task.taskId(), MAX_ID_CHARS);
            buffer.writeVarInt(Math.max(0, task.progress()));
            buffer.writeVarInt(Math.max(0, task.required()));
            writeClampedUtf(buffer, task.target(), MAX_TARGET_CHARS);
            buffer.writeInt(task.targetX());
            buffer.writeInt(task.targetY());
            buffer.writeInt(task.targetZ());
            buffer.writeVarInt(Math.max(0, task.targetRadius()));
            buffer.writeVarInt(Math.max(0, task.pointTicks()));
            List<PointView> points = task.points() == null ? List.of() : task.points();
            buffer.writeVarInt(points.size());
            for (PointView point : points) {
                buffer.writeInt(point.x());
                buffer.writeVarInt(point.y());
                buffer.writeInt(point.z());
            }
            writeClampedUtf(buffer, task.type(), MAX_TYPE_CHARS);
            buffer.writeVarInt(task.traderIndex());
            buffer.writeVarInt(Math.max(0, task.baseMoney()));
            buffer.writeVarInt(Math.max(0, task.repReward()));
            writeItems(buffer, task.items());
        }
        int offerCount = Math.min(MAX_OFFERS, packet.offers().size());
        buffer.writeVarInt(offerCount);
        for (int index = 0; index < offerCount; index++) {
            OfferSnapshot offer = packet.offers().get(index);
            writeClampedUtf(buffer, offer.offerId(), MAX_ID_CHARS);
            buffer.writeVarInt(offer.traderIndex());
            writeClampedUtf(buffer, offer.type(), MAX_TYPE_CHARS);
            buffer.writeVarInt(offer.tier());
            buffer.writeVarInt(Math.max(0, offer.baseMoney()));
            buffer.writeVarInt(Math.max(0, offer.repReward()));
            writeItems(buffer, offer.items());
        }
        buffer.writeLong(packet.nextRotationAt());
        buffer.writeLong(packet.boardRevision());
        buffer.writeVarInt(packet.refreshPrice());
        buffer.writeVarInt(packet.roubles());
        buffer.writeBoolean(packet.refreshAllowed());
    }

    private static void writeItems(FriendlyByteBuf buffer, List<ItemView> items) {
        List<ItemView> safe = items == null ? List.of() : items;
        int count = Math.min(MAX_ITEMS, safe.size());
        buffer.writeVarInt(count);
        for (int index = 0; index < count; index++) {
            ItemView item = safe.get(index);
            writeClampedUtf(buffer, item.catalogId(), MAX_ID_CHARS);
            buffer.writeVarInt(Math.max(1, item.count()));
        }
    }

    private static List<ItemView> readItems(FriendlyByteBuf buffer) {
        int count = Math.min(MAX_ITEMS, Math.max(0, buffer.readVarInt()));
        List<ItemView> result = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            result.add(new ItemView(buffer.readUtf(MAX_ID_CHARS), Math.max(1, buffer.readVarInt())));
        }
        return List.copyOf(result);
    }

    private static List<PointView> readPoints(FriendlyByteBuf buffer) {
        int count = Math.max(0, Math.min(MAX_POINTS, buffer.readVarInt()));
        List<PointView> result = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            result.add(new PointView(buffer.readInt(),
                    buffer.readVarInt(), buffer.readInt()));
        }
        return List.copyOf(result);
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
            completedTasks.add(buffer.readUtf(MAX_ID_CHARS));
        }
        int activeCount = Math.min(MAX_ACTIVE_TASKS, Math.max(0, buffer.readVarInt()));
        List<TaskSnapshot> activeTasks = new ArrayList<>(activeCount);
        for (int index = 0; index < activeCount; index++) {
            String taskId = buffer.readUtf(MAX_ID_CHARS);
            int progress = Math.max(0, buffer.readVarInt());
            int required = Math.max(0, buffer.readVarInt());
            String target = buffer.readUtf(MAX_TARGET_CHARS);
            int targetX = buffer.readInt();
            int targetY = buffer.readInt();
            int targetZ = buffer.readInt();
            int targetRadius = Math.max(0, buffer.readVarInt());
            int pointTicks = Math.max(0, buffer.readVarInt());
            List<PointView> points = readPoints(buffer);
            String type = buffer.readUtf(MAX_TYPE_CHARS);
            int traderIndex = buffer.readVarInt();
            int baseMoney = Math.max(0, buffer.readVarInt());
            int repReward = Math.max(0, buffer.readVarInt());
            List<ItemView> items = readItems(buffer);
            activeTasks.add(new TaskSnapshot(taskId, progress, required, target,
                    targetX, targetY, targetZ, targetRadius,
                    points, pointTicks, type, traderIndex, baseMoney, repReward, items));
        }
        int offerCount = Math.min(MAX_OFFERS, Math.max(0, buffer.readVarInt()));
        List<OfferSnapshot> offers = new ArrayList<>(offerCount);
        for (int index = 0; index < offerCount; index++) {
            offers.add(new OfferSnapshot(
                    buffer.readUtf(MAX_ID_CHARS), buffer.readVarInt(), buffer.readUtf(MAX_TYPE_CHARS),
                    buffer.readVarInt(), Math.max(0, buffer.readVarInt()),
                    Math.max(0, buffer.readVarInt()), readItems(buffer)));
        }
        long nextRotationAt = buffer.readLong();
        return new SyncPdaReputationPacket(reputation, completedTasks, activeTasks, offers,
                nextRotationAt, buffer.readLong(), buffer.readVarInt(),
                Math.max(0, buffer.readVarInt()), buffer.readBoolean());
    }

    public static void handle(SyncPdaReputationPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> PdaClient.acceptSync(packet.reputation(), packet.completedTasks(),
                        packet.activeTasks(), packet.offers(), packet.nextRotationAt(),
                        packet.boardRevision(), packet.refreshPrice(), packet.roubles(),
                        packet.refreshAllowed())));
        context.setPacketHandled(true);
    }

    public record TaskSnapshot(String taskId, int progress, int required, String target,
                               int targetX, int targetY, int targetZ, int targetRadius,
                               List<PointView> points, int pointTicks,
                               String type, int traderIndex, int baseMoney, int repReward,
                               List<ItemView> items) {
        public TaskSnapshot(String taskId, int progress, int required, String target,
                            int targetX, int targetY, int targetZ, int targetRadius) {
            this(taskId, progress, required, target, targetX, targetY, targetZ, targetRadius,
                    List.of(), 0, "", -1, 0, 0, List.of());
        }
    }

    public record PointView(int x, int y, int z) {
    }

    public record OfferSnapshot(String offerId, int traderIndex, String type, int tier,
                                int baseMoney, int repReward, List<ItemView> items) {
    }

    /**
     * One reward stack for the client: the trader-catalog id plus count.
     * Display names resolve client-side from the catalog stack so they
     * never degrade to raw translation keys.
     */
    public record ItemView(String catalogId, int count) {
    }
}
