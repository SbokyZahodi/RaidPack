package com.raidpack.pda;

import java.util.List;
import net.minecraft.network.chat.Component;

/** Immutable presentation snapshot of a settled raid, never a source of rewards. */
public record RaidSummary(Outcome outcome, String reason, int questMoney, int cashMoney,
                          int remainingTasks, List<Task> tasks, int ratingBefore, int ratingAfter,
                          String locationId) {
    public static final int MAX_REASON_LENGTH = 4096;
    private static final String COMPONENT_REASON_PREFIX = "component:";

    /** Keep translation keys until the client's language is known; old text remains readable. */
    public static String encodeReason(Component reason) {
        String encoded = COMPONENT_REASON_PREFIX + Component.Serializer.toJson(reason);
        if (encoded.length() <= MAX_REASON_LENGTH) return encoded;
        String plain = reason.getString();
        return plain.substring(0, Math.min(plain.length(), MAX_REASON_LENGTH));
    }

    public Component reasonComponent() {
        return decodeStoredReason(reason);
    }

    /** Decode a stored result/reason string: component-encoded values keep their keys, legacy text stays readable. */
    public static Component decodeStoredReason(String stored) {
        if (stored == null || stored.isBlank()) return Component.empty();
        if (stored.startsWith(COMPONENT_REASON_PREFIX)) {
            try {
                Component decoded = Component.Serializer.fromJson(stored.substring(COMPONENT_REASON_PREFIX.length()));
                if (decoded != null) return decoded;
            } catch (RuntimeException ignored) {
                // Corrupt or legacy data must not prevent the reader from opening.
            }
        }
        return Component.literal(stored);
    }

    public RaidSummary(Outcome outcome, String reason, int questMoney, int cashMoney,
                       int remainingTasks, List<Task> tasks, int ratingBefore, int ratingAfter) {
        this(outcome, reason, questMoney, cashMoney, remainingTasks, tasks, ratingBefore, ratingAfter, "agroprom");
    }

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
