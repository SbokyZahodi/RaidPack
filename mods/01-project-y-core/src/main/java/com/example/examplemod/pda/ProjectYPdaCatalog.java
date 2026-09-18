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

    public static final String STASH_RAID_ID = "stash_raid";
    public static final String POTERYASHKA_ID = "poteryashka";
    public static final String MUTANT_HUNT_ID = "mutant_hunt";
    public static final String HUNTER_HUNT_ID = "hunter_hunt";
    public static final String ARTIFACT_DELIVERY_ID = "artifact_delivery";
    /** Legacy quest id, kept as an alias so old saves and commands still resolve. */
    public static final String LEGACY_SUPPLY_RUN_ID = "supply_run";

    /** Repeatable tasks; each completion awards both reputation and roubles. */
    public static final List<Task> TASKS = List.of(
            new Task("territory_check", Type.TERRITORY_CHECK, 0, 10, 10_000),
            new Task("squad_hunt", Type.SQUAD_HUNT, 1, 10, 10_000),
            new Task(STASH_RAID_ID, Type.STASH_RAID, 2, 10, 10_000),
            new Task("informant_pda", Type.INFORMANT_EXTRACTION, 3, 10, 10_000),
            new Task(POTERYASHKA_ID, Type.POTERYASHKA, 4, 10, 10_000),
            new Task(ARTIFACT_DELIVERY_ID, Type.ARTIFACT_DELIVERY, 1, 10, 10_000),
            new Task(MUTANT_HUNT_ID, Type.MUTANT_HUNT, 2, 10, 10_000),
            new Task(HUNTER_HUNT_ID, Type.HUNTER_HUNT, 4, 25, 25_000));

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
        if (LEGACY_SUPPLY_RUN_ID.equals(taskId)) {
            taskId = STASH_RAID_ID;
        }
        for (Task task : TASKS) {
            if (task.id().equals(taskId)) {
                return task;
            }
        }
        return null;
    }

    /** Shared title localization key for every offer of the given quest type. */
    public static String titleKey(Type type) {
        if (type == null) {
            return "pda.examplemod.task.unknown.title";
        }
        return switch (type) {
            case TERRITORY_CHECK -> "pda.examplemod.task.territory_check.title";
            case SQUAD_HUNT -> "pda.examplemod.task.squad_hunt.title";
            case STASH_RAID -> "pda.examplemod.task.stash_raid.title";
            case INFORMANT_EXTRACTION -> "pda.examplemod.task.informant_pda.title";
            case POTERYASHKA -> "pda.examplemod.task." + POTERYASHKA_ID + ".title";
            case MUTANT_HUNT -> "pda.examplemod.task." + MUTANT_HUNT_ID + ".title";
            case HUNTER_HUNT -> "pda.examplemod.task." + HUNTER_HUNT_ID + ".title";
            case ARTIFACT_DELIVERY -> "pda.examplemod.task." + ARTIFACT_DELIVERY_ID + ".title";
        };
    }

    /** Shared description localization key for the given quest type. */
    public static String descriptionKey(Type type) {
        if (type == null) {
            return "pda.examplemod.task.unknown.description";
        }
        return switch (type) {
            case TERRITORY_CHECK -> "pda.examplemod.task.territory_check.description";
            case SQUAD_HUNT -> "pda.examplemod.task.squad_hunt.description";
            case STASH_RAID -> "pda.examplemod.task.stash_raid.description";
            case INFORMANT_EXTRACTION -> "pda.examplemod.task.informant_pda.description";
            case POTERYASHKA -> "pda.examplemod.task." + POTERYASHKA_ID + ".description";
            case MUTANT_HUNT -> "pda.examplemod.task." + MUTANT_HUNT_ID + ".description";
            case HUNTER_HUNT -> "pda.examplemod.task." + HUNTER_HUNT_ID + ".description";
            case ARTIFACT_DELIVERY -> "pda.examplemod.task." + ARTIFACT_DELIVERY_ID + ".description";
        };
    }

    /** Parses a quest type name from snapshots/offers; null when unknown. */
    public static Type typeOf(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        try {
            return Type.valueOf(name);
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    public record Trader(String id) {
    }

    public enum Type {
        TERRITORY_CHECK,
        SQUAD_HUNT,
        STASH_RAID,
        INFORMANT_EXTRACTION,
        POTERYASHKA,
        ARTIFACT_DELIVERY,
        MUTANT_HUNT,
        HUNTER_HUNT
    }

    public record Task(String id, Type type, int traderIndex, int reputationReward,
                       int moneyReward) {
    }
}
