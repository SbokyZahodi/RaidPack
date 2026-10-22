package com.example.examplemod.pda;

import java.util.List;

/** Immutable presentation snapshot of a settled raid, never a source of rewards. */
public record RaidSummary(Outcome outcome, String reason, int questMoney, int cashMoney,
                          int remainingTasks, List<Task> tasks, int ratingBefore, int ratingAfter) {
    public RaidSummary {
        tasks = List.copyOf(tasks);
        ratingBefore = RatingProgression.clamp(ratingBefore);
        ratingAfter = RatingProgression.clamp(ratingAfter);
    }

    public long totalMoney() {
        return (long) questMoney + cashMoney;
    }

    public int totalRating() {
        return ratingAfter - ratingBefore;
    }

    public enum Outcome { EXTRACTED, FAILED, ABORTED }

    /**
     * One completed quest: its title, the issuing faction channel and the
     * rewards actually granted (rating, faction reputation, money, items).
     */
    public record Task(String titleKey, String factionId, int reputationDelta, int ratingDelta,
                       int moneyDelta, List<Item> items) {
        public Task {
            items = List.copyOf(items);
        }
    }

    /** Count is the number of catalog reward bundles, as in the quest offer. */
    public record Item(String catalogId, int count) {
    }

}
