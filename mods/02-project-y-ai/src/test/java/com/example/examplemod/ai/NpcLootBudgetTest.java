package com.example.examplemod.ai;

import java.util.function.ToDoubleFunction;

/**
 * Standalone checks for the rank-scaled NPC loot budget. Deliberately does not
 * load any Minecraft class: the balance table is pure and only depends on
 * {@link SquadRank}.
 */
public final class NpcLootBudgetTest {
    private static int checks;

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        NpcLootBudget baseline = NpcLootBudget.forRank(SquadRank.SKILLED);
        check(baseline.chanceScale() == 1.0D && baseline.countScale() == 1.0D,
                "Skilled keeps the historical supply baseline");
        check(NpcLootBudget.forRank(null).equals(baseline), "Unknown rank falls back to the baseline");

        // Supply scaling and the total valuables budget grow with rank.
        SquadRank[] ranks = SquadRank.values();
        for (int i = 1; i < ranks.length; i++) {
            NpcLootBudget lower = NpcLootBudget.forRank(ranks[i - 1]);
            NpcLootBudget higher = NpcLootBudget.forRank(ranks[i]);
            check(higher.chanceScale() >= lower.chanceScale(),
                    "chance scale grows with rank: " + ranks[i]);
            check(higher.tradeMin() > lower.tradeMin() && higher.tradeMax() > lower.tradeMax(),
                    "trade-value range grows with rank: " + ranks[i]);
            check(higher.rareBonusChance() > lower.rareBonusChance(),
                    "rare bonus grows with rank: " + ranks[i]);
            check(higher.countScale() >= lower.countScale(),
                    "stack scale grows with rank: " + ranks[i]);
        }
        check(NpcLootBudget.forRank(SquadRank.NOVICE).chanceScale() < 1.0D,
                "Novice rolls less than the baseline");
        int[][] ranges = {{2_000, 5_000}, {4_000, 8_000}, {6_000, 11_000}, {8_000, 14_000}};
        double[] rareChances = {0.005D, 0.010D, 0.020D, 0.030D};
        for (int i = 0; i < ranks.length; i++) {
            NpcLootBudget budget = NpcLootBudget.forRank(ranks[i]);
            check(budget.tradeMin() == ranges[i][0] && budget.tradeMax() == ranges[i][1],
                    "agreed total fence-value range: " + ranks[i]);
            check(budget.rareBonusChance() == rareChances[i], "rare bonus chance: " + ranks[i]);
        }

        // Chance scaling stays a probability and keeps rank order for the same base.
        for (double base : new double[]{0.05D, 0.30D, 0.55D, 0.75D, 0.95D}) {
            double previous = -1;
            for (SquadRank rank : ranks) {
                double chance = NpcLootBudget.forRank(rank).chance(base);
                check(chance >= 0 && chance <= 1.0D, "chance stays a probability: " + rank);
                check(chance >= previous, "chance is non-decreasing with rank: " + rank);
                previous = chance;
            }
            check(NpcLootBudget.forRank(SquadRank.MASTER).chance(base) >= base,
                    "Master never rolls less often than the baseline");
            check(NpcLootBudget.forRank(SquadRank.NOVICE).chance(base) <= base,
                    "Novice never rolls more often than the baseline");
        }
        check(NpcLootBudget.forRank(SquadRank.MASTER).chance(0.95D) == 1.0D,
                "high bases clamp to a guaranteed roll");

        // Ammo stacks: never below one item and strictly wider for higher ranks.
        ToDoubleFunction<SquadRank> ammoMin = rank -> NpcLootBudget.forRank(rank).count(6);
        ToDoubleFunction<SquadRank> ammoMax = rank -> NpcLootBudget.forRank(rank).count(20);
        ToDoubleFunction<SquadRank> militaryMax = rank -> NpcLootBudget.forRank(rank).count(48);
        for (SquadRank rank : ranks) {
            check(ammoMin.applyAsDouble(rank) >= 1, "ammo minimum stays positive: " + rank);
            check(ammoMax.applyAsDouble(rank) >= ammoMin.applyAsDouble(rank),
                    "ammo range stays ordered: " + rank);
        }
        check(ammoMin.applyAsDouble(SquadRank.NOVICE) < ammoMin.applyAsDouble(SquadRank.MASTER),
                "Master stacks more rounds than a Novice");
        check(ammoMax.applyAsDouble(SquadRank.SKILLED) == 20,
                "Skilled keeps the historical 6-20 ammo range");
        check(militaryMax.applyAsDouble(SquadRank.SKILLED) == 48,
                "Skilled keeps the historical 24-48 military range");
        check(NpcLootBudget.forRank(SquadRank.NOVICE).count(1) == 1,
                "scaling never rounds a stack down to nothing");

        System.out.println("NPC rank loot budget: " + checks + " checks passed (no Minecraft started).");
    }
}
