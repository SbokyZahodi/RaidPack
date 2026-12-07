package com.example.examplemod.network;

import com.example.examplemod.client.PdaClient;
import com.example.examplemod.pda.FactionReputationData;
import com.example.examplemod.pda.RatingProgression;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Server snapshot for the PDA: global character rating, per-faction
 * reputation, the offer board and the accepted quests.
 */
public record SyncPdaRatingPacket(int rating, List<Integer> factionReputations,
                                  List<String> completedTasks,
                                  List<TaskSnapshot> activeTasks, List<OfferSnapshot> offers,
                                  long nextRotationAt, long boardRevision,
                                  int refreshPrice, int roubles, boolean refreshAllowed) {
    private static final int MAX_COMPLETED_TASKS = 64;
    private static final int MAX_ACTIVE_TASKS = 64;
    private static final int MAX_OFFERS = 32;
    private static final int MAX_FACTIONS = 16;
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

    public SyncPdaRatingPacket(int rating, List<String> completedTasks,
                               List<TaskSnapshot> activeTasks) {
        this(rating, List.of(), completedTasks, activeTasks, List.of(),
                0L, 0L, 20_000, 0, false);
    }

    public static void encode(SyncPdaRatingPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(RatingProgression.clamp(packet.rating()));

        List<Integer> reputations = packet.factionReputations() == null
                ? List.of() : packet.factionReputations();
        int reputationCount = Math.min(MAX_FACTIONS, reputations.size());
        buffer.writeVarInt(reputationCount);
        for (int index = 0; index < reputationCount; index++) {
            Integer value = reputations.get(index);
            buffer.writeVarInt(FactionReputationData.clamp(value == null ? 0 : value));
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
            List<PointView> points = task.points() == null ? List.of() : task.points();
            buffer.writeVarInt(points.size());
            for (PointView point : points) {
                buffer.writeInt(point.x());
                buffer.writeVarInt(point.y());
                buffer.writeInt(point.z());
            }
            writeClampedUtf(buffer, task.type(), MAX_TYPE_CHARS);
            buffer.writeVarInt(task.factionIndex());
            buffer.writeVarInt(Math.max(1, task.tier()));
            buffer.writeVarInt(Math.max(0, task.baseMoney()));
            buffer.writeVarInt(Math.max(0, task.ratingReward()));
            writeClampedUtf(buffer, task.urgency(), MAX_TYPE_CHARS);
            buffer.writeVarInt(Math.max(0, task.raidsLeft()));
            writeItems(buffer, task.items());
            writeClampedUtf(buffer, task.contractTarget(), MAX_ID_CHARS);
        }
        int offerCount = Math.min(MAX_OFFERS, packet.offers().size());
        buffer.writeVarInt(offerCount);
        for (int index = 0; index < offerCount; index++) {
            OfferSnapshot offer = packet.offers().get(index);
            writeClampedUtf(buffer, offer.offerId(), MAX_ID_CHARS);
            buffer.writeVarInt(offer.factionIndex());
            writeClampedUtf(buffer, offer.type(), MAX_TYPE_CHARS);
            buffer.writeVarInt(offer.tier());
            buffer.writeVarInt(Math.max(0, offer.baseMoney()));
            buffer.writeVarInt(Math.max(0, offer.ratingReward()));
            writeClampedUtf(buffer, offer.urgency(), MAX_TYPE_CHARS);
            writeItems(buffer, offer.items());
            buffer.writeVarInt(Math.max(0, offer.refreshPrice()));
            writeClampedUtf(buffer, offer.contractTarget(), MAX_ID_CHARS);
            buffer.writeVarInt(Math.max(0, Math.min(64, offer.required())));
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

    public static SyncPdaRatingPacket decode(FriendlyByteBuf buffer) {
        int rating = RatingProgression.clamp(buffer.readVarInt());

        int reputationCount = Math.max(0, Math.min(MAX_FACTIONS, buffer.readVarInt()));
        List<Integer> factionReputations = new ArrayList<>(reputationCount);
        for (int index = 0; index < reputationCount; index++) {
            factionReputations.add(FactionReputationData.clamp(buffer.readVarInt()));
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
            List<PointView> points = readPoints(buffer);
            String type = buffer.readUtf(MAX_TYPE_CHARS);
            int factionIndex = buffer.readVarInt();
            int tier = Math.max(1, buffer.readVarInt());
            int baseMoney = Math.max(0, buffer.readVarInt());
            int ratingReward = Math.max(0, buffer.readVarInt());
            String urgency = buffer.readUtf(MAX_TYPE_CHARS);
            int raidsLeft = Math.max(0, buffer.readVarInt());
            List<ItemView> items = readItems(buffer);
            String contractTarget = buffer.readUtf(MAX_ID_CHARS);
            activeTasks.add(new TaskSnapshot(taskId, progress, required, target,
                    targetX, targetY, targetZ, targetRadius,
                    points, type, factionIndex, tier, baseMoney, ratingReward,
                    urgency, raidsLeft, items, contractTarget));
        }
        int offerCount = Math.min(MAX_OFFERS, Math.max(0, buffer.readVarInt()));
        List<OfferSnapshot> offers = new ArrayList<>(offerCount);
        for (int index = 0; index < offerCount; index++) {
            offers.add(new OfferSnapshot(
                    buffer.readUtf(MAX_ID_CHARS), buffer.readVarInt(), buffer.readUtf(MAX_TYPE_CHARS),
                    buffer.readVarInt(), Math.max(0, buffer.readVarInt()),
                    Math.max(0, buffer.readVarInt()), buffer.readUtf(MAX_TYPE_CHARS), readItems(buffer),
                    Math.max(0, buffer.readVarInt()), buffer.readUtf(MAX_ID_CHARS),
                    Math.max(0, Math.min(64, buffer.readVarInt()))));
        }
        long nextRotationAt = buffer.readLong();
        return new SyncPdaRatingPacket(rating, List.copyOf(factionReputations),
                completedTasks, activeTasks, offers,
                nextRotationAt, buffer.readLong(), buffer.readVarInt(),
                Math.max(0, buffer.readVarInt()), buffer.readBoolean());
    }

    public static void handle(SyncPdaRatingPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> PdaClient.acceptSync(packet.rating(),
                        packet.factionReputations(), packet.completedTasks(),
                        packet.activeTasks(), packet.offers(), packet.nextRotationAt(),
                        packet.boardRevision(), packet.refreshPrice(), packet.roubles(),
                        packet.refreshAllowed())));
        context.setPacketHandled(true);
    }

    public record TaskSnapshot(String taskId, int progress, int required, String target,
                               int targetX, int targetY, int targetZ, int targetRadius,
                               List<PointView> points,
                               String type, int factionIndex, int tier, int baseMoney, int ratingReward,
                               String urgency, int raidsLeft,
                               List<ItemView> items, String contractTarget) {
        public TaskSnapshot(String taskId, int progress, int required, String target,
                            int targetX, int targetY, int targetZ, int targetRadius,
                            List<PointView> points, String type, int factionIndex, int tier,
                            int baseMoney, int ratingReward, String urgency, int raidsLeft, List<ItemView> items) {
            this(taskId, progress, required, target, targetX, targetY, targetZ, targetRadius, points,
                    type, factionIndex, tier, baseMoney, ratingReward, urgency, raidsLeft, items,
                    com.example.examplemod.pda.ContractRules.legacy(
                            com.example.examplemod.pda.ProjectYPdaCatalog.typeOf(type)).targetId());
        }
        public TaskSnapshot(String taskId, int progress, int required, String target,
                            int targetX, int targetY, int targetZ, int targetRadius) {
            this(taskId, progress, required, target, targetX, targetY, targetZ, targetRadius,
                    List.of(), "", -1, 1, 0, 0, "", 0, List.of(), "");
        }
    }

    public record PointView(int x, int y, int z) {
    }

    public record OfferSnapshot(String offerId, int factionIndex, String type, int tier,
                                int baseMoney, int ratingReward, String urgency,
                                List<ItemView> items, int refreshPrice, String contractTarget, int required) {
        public OfferSnapshot(String offerId, int factionIndex, String type, int tier, int baseMoney,
                             int ratingReward, String urgency, List<ItemView> items, int refreshPrice) {
            this(offerId, factionIndex, type, tier, baseMoney, ratingReward, urgency, items, refreshPrice,
                    com.example.examplemod.pda.ContractRules.legacy(com.example.examplemod.pda.ProjectYPdaCatalog.typeOf(type)).targetId(),
                    com.example.examplemod.pda.ContractRules.legacy(com.example.examplemod.pda.ProjectYPdaCatalog.typeOf(type)).required());
        }
        public OfferSnapshot(String offerId, int factionIndex, String type, int tier,
                             int baseMoney, int ratingReward, String urgency, List<ItemView> items) {
            this(offerId, factionIndex, type, tier, baseMoney, ratingReward, urgency, items,
                    com.example.examplemod.pda.OfferEconomy.refreshPriceFor(0));
        }
    }

    /**
     * One reward stack for the client: the trader-catalog id plus count.
     * Display names resolve client-side from the catalog stack so they
     * never degrade to raw translation keys.
     */
    public record ItemView(String catalogId, int count) {
    }
}
