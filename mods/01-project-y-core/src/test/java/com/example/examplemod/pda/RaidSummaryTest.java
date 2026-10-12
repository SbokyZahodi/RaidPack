package com.example.examplemod.pda;

import com.example.examplemod.network.ShowRaidSummaryPacket;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

/** Pure data and wire checks. No player, world, client, game or rendering is started. */
public final class RaidSummaryTest {
    public static void main(String[] args) {
        var task = new RaidSummary.Task("pda.examplemod.task.artifact_delivery.title", "grinch", 27,
                1000, List.of(new RaidSummary.Item("bandage", 2)));
        List<RaidSummary.Task> tasks = new ArrayList<>(List.of(task, task));
        var summary = new RaidSummary(RaidSummary.Outcome.EXTRACTED, "", 2000, 8949, 1,
                tasks, List.of(new RaidSummary.Reputation("grinch", 54)));
        tasks.clear();
        require(summary.tasks().size() == 2, "Summary must own a snapshot of task results");
        require(summary.totalMoney() == 10949, "Cash and quest money must be included exactly once");
        require(summary.totalReputation() == 54, "Reputation is per contact, not per notification");
        roundTrip(summary);
        roundTrip(new RaidSummary(RaidSummary.Outcome.EXTRACTED, "", 0, 0, 0, List.of(), List.of()));
        roundTrip(new RaidSummary(RaidSummary.Outcome.FAILED, "Вы погибли. Снаряжение рейда потеряно.",
                0, 0, 3, List.of(), List.of(new RaidSummary.Reputation("centa", -5),
                new RaidSummary.Reputation("voron", -10))));
        roundTrip(new RaidSummary(RaidSummary.Outcome.ABORTED, "Рейд прерван", 0, 0, 1,
                List.of(), List.of()));
        var large = new RaidSummary(RaidSummary.Outcome.EXTRACTED, "", Integer.MAX_VALUE,
                Integer.MAX_VALUE, 0, List.of(), List.of());
        require(large.totalMoney() == 4294967294L, "Display totals must not overflow");
        roundTrip(large);
        var many = new RaidSummary(RaidSummary.Outcome.EXTRACTED, "", 100, 0, 0,
                java.util.Collections.nCopies(64, task), summary.reputation());
        roundTrip(many);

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
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            ShowRaidSummaryPacket.encode(new ShowRaidSummaryPacket(summary), buffer);
            require(ShowRaidSummaryPacket.decode(buffer).summary().equals(summary), "Summary wire round trip changed data");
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
