package com.raidpack.pda;

import com.raidpack.network.ShowRaidSummaryPacket;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

/** Pure data and wire checks. No player, world, client, game or rendering is started. */
public final class RaidSummaryTest {
    public static void main(String[] args) {
        var task = new RaidSummary.Task("pda.raidpack.task.artifact_delivery.title", "scientists",
                20, 27, 1000, List.of(new RaidSummary.Item("medkit", 2)));
        List<RaidSummary.Task> tasks = new ArrayList<>(List.of(task, task));
        var summary = new RaidSummary(RaidSummary.Outcome.EXTRACTED, "", 2000, 8949, 1,
                tasks, 1_980, 2_034);
        tasks.clear();
        require(summary.tasks().size() == 2, "Summary must own a snapshot of task results");
        require(summary.totalMoney() == 10949, "Cash and quest money must be included exactly once");
        require(summary.totalRating() == 54, "Global rating is counted once, not per contact");
        roundTrip(summary);
        roundTrip(summary, 7_500L);
        roundTrip(new RaidSummary(RaidSummary.Outcome.EXTRACTED, "", 0, 0, 0,
                List.of(), 0, 0, "svalka"));
        roundTrip(new RaidSummary(RaidSummary.Outcome.EXTRACTED, "", 0, 0, 0, List.of(), 0, 0));
        roundTrip(new RaidSummary(RaidSummary.Outcome.FAILED, "Вы погибли. Снаряжение рейда потеряно.",
                0, 0, 3, List.of(), 5, 0));
        var deathMessage = net.minecraft.network.chat.Component.translatable("death.attack.arrow",
                net.minecraft.network.chat.Component.literal("Stalker"),
                net.minecraft.network.chat.Component.literal("Bandit"));
        var death = new RaidSummary(RaidSummary.Outcome.FAILED, RaidSummary.encodeReason(deathMessage),
                0, 0, 3, List.of(), 52, 0);
        require(death.reasonComponent().equals(deathMessage),
                "Death cause must retain translation keys and killer arguments for the client language");
        roundTrip(death);
        var archivedDeath = RaidHistoryEntry.load(new RaidHistoryEntry(1234L, 100, death).save());
        require(archivedDeath != null && archivedDeath.summary().reasonComponent().equals(deathMessage),
                "Death cause must survive archive persistence and respawn storage");
        require(new RaidSummary(RaidSummary.Outcome.FAILED, "Old cause", 0, 0, 0, List.of(), 0, 0)
                        .reasonComponent().getString().equals("Old cause"),
                "Legacy plain-text reasons must stay readable");
        String longReason = RaidSummary.encodeReason(net.minecraft.network.chat.Component.literal("x".repeat(5000)));
        require(longReason.length() <= RaidSummary.MAX_REASON_LENGTH,
                "A long custom damage message must not overflow the settlement packet");
        roundTrip(new RaidSummary(RaidSummary.Outcome.ABORTED, "Рейд прерван", 0, 0, 1,
                List.of(), 0, 0));
        var large = new RaidSummary(RaidSummary.Outcome.EXTRACTED, "", Integer.MAX_VALUE,
                Integer.MAX_VALUE, 0, List.of(), 0, 0);
        require(large.totalMoney() == 4294967294L, "Display totals must not overflow");
        roundTrip(large);
        var many = new RaidSummary(RaidSummary.Outcome.EXTRACTED, "", 100, 0, 0,
                java.util.Collections.nCopies(64, task), summary.ratingBefore(), summary.ratingAfter());
        roundTrip(many);

        var capped = new RaidSummary(RaidSummary.Outcome.EXTRACTED, "", 500, 0, 0,
                List.of(new RaidSummary.Task(task.titleKey(), task.factionId(), 0, 5, 500,
                        task.items())),
                9_995, 10_000);
        require(capped.totalRating() == 5, "Summary must show actual earned points at rating cap");
        require(capped.tasks().get(0).factionId().equals("scientists"),
                "Summary keeps the issuing faction id");
        require(capped.tasks().get(0).reputationDelta() == 0,
                "Capped faction reputation reports zero earned points");
        roundTrip(capped);

        // A malformed length must be rejected, not truncated while leaving unread entries.
        FriendlyByteBuf invalid = new FriendlyByteBuf(Unpooled.buffer());
        try {
            invalid.writeEnum(RaidSummary.Outcome.EXTRACTED);
            invalid.writeUtf("");
            invalid.writeVarInt(0);
            invalid.writeVarInt(0);
            invalid.writeVarInt(0);
            invalid.writeVarInt(4097);
            try {
                ShowRaidSummaryPacket.decode(invalid);
                throw new AssertionError("Oversized task count accepted");
            } catch (IllegalArgumentException expected) {
                // Expected data validation, without touching reward state.
            }
        } finally {
            invalid.release();
        }
        System.out.println("Raid summary: snapshots, totals, empty/failure/abort/64-task wire round trips and bounds passed (no game started).");
    }

    private static void roundTrip(RaidSummary summary) {
        roundTrip(summary, 0L);
    }

    private static void roundTrip(RaidSummary summary, long lootValue) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            ShowRaidSummaryPacket.encode(new ShowRaidSummaryPacket(summary, lootValue), buffer);
            ShowRaidSummaryPacket decoded = ShowRaidSummaryPacket.decode(buffer);
            require(decoded.summary().equals(summary), "Summary wire round trip changed data");
            require(decoded.lootValue() == Math.max(0L, lootValue), "Summary loot value wire round trip changed data");
            require(!buffer.isReadable(), "Packet left unread fields");
        } finally {
            buffer.release();
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
