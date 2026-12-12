package com.raidpack.pda;

import net.minecraft.nbt.CompoundTag;

/**
 * Lifetime aggregate of a player's settled raids. The totals live next to the
 * detailed archive, so they stay complete after the oldest reports are trimmed.
 */
public record RaidArchiveStats(int raids, int extracted, int failed, int aborted,
                               long questMoney, long cashMoney, long lootMoney, int rating, int tasks,
                               long bestMoney, int currentStreak, int bestStreak) {
    public static final RaidArchiveStats EMPTY = new RaidArchiveStats(0, 0, 0, 0,
            0L, 0L, 0L, 0, 0, 0L, 0, 0);
    /** Ticks in one tenth of a real-time hour (6 minutes at 20 TPS). */
    public static final long TICKS_PER_TENTH_HOUR = 7_200L;

    /** Formats played ticks as hours (e.g. "0", "0.5", "12", "12.4", "1 250.5"). */
    public static String formatPlayTimeHours(long ticks) {
        long tenths = Math.max(0L, ticks) / TICKS_PER_TENTH_HOUR;
        long whole = tenths / 10L;
        long frac = tenths % 10L;
        String hours = formatGrouped(whole);
        return frac == 0L ? hours : hours + "." + frac;
    }

    private static String formatGrouped(long value) {
        String digits = Long.toString(value);
        StringBuilder result = new StringBuilder();
        int head = digits.length() % 3;
        if (head == 0) {
            head = 3;
        }
        result.append(digits, 0, head);
        for (int index = head; index < digits.length(); index += 3) {
            result.append(' ').append(digits, index, index + 3);
        }
        return result.toString();
    }

    public long totalMoney() {
        return questMoney + cashMoney + lootMoney;
    }

    /** Share of raids that ended with a successful extraction, in whole percents. */
    public int extractionPercent() {
        return raids <= 0 ? 0 : Math.round(extracted * 100.0F / raids);
    }

    /** Adds one settled report; only an extraction extends the extraction streak. */
    public RaidArchiveStats after(RaidSummary summary) {
        return after(summary, 0L);
    }

    public RaidArchiveStats after(RaidSummary summary, long lootValue) {
        if (summary == null) {
            return this;
        }
        boolean extractedNow = summary.outcome() == RaidSummary.Outcome.EXTRACTED;
        int nextExtracted = extracted + (extractedNow ? 1 : 0);
        int nextFailed = failed + (summary.outcome() == RaidSummary.Outcome.FAILED ? 1 : 0);
        int nextAborted = aborted + (summary.outcome() == RaidSummary.Outcome.ABORTED ? 1 : 0);
        int nextStreak = extractedNow ? currentStreak + 1 : 0;
        return new RaidArchiveStats(raids + 1, nextExtracted, nextFailed, nextAborted,
                questMoney + Math.max(0, summary.questMoney()),
                cashMoney + Math.max(0, summary.cashMoney()),
                lootMoney + Math.max(0L, lootValue),
                rating + summary.totalRating(),
                tasks + summary.tasks().size(),
                Math.max(bestMoney, summary.totalMoney() + Math.max(0L, lootValue)),
                nextStreak, Math.max(bestStreak, nextStreak));
    }

    /** Credits a fence payout for sold loot into the lifetime income. */
    public RaidArchiveStats afterLootSale(long payout) {
        if (payout <= 0) {
            return this;
        }
        return new RaidArchiveStats(raids, extracted, failed, aborted,
                questMoney, cashMoney, lootMoney + payout, rating, tasks,
                bestMoney, currentStreak, bestStreak);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Raids", raids);
        tag.putInt("Extracted", extracted);
        tag.putInt("Failed", failed);
        tag.putInt("Aborted", aborted);
        tag.putLong("Quest", questMoney);
        tag.putLong("Cash", cashMoney);
        tag.putLong("Loot", lootMoney);
        tag.putInt("Rating", rating);
        tag.putInt("Tasks", tasks);
        tag.putLong("BestMoney", bestMoney);
        tag.putInt("Streak", currentStreak);
        tag.putInt("BestStreak", bestStreak);
        return tag;
    }

    /** Tolerant reader: a damaged or missing block degrades to zeroed totals. */
    public static RaidArchiveStats load(CompoundTag tag) {
        if (tag == null || tag.isEmpty()) {
            return EMPTY;
        }
        return new RaidArchiveStats(
                Math.max(0, tag.getInt("Raids")),
                Math.max(0, tag.getInt("Extracted")),
                Math.max(0, tag.getInt("Failed")),
                Math.max(0, tag.getInt("Aborted")),
                Math.max(0L, tag.getLong("Quest")),
                Math.max(0L, tag.getLong("Cash")),
                Math.max(0L, tag.getLong("Loot")),
                tag.getInt("Rating"),
                Math.max(0, tag.getInt("Tasks")),
                Math.max(0L, tag.getLong("BestMoney")),
                Math.max(0, tag.getInt("Streak")),
                Math.max(0, tag.getInt("BestStreak")));
    }
}
