package com.example.examplemod.ai;

import com.example.examplemod.content.TradeLootContent;
import com.example.examplemod.content.TradeLootContent.Definition;
import com.example.examplemod.simulation.api.Faction;
import net.minecraft.world.item.Rarity;

import java.util.HashSet;
import java.util.Locale;
import java.util.Random;

/** Catalog-only distribution checks: no Forge bootstrap, client or world. */
public final class NpcTradeLootTest {
    private static int checks;

    public static void main(String[] args) {
        final int samples = 20_000;
        check(NpcTradeLoot.MAX_BASE_ITEMS + 4 <= NpcSupplies.SLOTS,
                "all base valuables, three supplies and the rare bonus fit the saved NPC inventory");
        for (Faction faction : Faction.values()) {
            var pool = TradeLootContent.npcDefinitions(faction);
            var rare = pool.stream().filter(item -> item.rarity() == Rarity.RARE).toList();
            double rareMean = rare.stream().mapToDouble(item -> item.price() * item.weight()).sum()
                    / rare.stream().mapToInt(Definition::weight).sum();
            double previousMean = 0;
            for (SquadRank rank : SquadRank.values()) {
                NpcLootBudget budget = NpcLootBudget.forFaction(rank, faction);
                Random random = new Random(4_921L + faction.ordinal() * 97L + rank.ordinal());
                long baseSum = 0;
                long totalSum = 0;
                int bonuses = 0;
                var seenBase = new HashSet<String>();
                var seenRare = new HashSet<String>();
                var seenCounts = new HashSet<Integer>();
                for (int sample = 0; sample < samples; sample++) {
                    var roll = NpcTradeLoot.roll(rank, faction, random::nextInt);
                    check(roll.baseValue() >= budget.tradeMin() && roll.baseValue() <= budget.tradeMax(),
                            "base valuables must fit the total rank budget");
                    check(!roll.base().isEmpty() && roll.base().size() <= NpcTradeLoot.MAX_BASE_ITEMS,
                            "bounded nonempty base loot");
                    var unique = new HashSet<String>();
                    for (Definition item : roll.base()) {
                        check(unique.add(item.id()), "no duplicate filler items");
                        check(pool.contains(item), "base item respects faction pool");
                        check(item.rarity() == Rarity.COMMON || item.rarity() == Rarity.UNCOMMON,
                                "rare items belong to the separate bonus roll");
                        seenBase.add(item.id());
                    }
                    int bonusValue = 0;
                    if (roll.rareBonus() != null) {
                        check(rare.contains(roll.rareBonus()), "bonus is a rare item from the faction pool");
                        bonusValue = roll.rareBonus().price();
                        seenRare.add(roll.rareBonus().id());
                        bonuses++;
                    }
                    seenCounts.add(roll.base().size());
                    baseSum += roll.baseValue();
                    totalSum += roll.baseValue() + bonusValue;
                }
                double baseMean = (double) baseSum / samples;
                double mean = (double) totalSum / samples;
                double midpoint = (budget.tradeMin() + budget.tradeMax()) / 2.0D;
                check(Math.abs(baseMean - midpoint) < 120, "base mean stays close to the rank midpoint");
                check(Math.abs(mean - (midpoint + rareMean * budget.rareBonusChance())) < 220,
                        "expected income includes the rare bonus, not just the base budget");
                if (budget.rareBonusChance() > 0) {
                    double expected = samples * budget.rareBonusChance();
                    double deviation = Math.sqrt(expected * (1 - budget.rareBonusChance()));
                    check(Math.abs(bonuses - expected) < 6 * deviation, "rare frequency matches rank chance");
                }
                check(mean > previousMean, "income grows with rank for every faction");
                check(seenCounts.size() >= 2 && seenBase.size() >= 5, "loot varies in count and composition");
                if (budget.rareBonusChance() > 0) {
                    check(seenRare.size() == rare.size(), "every faction-compatible rare trophy is reachable");
                } else {
                    check(seenRare.isEmpty() && bonuses == 0, "a zero rare chance never yields a trophy");
                }
                previousMean = mean;
                System.out.printf(Locale.ROOT, "%s %s: base %.0f, with rare bonus %.0f roubles, rare %.2f%%%n",
                        faction, rank, baseMean, mean, 100.0D * bonuses / samples);

                // Boundary random tickets must also produce a valid plan, without retries.
                var low = NpcTradeLoot.roll(rank, faction, bound -> 0);
                var high = NpcTradeLoot.roll(rank, faction, bound -> bound - 1);
                check(low.baseValue() >= budget.tradeMin() && low.baseValue() <= budget.tradeMax(),
                        "lowest random tickets stay in budget");
                check(high.baseValue() >= budget.tradeMin() && high.baseValue() <= budget.tradeMax(),
                        "highest random tickets stay in budget");
                if (budget.rareBonusChance() > 0) {
                    check(low.rareBonus() != null && high.rareBonus() == null, "rare-roll boundary tickets");
                } else {
                    check(low.rareBonus() == null && high.rareBonus() == null,
                            "no rare boundary tickets without a rare chance");
                }
            }
        }
        var unknown = NpcTradeLoot.roll(null, null, new Random(73)::nextInt);
        check(unknown.baseValue() >= 4_000 && unknown.baseValue() <= 8_000,
                "unknown rank and faction use the experienced generic budget");
        System.out.println("NPC trade loot: " + checks + " checks passed; 480000 catalog rolls, no game started.");
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
