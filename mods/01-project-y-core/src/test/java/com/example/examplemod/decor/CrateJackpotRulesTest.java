package com.example.examplemod.decor;

import java.util.Random;

/**
 * Offline check of the random crate jackpot odds.
 *
 * <p>Deliberately registry-free: the roll and its threshold are pure numbers, so
 * this test proves the 0.5% rate without starting the game or touching item
 * stacks. The reward composition itself is shared with discovery stashes and
 * covered by {@code raidStashTest} at the rules level.</p>
 */
public final class CrateJackpotRulesTest {
    public static void main(String[] args) {
        checkThreshold();
        checkDistribution();
        System.out.println("Crate jackpot: 0.5% threshold, boundaries and 2 000 000-roll "
                + "distribution passed (no game started).");
    }

    private static void checkThreshold() {
        require(CrateJackpotRules.CHANCE == 0.005D, "Jackpot chance must stay at 0.5%");
        require(CrateJackpotRules.hits(0.0D), "The first roll of the range must win");
        require(CrateJackpotRules.hits(0.004999_9D), "The roll just below the threshold must win");
        require(!CrateJackpotRules.hits(0.005D), "The threshold itself must already lose");
        require(!CrateJackpotRules.hits(0.5D) && !CrateJackpotRules.hits(0.999_999_9D),
                "Ordinary rolls must never win");
        for (double invalid : new double[]{-0.1D, Double.NaN, Double.POSITIVE_INFINITY}) {
            require(!CrateJackpotRules.hits(invalid), "Invalid roll must not win: " + invalid);
        }
    }

    private static void checkDistribution() {
        Random random = new Random(20261023);
        int rolls = 2_000_000;
        int wins = 0;
        for (int i = 0; i < rolls; i++) {
            if (CrateJackpotRules.hits(random.nextDouble())) wins++;
        }
        // Expected 10 000; the window is about four standard deviations wide.
        require(wins > 9_600 && wins < 10_400,
                "Jackpot rate drifted away from 0.5%: " + wins + " wins in " + rolls);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
