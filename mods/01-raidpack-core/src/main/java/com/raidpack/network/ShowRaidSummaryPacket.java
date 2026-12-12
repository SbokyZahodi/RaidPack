package com.raidpack.network;

import com.raidpack.client.TaskNotificationClient;
import com.raidpack.pda.RaidSummary;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** One server snapshot replaces the burst of task/cash notifications at raid settlement. */
public record ShowRaidSummaryPacket(RaidSummary summary, long lootValue) {
    private static final int MAX_TASKS = 4096;
    private static final int MAX_ITEMS = 8;

    public ShowRaidSummaryPacket(RaidSummary summary) {
        this(summary, 0L);
    }

    public ShowRaidSummaryPacket {
        lootValue = Math.max(0L, lootValue);
    }

    public static void encode(ShowRaidSummaryPacket packet, FriendlyByteBuf buffer) {
        RaidSummary summary = packet.summary();
        buffer.writeEnum(summary.outcome());
        buffer.writeUtf(summary.reason(), RaidSummary.MAX_REASON_LENGTH);
        buffer.writeVarInt(summary.questMoney());
        buffer.writeVarInt(summary.cashMoney());
        buffer.writeVarInt(summary.remainingTasks());
        writeCount(buffer, summary.tasks().size(), MAX_TASKS);
        for (var task : summary.tasks()) {
            buffer.writeUtf(task.titleKey(), 96);
            buffer.writeUtf(task.factionId(), 64);
            buffer.writeVarInt(task.reputationDelta());
            buffer.writeVarInt(task.ratingDelta());
            buffer.writeVarInt(task.moneyDelta());
            writeCount(buffer, task.items().size(), MAX_ITEMS);
            for (var item : task.items()) {
                buffer.writeUtf(item.catalogId(), 64);
                buffer.writeVarInt(item.count());
            }
        }
        buffer.writeVarInt(summary.ratingBefore());
        buffer.writeVarInt(summary.ratingAfter());
        buffer.writeUtf(summary.locationId(), 32);
        buffer.writeVarLong(packet.lootValue());
    }

    public static ShowRaidSummaryPacket decode(FriendlyByteBuf buffer) {
        var outcome = buffer.readEnum(RaidSummary.Outcome.class);
        String reason = buffer.readUtf(RaidSummary.MAX_REASON_LENGTH);
        int questMoney = nonNegative(buffer.readVarInt());
        int cashMoney = nonNegative(buffer.readVarInt());
        int remainingTasks = nonNegative(buffer.readVarInt());
        int taskCount = readCount(buffer, MAX_TASKS);
        List<RaidSummary.Task> tasks = new ArrayList<>(taskCount);
        for (int taskIndex = 0; taskIndex < taskCount; taskIndex++) {
            String title = buffer.readUtf(96);
            String factionId = buffer.readUtf(64);
            int reputation = buffer.readVarInt();
            int rating = buffer.readVarInt();
            int money = nonNegative(buffer.readVarInt());
            int itemCount = readCount(buffer, MAX_ITEMS);
            List<RaidSummary.Item> items = new ArrayList<>(itemCount);
            for (int itemIndex = 0; itemIndex < itemCount; itemIndex++) {
                String catalogId = buffer.readUtf(64);
                int count = buffer.readVarInt();
                if (count <= 0) {
                    throw new IllegalArgumentException("Invalid raid reward count");
                }
                items.add(new RaidSummary.Item(catalogId, count));
            }
            tasks.add(new RaidSummary.Task(title, factionId, reputation, rating, money, items));
        }
        return new ShowRaidSummaryPacket(new RaidSummary(outcome, reason, questMoney, cashMoney,
                remainingTasks, tasks, buffer.readVarInt(), buffer.readVarInt(), buffer.readUtf(32)),
                nonNegative(buffer.readVarLong()));
    }

    private static int nonNegative(int value) {
        if (value < 0) {
            throw new IllegalArgumentException("Negative raid summary amount");
        }
        return value;
    }

    private static long nonNegative(long value) {
        if (value < 0L) {
            throw new IllegalArgumentException("Negative raid summary amount");
        }
        return value;
    }

    private static void writeCount(FriendlyByteBuf buffer, int count, int max) {
        if (count < 0 || count > max) {
            throw new IllegalArgumentException("Raid summary list exceeds limit");
        }
        buffer.writeVarInt(count);
    }

    private static int readCount(FriendlyByteBuf buffer, int max) {
        int count = buffer.readVarInt();
        if (count < 0 || count > max) {
            throw new IllegalArgumentException("Invalid raid summary list length");
        }
        return count;
    }

    public static void handle(ShowRaidSummaryPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> TaskNotificationClient.showRaidSummary(packet.summary(), packet.lootValue())));
        context.setPacketHandled(true);
    }
}
