package com.example.examplemod.pda;

/** Shared, game-independent rating thresholds and rank reward multipliers. */
public final class RatingProgression {
    public static final int MAX_RATING = 10_000;
    public static final int MAX_QUEST_FAIL_PENALTY = 100;
    public static final int DEATH_PENALTY = 5;

    public enum Rank {
        NOVICE(0, 1.0D),
        EXPERIENCED(1_000, 1.25D),
        VETERAN(2_000, 1.5D),
        MASTER(4_000, 1.75D),
        LEGEND(6_000, 2.0D);

        private final int threshold;
        private final double moneyMultiplier;

        Rank(int threshold, double moneyMultiplier) {
            this.threshold = threshold;
            this.moneyMultiplier = moneyMultiplier;
        }

        public int threshold() {
            return threshold;
        }

        public double moneyMultiplier() {
            return moneyMultiplier;
        }

        public String titleKey() {
            return "pda.examplemod.rank." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    private RatingProgression() {
    }

    public static int clamp(long rating) {
        return (int) Math.max(0L, Math.min(MAX_RATING, rating));
    }

    public static int changed(int rating, int delta) {
        return clamp((long) clamp(rating) + delta);
    }

    public static Rank rankFor(int rating) {
        int value = clamp(rating);
        Rank result = Rank.NOVICE;
        for (Rank rank : Rank.values()) {
            if (value < rank.threshold()) {
                break;
            }
            result = rank;
        }
        return result;
    }

    /** {@code +1} on promotion, {@code -1} on demotion, {@code 0} while the rank is unchanged. */
    public static int rankDirection(int before, int after) {
        return Integer.compare(rankFor(after).ordinal(), rankFor(before).ordinal());
    }

    /** Preserve earned points from each old contact, without negative reputation debt. */
    public static int fromLegacy(int... reputations) {
        long total = 0;
        for (int reputation : reputations) {
            total += Math.max(0, Math.min(1_000, reputation));
        }
        return clamp(total);
    }

    /** Half of every failed quest's own reward, capped per failed raid. */
    public static int failedQuestsPenalty(int... rewards) {
        long total = 0;
        for (int reward : rewards) {
            total += Math.max(0, reward / 2);
        }
        return (int) Math.min(total, MAX_QUEST_FAIL_PENALTY);
    }
}
