package com.example.examplemod.pda;

import java.util.List;

/** Immutable presentation snapshot of a settled raid, never a source of rewards. */
public record RaidSummary(Outcome outcome, String reason, int questMoney, int cashMoney,
                          int remainingTasks, List<Task> tasks, List<Reputation> reputation) {
    public RaidSummary {
        tasks = List.copyOf(tasks);
        reputation = List.copyOf(reputation);
    }

    public long totalMoney() {
        return (long) questMoney + cashMoney;
    }

    public int totalReputation() {
        return reputation.stream().mapToInt(Reputation::delta).sum();
    }

    public enum Outcome { EXTRACTED, FAILED, ABORTED }

    public record Task(String titleKey, String traderId, int reputationDelta, int moneyDelta,
                       List<Item> items) {
        public Task {
            items = List.copyOf(items);
        }
    }

    /** Count is the number of catalog reward bundles, as in the quest offer. */
    public record Item(String catalogId, int count) {
    }

    public record Reputation(String traderId, int delta) {
    }
}
