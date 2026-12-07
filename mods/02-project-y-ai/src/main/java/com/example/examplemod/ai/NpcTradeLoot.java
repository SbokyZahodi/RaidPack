package com.example.examplemod.ai;

import com.example.examplemod.content.TradeLootContent;
import com.example.examplemod.content.TradeLootContent.Definition;
import com.example.examplemod.simulation.api.Faction;
import net.minecraft.world.item.Rarity;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.function.IntUnaryOperator;

/** Value-budgeted NPC valuables. Planning never resolves items or starts a world. */
public final class NpcTradeLoot {
    // Keep initial rewards compact; remaining grid space is available for scavenging.
    public static final int MAX_BASE_ITEMS = 5;
    // Every current fence price is a multiple of 50 roubles.
    private static final int PRICE_STEP = 50;
    private static final int MAX_VALUE = 14_000;
    private static final int[] COUNT_WEIGHTS = {0, 1, 4, 5, 3, 1};
    private static final EnumMap<Faction, Pool> POOLS = new EnumMap<>(Faction.class);

    static {
        for (Faction faction : Faction.values()) {
            POOLS.put(faction, new Pool(faction));
        }
    }

    public record Roll(List<Definition> base, Definition rareBonus) {
        public Roll {
            base = List.copyOf(base);
        }

        public int baseValue() {
            return base.stream().mapToInt(Definition::price).sum();
        }
    }

    private NpcTradeLoot() {
    }

    public static Roll roll(SquadRank rank, Faction faction, IntUnaryOperator nextInt) {
        return roll(rank, faction, nextInt, 0.0D);
    }

    public static Roll roll(SquadRank rank, Faction faction, IntUnaryOperator nextInt, double rareBonusOffset) {
        NpcLootBudget budget = NpcLootBudget.forFaction(rank, faction);
        Pool pool = POOLS.get(faction == null ? Faction.NONE : faction);
        int target = budget.tradeMin() + nextInt.applyAsInt(budget.tradeMax() - budget.tradeMin() + 1);
        int sum = pool.nearestReachable(target, budget.tradeMin(), budget.tradeMax(), nextInt);
        int countWeight = 0;
        for (int count = 1; count <= MAX_BASE_ITEMS; count++) {
            if (pool.reachable[0][count][sum]) countWeight += COUNT_WEIGHTS[count];
        }
        int ticket = nextInt.applyAsInt(countWeight);
        int count = 1;
        for (; count <= MAX_BASE_ITEMS; count++) {
            if (pool.reachable[0][count][sum]) ticket -= COUNT_WEIGHTS[count];
            if (ticket < 0) break;
        }

        List<Definition> base = new ArrayList<>(count);
        for (int index = 0; index < pool.base.size() && count > 0; index++) {
            Definition item = pool.base.get(index);
            int price = item.price() / PRICE_STEP;
            boolean take = sum >= price && pool.reachable[index + 1][count - 1][sum - price];
            boolean skip = pool.reachable[index + 1][count][sum];
            // Preserve catalog rarity weights and favour the NPC's own signature.
            int weight = item.weight() * (TradeLootContent.isFactionSignature(item, faction) ? 3 : 1);
            if (take && (!skip || nextInt.applyAsInt(weight + 12) < weight)) {
                base.add(item);
                sum -= price;
                count--;
            }
        }
        Definition bonus = null;
        double rareChance = Math.max(0.0D, Math.min(1.0D, budget.rareBonusChance() + rareBonusOffset));
        if (!pool.rare.isEmpty()
                && nextInt.applyAsInt(10_000) < Math.round(rareChance * 10_000)) {
            int total = pool.rare.stream().mapToInt(Definition::weight).sum();
            int rareTicket = nextInt.applyAsInt(total);
            for (Definition item : pool.rare) {
                rareTicket -= item.weight();
                if (rareTicket < 0) {
                    bonus = item;
                    break;
                }
            }
        }
        return new Roll(base, bonus);
    }

    /** Precomputed bounded subset sums: at most five different, non-rare items. */
    private static final class Pool {
        private final List<Definition> base;
        private final List<Definition> rare;
        private final boolean[][][] reachable;

        private Pool(Faction faction) {
            List<Definition> definitions = TradeLootContent.npcDefinitions(faction);
            base = definitions.stream().filter(item -> item.rarity() != Rarity.RARE
                    && item.rarity() != Rarity.EPIC).toList();
            rare = definitions.stream().filter(item -> item.rarity() == Rarity.RARE).toList();
            int units = MAX_VALUE / PRICE_STEP;
            reachable = new boolean[base.size() + 1][MAX_BASE_ITEMS + 1][units + 1];
            reachable[base.size()][0][0] = true;
            for (int index = base.size() - 1; index >= 0; index--) {
                Definition item = base.get(index);
                if (item.price() <= 0 || item.price() % PRICE_STEP != 0) {
                    throw new IllegalStateException("NPC loot price must be a positive multiple of "
                            + PRICE_STEP + ": " + item.id());
                }
                int price = item.price() / PRICE_STEP;
                for (int count = 0; count <= MAX_BASE_ITEMS; count++) {
                    for (int sum = 0; sum <= units; sum++) {
                        reachable[index][count][sum] = reachable[index + 1][count][sum]
                                || (count > 0 && sum >= price
                                && reachable[index + 1][count - 1][sum - price]);
                    }
                }
            }
        }

        private int nearestReachable(int target, int minimum, int maximum, IntUnaryOperator nextInt) {
            int nearest = -1;
            int distance = Integer.MAX_VALUE;
            for (int sum = (minimum + PRICE_STEP - 1) / PRICE_STEP;
                 sum <= maximum / PRICE_STEP; sum++) {
                boolean possible = false;
                for (int count = 1; count <= MAX_BASE_ITEMS && !possible; count++) {
                    possible = reachable[0][count][sum];
                }
                if (!possible) continue;
                int delta = Math.abs(sum * PRICE_STEP - target);
                if (delta < distance || (delta == distance && nextInt.applyAsInt(2) == 0)) {
                    nearest = sum;
                    distance = delta;
                }
            }
            if (nearest < 0) throw new IllegalStateException("No NPC valuables fit the rank budget");
            return nearest;
        }
    }
}
