package com.example.examplemod.decor;

/**
 * Odds of a random raid crate paying out a stash-grade jackpot.
 *
 * <p>Independent of crate category and of the discovery clues: every filled
 * raid crate makes exactly one roll when its contents are generated, so a lucky
 * roll never depends on a prepared cache or on a twice-searched box.</p>
 *
 * <p>Registry-free on purpose: the balance check runs without starting the game
 * (see {@code CrateJackpotRulesTest}).</p>
 */
public final class CrateJackpotRules {
    /** One independent 1-in-200 roll per filled raid crate of any category. */
    public static final double CHANCE = 0.005D;

    private CrateJackpotRules() { }

    /**
     * @param roll uniformly distributed value from {@code [0, 1)}, normally
     *             {@code RandomSource.nextDouble()}
     * @return {@code true} for the 0.5% slot of the roll
     */
    public static boolean hits(double roll) {
        return roll >= 0.0D && roll < CHANCE;
    }
}
