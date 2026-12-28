package com.raidpack.ai;

import com.raidpack.ai.tactics.NpcAim;
import com.raidpack.ai.tactics.NpcWeaponBalance;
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
        check(SquadRank.forTemplate("project_y_novice_armored") == SquadRank.NOVICE, "armored pistol carrier keeps novice rank");
        check(SquadRank.forTemplate("project_y_skilled_light") == SquadRank.SKILLED, "light SMG carrier keeps skilled rank");
        check(SquadRank.forTemplate("project_y_veteran_light") == SquadRank.VETERAN, "light rifle carrier keeps veteran rank");
        checkMarksmanship();
        checkNpcWeaponBalance();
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

    /** Mathematical shots at a fixed silhouette; this does not run an in-game scenario. */
    private static void checkMarksmanship() {
        for (double[] motion : new double[][]{{0, 0, 8}, {3, 4, 5}, {0, 8, 0}, {0, -8, 0}}) {
            double[] scattered = NpcAim.scatter(motion[0], motion[1], motion[2], 4.5, 1.2, -0.7);
            double speedSquared = motion[0] * motion[0] + motion[1] * motion[1] + motion[2] * motion[2];
            check(Math.abs(scattered[0] * scattered[0] + scattered[1] * scattered[1]
                    + scattered[2] * scattered[2] - speedSquared) < 1.0e-9,
                    "aim error preserves bullet speed, including vertical shots");
        }
        double[] zero = NpcAim.scatter(0, 0, 0, 4.5, 1, 1);
        check(zero[0] == 0 && zero[1] == 0 && zero[2] == 0, "stationary bullet stays finite");
        double[] centered = NpcAim.scatter(0, 0, 8, 4.5, 0, 0);
        check(centered[0] == 0 && centered[1] == 0 && centered[2] == 8,
                "zero aim error keeps the gun's existing trajectory");
        double previous = -1;
        double previousFar = -1;
        for (SquadRank rank : SquadRank.values()) {
            Random random = new Random(20_261_006);
            int hits = 0;
            int closeHits = 0;
            int farHits = 0;
            int shots = 50_000;
            for (int i = 0; i < shots; i++) {
                double[] shot = NpcAim.scatter(0, 0, 8, rank.aimDeviationDegrees(),
                        random.nextGaussian(), random.nextGaussian());
                double horizontal = Math.abs(shot[0] / shot[2]);
                double vertical = Math.abs(shot[1] / shot[2]);
                if (horizontal * 20 <= 0.3 && vertical * 20 <= 0.9) hits++;
                if (horizontal * 10 <= 0.3 && vertical * 10 <= 0.9) closeHits++;
                if (horizontal * 80 <= 0.3 && vertical * 80 <= 0.9) farHits++;
            }
            double share = hits / (double) shots;
            double farShare = farHits / (double) shots;
            check(share >= previous && farShare > previousFar,
                    "higher ranks remain more accurate, including when close shots saturate: " + rank);
            // Close shots can saturate at 100% with the tighter aim; distant shots must still miss.
            check(closeHits >= hits && hits > farHits, "distance lowers accuracy: " + rank);
            // The nerfed aim deviations drop the novice from ~63% to ~40% hit share at 20m.
            if (rank == SquadRank.NOVICE) check(share > 0.37 && share < 0.44,
                    "novice has reduced marksmanship at 20m");
            if (rank == SquadRank.MASTER) check(share > 0.98, "master has very little added aim error at 20m");
            previous = share;
            previousFar = farShare;
            System.out.printf("%s mathematical silhouette hits at 20m: %.1f%%%n", rank, share * 100);
        }
    }

    /** NPC-only per-weapon overrides must counter the player FN FAL buff without touching other rifles. */
    private static void checkNpcWeaponBalance() {
        check(Math.abs(NpcWeaponBalance.weaponDamageScale(NpcWeaponBalance.FN_FAL_ID) - 0.50F) < 1.0e-6F,
                "NPC FN FAL damage scale cuts the player balance buff in half");
        check(Math.abs(NpcWeaponBalance.weaponDamageScale("tacz:ak47") - 1.0F) < 1.0e-6F,
                "other rifles keep baseline NPC damage scale");
        check(Math.abs(NpcWeaponBalance.weaponDamageScale("tacz:hk_g3") - 1.0F) < 1.0e-6F,
                "HK G3 keeps baseline NPC damage scale");
        check(Math.abs(NpcWeaponBalance.weaponDamageScale(null) - 1.0F) < 1.0e-6F,
                "null gun id falls back to baseline NPC damage scale");

        float falAuto = 18.0F * NpcWeaponBalance.bulletDamageMultiplier(NpcWeaponBalance.FN_FAL_ID);
        float falSemi = 20.0F * NpcWeaponBalance.bulletDamageMultiplier(NpcWeaponBalance.FN_FAL_ID);
        float g3Auto = 10.0F * NpcWeaponBalance.bulletDamageMultiplier("tacz:hk_g3");
        float akAuto = 9.0F * NpcWeaponBalance.bulletDamageMultiplier("tacz:ak47");
        check(falAuto <= g3Auto && Math.abs(falAuto - akAuto) < 0.01F,
                "NPC FN FAL full-auto bullet damage aligns with veteran peers (got " + falAuto + ")");
        check(falSemi <= g3Auto + 0.01F,
                "NPC FN FAL semi-auto bullet damage does not exceed HK G3 auto (got " + falSemi + ")");

        check(NpcWeaponBalance.aimDeviationScale(NpcWeaponBalance.FN_FAL_ID) > 1.0D,
                "NPC FN FAL carries extra spread to reflect heavy .308 recoil");
        check(Math.abs(NpcWeaponBalance.aimDeviationScale("tacz:ak47") - 1.0D) < 1.0e-9D,
                "other rifles keep baseline NPC aim deviation");
        check(Math.abs(NpcWeaponBalance.aimDeviationScale(null) - 1.0D) < 1.0e-9D,
                "null gun id keeps baseline NPC aim deviation");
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
