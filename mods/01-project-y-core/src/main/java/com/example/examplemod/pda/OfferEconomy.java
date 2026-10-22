package com.example.examplemod.pda;

/**
 * Pure numbers for the contact offer board. No Minecraft dependencies on
 * purpose, so the economy stays unit-testable without bootstrapping Forge.
 *
 * <p>Money scales with the character's current rank. Rating and item
 * rewards remain flat, so rank cannot multiply its own progression.</p>
 */
public final class OfferEconomy {
    /** Real-time board rotation interval shared by every player. */
    public static final long ROTATION_MILLIS = 30L * 60L * 1000L;
    public static final int REFRESH_PRICE_STEP = 10_000;
    public static final int MAX_REFRESH_PRICE = 30_000;
    public static final int MAX_OFFERS_PER_FACTION = 2;
    public static final int MAX_REWARD_ITEMS = 5;
    public static final int MIN_RATING_REWARD = 20;
    public static final int MAX_RATING_REWARD = 50;
    /** Pure-money quests roll here; quests with items pay symbolic money. */
    public static final int MIN_MONEY = 5_000;
    public static final int MAX_MONEY = 20_000;
    public static final int MIN_LOW_MONEY = 500;
    public static final int MAX_LOW_MONEY = 2_000;
    /** Relative roll weight of a routine quest type. */
    public static final int DEFAULT_TYPE_WEIGHT = 8;
    /** The elite hunter hunt is deliberately rarer than routine work. */
    public static final int HUNTER_HUNT_WEIGHT = 2;

    private OfferEconomy() {
    }

    /** Paid rerolls get more expensive until the next raid ends, capped at 30k. */
    public static int refreshPriceFor(int paidRefreshes) {
        int maxSteps = MAX_REFRESH_PRICE / REFRESH_PRICE_STEP - 1;
        return REFRESH_PRICE_STEP * (1 + Math.max(0, Math.min(maxSteps, paidRefreshes)));
    }

    /**
     * Offer type for one faction from a uniform {@code [0, 1)} roll. Every
     * faction only issues its own thematic work; routine types share the
     * default weight, and the elite hunter hunt is rolled less often so a
     * dangerous apex predator does not dominate the MercNET channel.
     */
    public static ProjectYPdaCatalog.Type typeFor(int factionIndex, float roll) {
        java.util.List<ProjectYPdaCatalog.Type> types =
                ProjectYPdaCatalog.typesFor(factionIndex);
        if (types.isEmpty()) {
            return null;
        }
        int total = 0;
        for (ProjectYPdaCatalog.Type type : types) {
            total += typeWeight(type);
        }
        float clamped = Math.max(0.0F, Math.min(0.9999F, roll));
        int pick = (int) (clamped * total);
        for (ProjectYPdaCatalog.Type type : types) {
            pick -= typeWeight(type);
            if (pick < 0) {
                return type;
            }
        }
        return types.get(types.size() - 1);
    }

    private static int typeWeight(ProjectYPdaCatalog.Type type) {
        return type == ProjectYPdaCatalog.Type.HUNTER_HUNT
                ? HUNTER_HUNT_WEIGHT : DEFAULT_TYPE_WEIGHT;
    }

    /**
     * Money base for a pure-money quest from a uniform {@code [0, 1)} roll:
     * {@code 5 000..20 000} in steps of 500.
     */
    public static int moneyBaseFor(float roll) {
        float clamped = Math.max(0.0F, Math.min(0.9999F, roll));
        return MIN_MONEY + (int) (clamped * 31.0F) * 500;
    }

    /**
     * Symbolic money base for a quest that also pays items:
     * {@code 500..2 000} in steps of 500.
     */
    public static int lowMoneyFor(float roll) {
        float clamped = Math.max(0.0F, Math.min(0.9999F, roll));
        return MIN_LOW_MONEY + (int) (clamped * 4.0F) * 500;
    }

    /**
     * Reward item stacks for one offer from a uniform {@code [0, 1)} roll:
     * only ~25% of quests pay gear on top of money — 75% none, 10% one,
     * 7% two, 4.5% three, 2.5% four, 1% five.
     */
    public static int itemCountFor(float roll) {
        if (roll < 0.75F) {
            return 0;
        }
        if (roll < 0.85F) {
            return 1;
        }
        if (roll < 0.92F) {
            return 2;
        }
        if (roll < 0.965F) {
            return 3;
        }
        return roll < 0.99F ? 4 : 5;
    }

    /** Final money payout for a base amount at the given rating. */
    public static int moneyFor(int baseMoney, int rating) {
        long scaled = Math.round(Math.max(0, baseMoney)
                * RatingProgression.rankFor(rating).moneyMultiplier());
        return (int) Math.min(Integer.MAX_VALUE, scaled);
    }

    /**
     * Offer slots for one faction from a uniform {@code [0, 1)} roll:
     * 15% empty, 60% one offer, 25% two offers.
     */
    public static int slotsFor(float roll) {
        if (roll < 0.15F) {
            return 0;
        }
        return roll < 0.75F ? 1 : 2;
    }

}
