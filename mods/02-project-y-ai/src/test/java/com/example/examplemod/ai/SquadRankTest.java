package com.example.examplemod.ai;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.function.IntUnaryOperator;

/**
 * Standalone checks for the squad rank roll. Deliberately does not load any
 * Minecraft class: the roll core is pure, and the {@code RandomSource}
 * overload only delegates to it.
 */
public final class SquadRankTest {
    private static int checks;
    private static final int ROLLS = 200_000;
    /** Seeded {@code nextInt(bound)} source honouring the {@code 0..bound-1} contract. */
    private static final IntUnaryOperator BOUNDED_RANDOM = new Random(20_260_906)::nextInt;

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        // Weighted distribution: shares track the declared weights, Master stays rare.
        Map<SquadRank, Integer> shares = distribution(BOUNDED_RANDOM, null);
        expectNear(shares, SquadRank.NOVICE, 0.45, 0.02);
        expectNear(shares, SquadRank.SKILLED, 0.35, 0.02);
        expectNear(shares, SquadRank.VETERAN, 0.17, 0.015);
        expectNear(shares, SquadRank.MASTER, 0.03, 0.005);
        check(share(shares, SquadRank.MASTER) < 0.05, "master must stay rare");

        // Minimum clamp: a floored roll excludes every lower rank.
        for (SquadRank floor : SquadRank.values()) {
            Map<SquadRank, Integer> limited = distribution(BOUNDED_RANDOM, floor);
            int belowFloor = 0;
            for (SquadRank rank : SquadRank.values()) {
                if (rank.ordinal() < floor.ordinal()) {
                    belowFloor += limited.get(rank);
                }
            }
            check(belowFloor == 0, "roll below the floor rank must never win: " + floor);
        }
        Map<SquadRank, Integer> skilledPlus = distribution(BOUNDED_RANDOM, SquadRank.SKILLED);
        expectNear(skilledPlus, SquadRank.SKILLED, 0.35 / 0.55, 0.03);
        expectNear(skilledPlus, SquadRank.VETERAN, 0.17 / 0.55, 0.03);
        expectNear(skilledPlus, SquadRank.MASTER, 0.03 / 0.55, 0.015);

        // Degenerate bound handling still returns a rank at or above the floor.
        for (SquadRank floor : SquadRank.values()) {
            check(SquadRank.rollBy(bound -> 0, floor).ordinal() >= floor.ordinal(),
                    "zero roll respects the floor");
            check(SquadRank.rollBy(bound -> bound - 1, floor).ordinal() >= floor.ordinal(),
                    "top roll respects the floor");
        }

        // Template resolution: concrete templates pass through unchanged; the
        // ranked path is covered by the roll checks above. Passing null is
        // safe because pass-through never touches the random source.
        check("tacz_custom".equals(SquadRank.resolveTemplate("tacz_custom", null)),
                "concrete templates pass through unchanged");
        check(!SquadRank.RANKED_TEMPLATE.equals(SquadRank.MASTER.templateId()),
                "rank loadouts are distinct from the ranked marker");

        // Rank name round-trip for NBT storage.
        for (SquadRank rank : SquadRank.values()) {
            check(SquadRank.parse(rank.name()) == rank, "rank parses from NBT name: " + rank);
        }
        check(SquadRank.parse("junk") == null, "unknown rank name parses to null");
        check(SquadRank.parse("") == null, "blank rank name parses to null");
        check(SquadRank.parse(null) == null, "null rank name parses to null");

        System.out.println("Squad rank protocol: " + checks + " checks passed (no Minecraft started).");
    }

    private static Map<SquadRank, Integer> distribution(IntUnaryOperator nextInt, SquadRank minimum) {
        Map<SquadRank, Integer> counts = new HashMap<>();
        for (int attempt = 0; attempt < ROLLS; attempt++) {
            counts.merge(SquadRank.rollBy(nextInt, minimum), 1, Integer::sum);
        }
        for (SquadRank rank : SquadRank.values()) {
            counts.putIfAbsent(rank, 0);
        }
        return counts;
    }

    private static double share(Map<SquadRank, Integer> counts, SquadRank rank) {
        return counts.get(rank) / (double) ROLLS;
    }

    private static void expectNear(Map<SquadRank, Integer> counts, SquadRank rank,
                                   double expected, double tolerance) {
        double share = share(counts, rank);
        check(Math.abs(share - expected) <= tolerance,
                rank + " share " + share + " deviates from expected " + expected);
    }
}
