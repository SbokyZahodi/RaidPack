package com.example.examplemod.pda;

/** Shared character ranks, regional ceilings and rating payouts. */
public final class RatingProgression {
    public static final int MAX_RATING = 10_000;
    public static final int T1_CAP = 3_000;
    public static final int MAX_QUEST_FAIL_PENALTY = 100;

    public enum Rank {
        NOVICE(0),
        EXPERIENCED(1_000),
        VETERAN(2_500),
        MASTER(5_000),
        LEGEND(9_000);

        private final int threshold;

        Rank(int threshold) {
            this.threshold = threshold;
        }

        public int threshold() {
            return threshold;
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

    /** Current payout and map preview share the same rounding and ceilings. */
    public static int workDelta(int rating, int base, int tier) {
        int scaled = scaleWork(rating, base, tier);
        return scaled > 0 ? Math.min(scaled, Math.max(0, awardCap(tier) - rating))
                : Math.max(scaled, -rating);
    }

    public static int scaleWork(int rating, int base, int tier) {
        if (tier >= 2) return base;
        int quarters = switch (rankFor(rating)) {
            case NOVICE -> 4;
            case EXPERIENCED -> 2;
            case VETERAN -> 1;
            case MASTER, LEGEND -> 0;
        };
        return (int) (Long.signum(base) * ((Math.abs((long) base) * quarters + 2) / 4));
    }

    static int awardCap(int tier) {
        return tier >= 2 ? MAX_RATING : T1_CAP;
    }

    /** Convert the old scale once, preserving the rank and its relative progress. */
    static int migrate(int oldRating) {
        int value = clamp(oldRating);
        int[] oldBounds = {0, 1_000, 2_000, 4_000, 6_000, MAX_RATING};
        Rank[] ranks = Rank.values();
        for (int index = 0; index < ranks.length; index++) {
            int oldEnd = oldBounds[index + 1];
            if (value >= oldEnd) continue;
            int start = ranks[index].threshold();
            int end = index + 1 < ranks.length ? ranks[index + 1].threshold() : MAX_RATING;
            return start + (value - oldBounds[index]) * (end - start) / (oldEnd - oldBounds[index]);
        }
        return MAX_RATING;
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

    /**
     * A voluntary refusal costs exactly the reputation the contract promised:
     * the character gives up the same reward they would have earned.
     */
    public static int refusedQuestPenalty(int reward) {
        return Math.max(0, reward);
    }
}
