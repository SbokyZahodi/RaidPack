package com.raidpack.pda;

import java.util.Random;

/**
 * Pure numbers for the contact offer board. No Minecraft dependencies on
 * purpose, so the economy stays unit-testable without bootstrapping Forge.
 *
 * <p>Money and item rewards are independent of rank. The rating payout
 * applies regional progression rules when the work is turned in.</p>
 */
public final class OfferEconomy {
    /** Real-time board rotation interval shared by every player. */
    public static final long ROTATION_MILLIS = 30L * 60L * 1000L;
    /** Every contract reroll costs this much; the price never escalates. */
    public static final int REFRESH_PRICE = 10_000;
    /**
     * Open tier-1 contracts a character may hold at once, accepted ones included.
     * The board only offers what the remaining tier-1 capacity allows.
     */
    public static final int MAX_OPEN_CONTRACTS = 10;
    /**
     * Open tier-2 contracts a character may hold at once, accepted ones included.
     * Tier 2 keeps its own capacity independently from tier 1.
     */
    public static final int MAX_OPEN_TIER2_CONTRACTS = 5;
    public static final int MAX_REWARD_ITEMS = 5;
    public static final int MIN_RATING_REWARD = 60;
    public static final int MAX_RATING_REWARD = 80;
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

    /** Flat reroll price: every paid refresh costs {@link #REFRESH_PRICE}, whatever the count. */
    public static int refreshPriceFor(int paidRefreshes) {
        return REFRESH_PRICE;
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

    /** Final money payout; the character's rank never scales it. */
    public static int moneyFor(int baseMoney) {
        return Math.max(0, baseMoney);
    }

    /** Normalizes a contract progression tier into its capacity bucket (1 for T1, 2 for T2+). */
    public static int contractTier(int tier) {
        return tier >= 2 ? 2 : 1;
    }

    /**
     * Open contracts a character may hold at once in one progression tier,
     * accepted ones included: up to {@link #MAX_OPEN_CONTRACTS} on T1 and
     * {@link #MAX_OPEN_TIER2_CONTRACTS} on T2.
     */
    public static int maxOpenContracts(int tier) {
        return contractTier(tier) == 2 ? MAX_OPEN_TIER2_CONTRACTS : MAX_OPEN_CONTRACTS;
    }

    /** Remaining board slots for one tier after subtracting its accepted contracts. */
    public static int remainingCapacity(int tier, int activeContracts) {
        return Math.max(0, maxOpenContracts(tier) - Math.max(0, activeContracts));
    }

    /**
     * Offer slots for every contact when the whole board may hold
     * {@code capacity} contracts. Slots are spread as evenly as possible and
     * a shuffled contact order decides who receives the remainder, so a full
     * board never favours the first channel. The counts never exceed
     * {@code capacity} and never go negative.
     */
    public static int[] slotsFor(int capacity, int factions, Random random) {
        int contacts = Math.max(0, factions);
        int[] slots = new int[contacts];
        int total = Math.max(0, capacity);
        if (contacts == 0 || total == 0) {
            return slots;
        }
        int base = total / contacts;
        int extra = total % contacts;
        int[] order = new int[contacts];
        for (int index = 0; index < contacts; index++) {
            order[index] = index;
        }
        if (random != null) {
            for (int index = contacts - 1; index > 0; index--) {
                int swap = random.nextInt(index + 1);
                int value = order[index];
                order[index] = order[swap];
                order[swap] = value;
            }
        }
        for (int index = 0; index < contacts; index++) {
            slots[order[index]] = base + (index < extra ? 1 : 0);
        }
        return slots;
    }

}
