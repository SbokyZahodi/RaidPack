package com.example.examplemod.pda;

import java.util.ArrayList;
import java.util.List;

/**
 * Stable server/client identifiers for the first PDA prototype.
 *
 * <p>PDA contacts are grouping channels, not individual people: every offer
 * and accepted quest belongs to one of the four factions below. The old five
 * named contacts survive only as legacy ids so existing world NPCs, saves and
 * quest states keep resolving to the right channel.</p>
 */
public final class ProjectYPdaCatalog {
    /** Every currently playable quest is issued for the Agroprom raid. */
    public static final QuestLocation QUEST_LOCATION = QuestLocation.AGROPROM;

    /** Grouping contacts shown on the PDA Contacts tab, in display order. */
    public static final List<Faction> FACTIONS = List.of(
            new Faction("stalker_channel"),
            new Faction("scientists"),
            new Faction("mercnet"),
            new Faction("trade_association"));

    /** The only faction whose physical base representative trades with the player. */
    public static final String MERCHANT_FACTION_ID = "trade_association";

    public static final String STASH_RAID_ID = "stash_raid";
    public static final String POTERYASHKA_ID = "poteryashka";
    public static final String MUTANT_HUNT_ID = "mutant_hunt";
    public static final String HUNTER_HUNT_ID = "hunter_hunt";
    public static final String ARTIFACT_DELIVERY_ID = "artifact_delivery";
    /** Legacy quest id, kept as an alias so old saves and commands still resolve. */
    public static final String LEGACY_SUPPLY_RUN_ID = "supply_run";

    /** Old named contacts, indexed as they were stored in earlier saves. */
    private static final List<String> LEGACY_TRADER_IDS =
            List.of("centa", "grinch", "umnik", "skif", "voron");
    /** Legacy contact index → current faction index. */
    private static final int[] LEGACY_TRADER_FACTIONS = {3, 0, 1, 0, 2};

    /**
     * Repeatable tasks; each completion awards both rating and roubles.
     * The third column is the issuing faction channel.
     */
    public static final List<Task> TASKS = List.of(
            new Task("territory_check", Type.TERRITORY_CHECK, 0, 15, 10_000),
            new Task("squad_hunt", Type.SQUAD_HUNT, 2, 15, 10_000),
            new Task(STASH_RAID_ID, Type.STASH_RAID, 3, 15, 10_000),
            new Task("informant_pda", Type.INFORMANT_EXTRACTION, 0, 15, 10_000),
            new Task(POTERYASHKA_ID, Type.POTERYASHKA, 0, 15, 10_000),
            new Task(ARTIFACT_DELIVERY_ID, Type.ARTIFACT_DELIVERY, 1, 15, 10_000),
            new Task(MUTANT_HUNT_ID, Type.MUTANT_HUNT, 1, 15, 10_000),
            new Task(HUNTER_HUNT_ID, Type.HUNTER_HUNT, 2, 15, 25_000));

    private ProjectYPdaCatalog() {
    }

    /** Index of a current faction id; {@code -1} when unknown. */
    public static int factionIndex(String factionId) {
        for (int index = 0; index < FACTIONS.size(); index++) {
            if (FACTIONS.get(index).id().equals(factionId)) {
                return index;
            }
        }
        return -1;
    }

    /** Faction id at an index; an empty string for an invalid index. */
    public static String factionId(int factionIndex) {
        return factionIndex >= 0 && factionIndex < FACTIONS.size()
                ? FACTIONS.get(factionIndex).id() : "";
    }

    /** Localization key of the faction name; unknown ids resolve to the fallback channel. */
    public static String factionNameKey(String factionId) {
        int index = factionIndex(factionId);
        return index < 0 ? "pda.examplemod.faction.unknown.name"
                : FACTIONS.get(index).nameKey();
    }

    /** Localization key of the faction role; empty when the id is unknown. */
    public static String factionRoleKey(String factionId) {
        int index = factionIndex(factionId);
        return index < 0 ? "" : FACTIONS.get(index).roleKey();
    }

    public static boolean isMerchantFaction(int factionIndex) {
        return MERCHANT_FACTION_ID.equals(factionId(factionIndex));
    }

    /**
     * Resolves either a current faction id or one of the old named trader ids
     * to a faction index; {@code -1} when neither is known.
     */
    public static int factionIndexForTrader(String traderId) {
        if (traderId == null || traderId.isBlank()) {
            return -1;
        }
        int current = factionIndex(traderId);
        if (current >= 0) {
            return current;
        }
        int legacy = LEGACY_TRADER_IDS.indexOf(traderId);
        return legacy < 0 ? -1 : LEGACY_TRADER_FACTIONS[legacy];
    }

    /** Maps an old stored contact index ({@code centa..voron}) to a faction; {@code -1} when out of range. */
    public static int legacyTraderFactionIndex(int legacyTraderIndex) {
        if (legacyTraderIndex < 0 || legacyTraderIndex >= LEGACY_TRADER_FACTIONS.length) {
            return -1;
        }
        return LEGACY_TRADER_FACTIONS[legacyTraderIndex];
    }

    /** Old named contact ids in their historical storage order. */
    public static List<String> legacyTraderIds() {
        return LEGACY_TRADER_IDS;
    }

    /** Every distinct quest type issued by the given faction, in catalog order. */
    public static List<Type> typesFor(int factionIndex) {
        if (factionIndex < 0 || factionIndex >= FACTIONS.size()) {
            return List.of();
        }
        List<Type> result = new ArrayList<>();
        for (Task task : TASKS) {
            if (task.factionIndex() == factionIndex && !result.contains(task.type())) {
                result.add(task.type());
            }
        }
        return List.copyOf(result);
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
            default -> "pda.examplemod.contract." + type.name().substring("CONTRACT_".length()).toLowerCase(java.util.Locale.ROOT) + ".title";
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
            default -> "pda.examplemod.contract." + type.name().substring("CONTRACT_".length()).toLowerCase(java.util.Locale.ROOT) + ".description";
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

    /** One grouping contact; the PDA resolves name, role and status by its id. */
    public record Faction(String id) {
        public String nameKey() {
            return "pda.examplemod.faction." + id + ".name";
        }

        public String roleKey() {
            return "pda.examplemod.faction." + id + ".role";
        }

        public String statusKey() {
            return "pda.examplemod.faction." + id + ".status";
        }
    }

    public enum Type {
        TERRITORY_CHECK,
        SQUAD_HUNT,
        STASH_RAID,
        INFORMANT_EXTRACTION,
        POTERYASHKA,
        ARTIFACT_DELIVERY,
        MUTANT_HUNT,
        HUNTER_HUNT,
        CONTRACT_MILITARY,
        CONTRACT_BANDITS,
        CONTRACT_WIRE,
        CONTRACT_DOSIMETERS,
        CONTRACT_DOG_TAILS,
        CONTRACT_NPC,
        CONTRACT_ITEMS,
        CONTRACT_CATEGORY,
        CONTRACT_ARTEFACT,
        CONTRACT_MUTANT_PARTS,
        CONTRACT_MUTANT_KILL,
        CONTRACT_ELITE_HUNT,
        CONTRACT_HOTZONE_CASE
    }

    public record Task(String id, Type type, int factionIndex, int ratingReward,
                       int moneyReward) {
    }

    /**
     * Deadline pressure rolled with the board offer and carried into the
     * accepted quest: urgent work must be finished and extracted within one
     * raid, regular work may be carried across up to three raids. Stays
     * independent of the quest type so every objective can come with either
     * deadline.
     */
    public enum Urgency {
        URGENT,
        REGULAR;

        /** Chance-weighted roll interval: one urgent task per this many offers. */
        public static final int URGENT_ROLL_INTERVAL = 3;

        /** Raids granted to finish and extract the quest objective. */
        public int deadlineRaids() {
            return this == URGENT ? 1 : 3;
        }

        /** Rolls a fresh deadline: every third offer becomes urgent. */
        public static Urgency random(net.minecraft.util.RandomSource random) {
            return random.nextInt(URGENT_ROLL_INTERVAL) == 0 ? URGENT : REGULAR;
        }

        /** Rolls a fresh deadline from a plain board RNG (deterministic per rotation). */
        public static Urgency random(java.util.Random random) {
            return random.nextInt(URGENT_ROLL_INTERVAL) == 0 ? URGENT : REGULAR;
        }

        /** Parses an urgency name from stored state or snapshots; null when unknown. */
        public static Urgency byName(String name) {
            if (name == null || name.isBlank()) {
                return null;
            }
            try {
                return valueOf(name);
            } catch (IllegalArgumentException unknown) {
                return null;
            }
        }
    }
}
