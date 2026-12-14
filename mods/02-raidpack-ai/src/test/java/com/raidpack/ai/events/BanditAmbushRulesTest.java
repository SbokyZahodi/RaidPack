package com.raidpack.ai.events;

import com.raidpack.ai.SquadRank;

import java.util.List;

/** Standalone checks for the fake-stash bandit ambush rules. No Minecraft started. */
public final class BanditAmbushRulesTest {
    private static int checks;

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        int hits = 0;
        for (int ticket = 0; ticket < 10_000; ticket++) {
            if (BanditAmbushRules.rollTrap(ticket)) hits++;
        }
        check(hits == BanditAmbushRules.TRAP_PDA_CHANCE_BPS,
                "trap PDA roll must match configured basis points");
        check(BanditAmbushRules.rollTrap(0)
                        && BanditAmbushRules.rollTrap(BanditAmbushRules.TRAP_PDA_CHANCE_BPS - 1)
                        && !BanditAmbushRules.rollTrap(BanditAmbushRules.TRAP_PDA_CHANCE_BPS),
                "trap PDA chance boundary");
        for (int invalid : new int[]{-1, 10_000, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            boolean rejected = false;
            try {
                BanditAmbushRules.rollTrap(invalid);
            } catch (IllegalArgumentException expected) {
                rejected = true;
            }
            check(rejected, "invalid roll accepted: " + invalid);
        }

        check(RaidEventRules.Kind.AMBUSH.channel == RaidEventRules.Channel.AMBUSH,
                "ambush uses its own dedicated channel");
        check(RaidEventRules.roll(RaidEventRules.Channel.AMBUSH, 0).orElseThrow() == RaidEventRules.Kind.AMBUSH
                        && RaidEventRules.roll(RaidEventRules.Channel.AMBUSH, BanditAmbushRules.TRAP_PDA_CHANCE_BPS).isEmpty(),
                "channel roll delegates to ambush trap chance");

        List<SquadRank> tier1 = BanditAmbushRules.squadRanks(1);
        List<SquadRank> tier2 = BanditAmbushRules.squadRanks(2);
        List<SquadRank> tier3 = BanditAmbushRules.squadRanks(3);
        check(tier1.size() == BanditAmbushRules.SQUAD_SIZE && tier2.size() == BanditAmbushRules.SQUAD_SIZE,
                "ambush fields four bandits at every tier");
        check(tier1.equals(List.of(SquadRank.SKILLED, SquadRank.NOVICE, SquadRank.NOVICE, SquadRank.NOVICE)),
                "tier 1 ambush is led by one skilled bandit and three novices");
        check(tier2.equals(List.of(SquadRank.VETERAN, SquadRank.SKILLED, SquadRank.SKILLED, SquadRank.SKILLED)),
                "tier 2 ambush scales up to one veteran and three skilled bandits");
        check(tier3.equals(tier2), "higher tiers do not downgrade bandit ranks");

        check(BanditAmbushRules.shouldMaterialize(0.0D), "player at center triggers materialization");
        check(BanditAmbushRules.shouldMaterialize(BanditAmbushRules.MATERIALIZE_DISTANCE * BanditAmbushRules.MATERIALIZE_DISTANCE),
                "materialization distance is inclusive");
        check(!BanditAmbushRules.shouldMaterialize(Math.pow(BanditAmbushRules.MATERIALIZE_DISTANCE + 0.1D, 2)),
                "distant player does not materialize the squad early");
        check(!BanditAmbushRules.shouldMaterialize(-1.0D) && !BanditAmbushRules.shouldMaterialize(Double.NaN),
                "invalid materialization distance rejected");

        double triggerSqr = BanditAmbushRules.TRIGGER_DISTANCE * BanditAmbushRules.TRIGGER_DISTANCE;
        double beyondTriggerSqr = Math.pow(BanditAmbushRules.TRIGGER_DISTANCE + 1.0D, 2);
        double aggroSqr = BanditAmbushRules.AGGRO_TRIGGER_DISTANCE * BanditAmbushRules.AGGRO_TRIGGER_DISTANCE;
        double beyondAggroSqr = Math.pow(BanditAmbushRules.AGGRO_TRIGGER_DISTANCE + 1.0D, 2);

        check(BanditAmbushRules.shouldTrigger(triggerSqr, beyondAggroSqr, false),
                "walking close to anchor springs the ambush");
        check(BanditAmbushRules.shouldTrigger(beyondAggroSqr, triggerSqr, false),
                "walking close to a waiting bandit springs the ambush");
        check(!BanditAmbushRules.shouldTrigger(beyondTriggerSqr, beyondTriggerSqr, false),
                "staying outside trigger radius without combat keeps the ambush quiet");
        check(BanditAmbushRules.shouldTrigger(beyondAggroSqr, aggroSqr, true),
                "engaging bandits within aggro range springs the ambush early");
        check(!BanditAmbushRules.shouldTrigger(beyondAggroSqr, beyondAggroSqr, true),
                "distant sniping beyond aggro range does not play close-range taunt");
        check(!BanditAmbushRules.shouldTrigger(Double.NaN, Double.POSITIVE_INFINITY, true),
                "non-finite distances never trigger the ambush");

        System.out.println("Bandit ambush rules: " + checks + " checks passed (no game started).");
    }
}
