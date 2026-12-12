package com.raidpack.pda;

import com.raidpack.network.SyncRaidHistoryPacket;
import io.netty.buffer.Unpooled;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

/** Pure data and wire checks for the raid archive. No player, world, client or rendering is started. */
public final class RaidArchiveTest {
    public static void main(String[] args) {
        RaidSummary.Task task = new RaidSummary.Task("pda.raidpack.task.artifact_delivery.title",
                "scientists", 20, 27, 1000, List.of(new RaidSummary.Item("medkit", 2)));
        RaidSummary extracted = new RaidSummary(RaidSummary.Outcome.EXTRACTED, "", 2000, 8949, 1,
                List.of(task), 1_980, 2_034, "agroprom");
        RaidSummary failed = new RaidSummary(RaidSummary.Outcome.FAILED, "Вы погибли.", 0, 0, 3,
                List.of(), 2_034, 2_000, "agroprom");
        RaidSummary aborted = new RaidSummary(RaidSummary.Outcome.ABORTED, "Рейд прерван", 0, 0, 1,
                List.of(), 2_000, 2_000, "svalka");

        // Totals accumulate outcome counts, money, rating points and the extraction streak.
        RaidArchiveStats stats = RaidArchiveStats.EMPTY.after(extracted);
        require(stats.raids() == 1 && stats.extracted() == 1, "Extraction must count as a raid");
        require(stats.tasks() == 1, "Completed tasks come from the report");
        require(stats.rating() == 54, "Rating totals follow the global delta, not per contact");
        require(stats.totalMoney() == 10_949L, "Both quest and cash money are counted");
        require(stats.bestMoney() == 10_949L, "The first raid is the best raid");
        require(stats.currentStreak() == 1 && stats.bestStreak() == 1, "Extraction starts a streak");
        require(stats.extractionPercent() == 100, "One of one is a full extraction rate");

        stats = stats.after(failed);
        require(stats.raids() == 2 && stats.failed() == 1, "Failure must count as a raid");
        require(stats.rating() == 20, "A failed raid applies its own rating delta");
        require(stats.currentStreak() == 0, "A failure breaks the streak");
        require(stats.bestStreak() == 1, "The best streak survives a failure");
        require(stats.tasks() == 1, "A failed raid adds no completed tasks");
        require(stats.bestMoney() == 10_949L, "Worse raids do not lower the best raid");
        require(stats.extractionPercent() == 50, "Extraction share rounds to whole percents");

        stats = stats.after(aborted).after(extracted);
        require(stats.raids() == 4 && stats.aborted() == 1, "An abort must count as a raid");
        require(stats.currentStreak() == 1 && stats.bestStreak() == 1, "Streak restarts after a break");
        require(stats.extractionPercent() == 50, "Two of four extractions is half");
        require(stats.after(null).equals(stats), "A missing report must not change the totals");

        // Money beyond int range must stay exact, and negative payouts must not reduce lifetime income.
        RaidArchiveStats huge = RaidArchiveStats.EMPTY
                .after(new RaidSummary(RaidSummary.Outcome.EXTRACTED, "", Integer.MAX_VALUE,
                        Integer.MAX_VALUE, 0, List.of(), 0, 0))
                .after(new RaidSummary(RaidSummary.Outcome.ABORTED, "", -500, -500, 0, List.of(), 0, 0));
        require(huge.totalMoney() == 4_294_967_294L, "Lifetime income must not overflow");

        // Sold loot adds to the lifetime income; raids do not touch the loot counter.
        RaidArchiveStats withLoot = stats.afterLootSale(7_500L);
        require(withLoot.lootMoney() == 7_500L, "A loot sale credits its payout");
        require(withLoot.totalMoney() == stats.totalMoney() + 7_500L,
                "Lifetime income counts quest money, raid cash and sold loot together");
        require(withLoot.raids() == stats.raids(), "A loot sale is not a raid");
        require(stats.after(extracted).lootMoney() == stats.lootMoney(),
                "Settling a raid leaves the loot counter untouched");
        require(stats.afterLootSale(-100L).equals(stats), "A negative payout must not reduce income");
        require(stats.afterLootSale(0L).equals(stats), "A zero payout changes nothing");
        roundTripTotals(withLoot);
        CompoundTag legacy = new CompoundTag();
        legacy.putLong("Quest", 500L);
        require(RaidArchiveStats.load(legacy).lootMoney() == 0L && RaidArchiveStats.load(legacy).totalMoney() == 500L,
                "Old saves without a loot counter degrade to zero sold loot");
        roundTripTotals(stats);
        roundTripTotals(huge);
        roundTripTotals(RaidArchiveStats.EMPTY);
        require(RaidArchiveStats.load(new CompoundTag()).equals(RaidArchiveStats.EMPTY),
                "An absent totals block degrades to empty totals");
        CompoundTag damaged = new CompoundTag();
        damaged.putInt("Raids", -7);
        damaged.putLong("Cash", -1L);
        require(RaidArchiveStats.load(damaged).raids() == 0 && RaidArchiveStats.load(damaged).cashMoney() == 0L,
                "Damaged counters must be clamped instead of trusted");

        // One archived report must survive the save round trip exactly.
        RaidHistoryEntry entry = new RaidHistoryEntry(1_700_000_000_000L, 12_345, extracted, 7_500L);
        RaidHistoryEntry restored = RaidHistoryEntry.load(entry.save());
        require(restored != null, "A saved report must load back");
        require(restored.lootValue() == 7_500L && restored.totalMoney() == 18_449L, "Loot value must survive the archive and add to raid income");
        RaidArchiveStats valued = RaidArchiveStats.EMPTY.after(extracted, 7_500L);
        require(valued.totalMoney() == 18_449L && valued.bestMoney() == 18_449L, "Extracted loot contributes to totals and best raid");
        require(restored.summary().equals(extracted), "The report must survive the archive round trip");
        require(restored.durationTicks() == 12_345, "Raid duration must survive the archive round trip");
        require(restored.settledAtMillis() == 1_700_000_000_000L, "Settlement time must survive the archive round trip");
        require("extracted".equals(restored.outcomeId()), "Outcome id is lower case for lang keys");
        require(RaidHistoryEntry.load(new CompoundTag()) == null, "An empty report must be dropped");
        require(new RaidHistoryEntry(0L, -5, aborted).durationTicks() == 0, "Negative durations clamp to zero");
        require(new RaidHistoryEntry(0L, Integer.MAX_VALUE, aborted).durationTicks()
                        == RaidHistoryEntry.MAX_DURATION_TICKS, "Absurd durations clamp to the maximum");

        CompoundTag unknownOutcome = entry.save();
        unknownOutcome.putString("Outcome", "TELEPORTED");
        require(RaidHistoryEntry.load(unknownOutcome).summary().outcome() == RaidSummary.Outcome.ABORTED,
                "An unknown outcome degrades to an abort instead of breaking the archive");

        CompoundTag untitled = entry.save();
        CompoundTag nameless = new CompoundTag();
        nameless.putInt("Rating", 5);
        untitled.getList("Tasks", 10).add(nameless);
        RaidHistoryEntry trimmed = RaidHistoryEntry.load(untitled);
        require(trimmed != null && trimmed.summary().tasks().size() == 1,
                "A task without a title must be dropped instead of shown blank");

        // Playtime formats in whole hours or tenths of an hour without overflow.
        require("0".equals(RaidArchiveStats.formatPlayTimeHours(-500L)), "Negative playtime clamps to zero");
        require("0".equals(RaidArchiveStats.formatPlayTimeHours(0L)), "Zero playtime shows 0");
        require("0".equals(RaidArchiveStats.formatPlayTimeHours(7_199L)), "Under 6 minutes stays 0");
        require("0.1".equals(RaidArchiveStats.formatPlayTimeHours(7_200L)), "6 minutes is 0.1 hours");
        require("0.5".equals(RaidArchiveStats.formatPlayTimeHours(36_000L)), "30 minutes is 0.5 hours");
        require("1".equals(RaidArchiveStats.formatPlayTimeHours(72_000L)), "Exact hour drops trailing .0");
        require("12.4".equals(RaidArchiveStats.formatPlayTimeHours(12L * 72_000L + 4L * 7_200L)),
                "Hours and tenths format cleanly");
        require("1 250.5".equals(RaidArchiveStats.formatPlayTimeHours(1_250L * 72_000L + 36_000L)),
                "Thousands of hours group cleanly");

        // The snapshot packet must carry newest reports, totals and playtime without drift.
        List<RaidHistoryEntry> entries = new ArrayList<>(List.of(entry,
                new RaidHistoryEntry(1_700_000_060_000L, 6_000, failed),
                new RaidHistoryEntry(1_700_000_120_000L, 0, aborted)));
        SyncRaidHistoryPacket packet = new SyncRaidHistoryPacket(entries, stats, 900_000L);
        entries.clear();
        require(packet.entries().size() == 3, "The packet must own a snapshot of the archive");
        SyncRaidHistoryPacket decoded = roundTripPacket(packet);
        require(decoded.entries().equals(packet.entries()), "Archived reports must survive the wire");
        require(decoded.totals().equals(stats), "Totals must survive the wire");
        require(decoded.playTimeTicks() == 900_000L, "Playtime ticks must survive the wire");
        require(new SyncRaidHistoryPacket(List.of(), stats, -42L).playTimeTicks() == 0L,
                "Negative playtime ticks clamp to zero");
        decodeFails(ProjectYRaidHistory.MAX_ENTRIES + 1, "Oversized archives must be rejected");
        decodeFails(-1, "Negative archive lengths must be rejected");

        // A missing totals block is a valid, empty archive rather than a crash.
        FriendlyByteBuf sparse = new FriendlyByteBuf(Unpooled.buffer());
        try {
            SyncRaidHistoryPacket.encode(new SyncRaidHistoryPacket(List.of(entry), null), sparse);
            SyncRaidHistoryPacket loaded = SyncRaidHistoryPacket.decode(sparse);
            require(loaded.totals().equals(RaidArchiveStats.EMPTY) && loaded.entries().size() == 1
                            && loaded.playTimeTicks() == 0L,
                    "A null totals block must decode as empty totals");
            require(!sparse.isReadable(), "Packet left unread fields");
        } finally {
            sparse.release();
        }
        System.out.println("Raid archive: totals, streaks, caps, NBT round trips and packet bounds passed (no game started).");
    }

    private static void roundTripTotals(RaidArchiveStats stats) {
        require(RaidArchiveStats.load(stats.save()).equals(stats), "Totals round trip changed data");
    }

    private static SyncRaidHistoryPacket roundTripPacket(SyncRaidHistoryPacket packet) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            SyncRaidHistoryPacket.encode(packet, buffer);
            SyncRaidHistoryPacket decoded = SyncRaidHistoryPacket.decode(buffer);
            require(!buffer.isReadable(), "Packet left unread fields");
            return decoded;
        } finally {
            buffer.release();
        }
    }

    private static void decodeFails(int count, String message) {
        FriendlyByteBuf invalid = new FriendlyByteBuf(Unpooled.buffer());
        try {
            invalid.writeVarInt(count);
            try {
                SyncRaidHistoryPacket.decode(invalid);
                throw new AssertionError(message);
            } catch (IllegalArgumentException expected) {
                // Expected data validation, without touching archive state.
            }
        } finally {
            invalid.release();
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
