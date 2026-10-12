package com.example.examplemod.network;

import com.example.examplemod.client.TaskNotificationClient;
import com.example.examplemod.pda.RaidSummary;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** One server snapshot replaces the burst of task/cash notifications at raid settlement. */
public record ShowRaidSummaryPacket(RaidSummary summary) {
    private static final int MAX_TASKS = 4096;
    private static final int MAX_ITEMS = 8;
    private static final int MAX_CONTACTS = 16;

    public static void encode(ShowRaidSummaryPacket packet, FriendlyByteBuf buffer) {
        RaidSummary summary = packet.summary();
        buffer.writeEnum(summary.outcome());
        buffer.writeUtf(summary.reason(), 256);
        buffer.writeVarInt(summary.questMoney());
        buffer.writeVarInt(summary.cashMoney());
        buffer.writeVarInt(summary.remainingTasks());
        writeCount(buffer, summary.tasks().size(), MAX_TASKS);
        for (var task : summary.tasks()) {
            buffer.writeUtf(task.titleKey(), 96);
            buffer.writeUtf(task.traderId(), 64);
            buffer.writeVarInt(task.reputationDelta());
            buffer.writeVarInt(task.moneyDelta());
            writeCount(buffer, task.items().size(), MAX_ITEMS);
            for (var item : task.items()) {
                buffer.writeUtf(item.catalogId(), 64);
                buffer.writeVarInt(item.count());
            }
        }
        writeCount(buffer, summary.reputation().size(), MAX_CONTACTS);
        for (var reputation : summary.reputation()) {
            buffer.writeUtf(reputation.traderId(), 64);
            buffer.writeVarInt(reputation.delta());
        }
    }

    public static ShowRaidSummaryPacket decode(FriendlyByteBuf buffer) {
        var outcome = buffer.readEnum(RaidSummary.Outcome.class);
        String reason = buffer.readUtf(256);
        int questMoney = nonNegative(buffer.readVarInt());
        int cashMoney = nonNegative(buffer.readVarInt());
        int remainingTasks = nonNegative(buffer.readVarInt());
        int taskCount = readCount(buffer, MAX_TASKS);
        List<RaidSummary.Task> tasks = new ArrayList<>(taskCount);
        for (int taskIndex = 0; taskIndex < taskCount; taskIndex++) {
            String title = buffer.readUtf(96);
            String trader = buffer.readUtf(64);
            int reputation = buffer.readVarInt();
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
            tasks.add(new RaidSummary.Task(title, trader, reputation, money, items));
        }
        int contactCount = readCount(buffer, MAX_CONTACTS);
        List<RaidSummary.Reputation> reputation = new ArrayList<>(contactCount);
        for (int index = 0; index < contactCount; index++) {
            reputation.add(new RaidSummary.Reputation(buffer.readUtf(64), buffer.readVarInt()));
        }
        return new ShowRaidSummaryPacket(new RaidSummary(outcome, reason, questMoney, cashMoney,
                remainingTasks, tasks, reputation));
    }

    private static int nonNegative(int value) {
        if (value < 0) {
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
                Dist.CLIENT, () -> () -> TaskNotificationClient.showRaidSummary(packet.summary())));
        context.setPacketHandled(true);
    }
}
