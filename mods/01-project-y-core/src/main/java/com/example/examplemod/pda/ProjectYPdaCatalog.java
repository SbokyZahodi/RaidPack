package com.example.examplemod.pda;

import java.util.List;

/** Stable server/client identifiers for the first PDA prototype. */
public final class ProjectYPdaCatalog {
    public static final int MIN_REPUTATION = -100;
    public static final int MAX_REPUTATION = 1_000;
    public static final int FAILED_RAID_PENALTY = 10;

    public static final List<Trader> TRADERS = List.of(
            new Trader("centa"),
            new Trader("grinch"),
            new Trader("umnik"),
            new Trader("skif"),
            new Trader("voron"));

    /** Repeatable tasks; each completion awards both reputation and roubles. */
    public static final List<Task> TASKS = List.of(
            new Task("territory_check", Type.TERRITORY_CHECK, 0, 10, 10_000),
            new Task("squad_hunt", Type.SQUAD_HUNT, 1, 10, 10_000),
            new Task("supply_run", Type.SUPPLY_DELIVERY, 2, 10, 10_000),
            new Task("informant_pda", Type.INFORMANT_EXTRACTION, 3, 10, 10_000));

    private ProjectYPdaCatalog() {
    }

    public static int traderIndex(String traderId) {
        for (int index = 0; index < TRADERS.size(); index++) {
            if (TRADERS.get(index).id().equals(traderId)) {
                return index;
            }
        }
        return -1;
    }

    public static Task task(String taskId) {
        for (Task task : TASKS) {
            if (task.id().equals(taskId)) {
                return task;
            }
        }
        return null;
    }

    public record Trader(String id) {
    }

    public enum Type {
        TERRITORY_CHECK,
        SQUAD_HUNT,
        SUPPLY_DELIVERY,
        INFORMANT_EXTRACTION
    }

    public record Task(String id, Type type, int traderIndex, int reputationReward,
                       int moneyReward) {
    }
}
