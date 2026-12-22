package com.raidpack.ai.events;

import com.raidpack.ai.SquadRank;
import com.raidpack.world.RaidTier;

import java.util.List;

public final class HitSquadRulesTest {
    public static void main(String[] args) {
        int hits = 0;
        for (int roll = 0; roll < 10_000; roll++) {
            if (HitSquadRules.roll(roll)) hits++;
        }
        check(hits == HitSquadRules.SPAWN_CHANCE_BPS, "8% hit squad chance per eligible minute");
        check(HitSquadRules.roll(0) && HitSquadRules.roll(799) && !HitSquadRules.roll(800) && !HitSquadRules.roll(9999),
                "roll boundaries");
        boolean threw = false;
        try {
            HitSquadRules.roll(-1);
        } catch (IllegalArgumentException expected) {
            threw = true;
        }
        check(threw, "negative roll rejected");
        threw = false;
        try {
            HitSquadRules.roll(10_000);
        } catch (IllegalArgumentException expected) {
            threw = true;
        }
        check(threw, "too-large roll rejected");

        check(HitSquadRules.SQUAD_SIZE == 4, "squad size four");
        List<SquadRank> ranks = HitSquadRules.squadRanks();
        check(ranks.size() == 4 && ranks.stream().allMatch(rank -> rank == SquadRank.VETERAN),
                "all four squad members are veterans");

        check(HitSquadRules.eligible(2) && HitSquadRules.eligible(3), "tier 2+ eligible");
        check(!HitSquadRules.eligible(1) && !HitSquadRules.eligible(0), "tier 1 ineligible");
        for (String id : List.of("svalka", "dark_valley")) {
            check(HitSquadRules.eligible(RaidTier.ratingTier(id)), "tier-2 location " + id);
        }
        for (String id : List.of("agroprom", "cordon", "kishka", "unknown")) {
            check(!HitSquadRules.eligible(RaidTier.ratingTier(id)), "non-tier-2 location " + id);
        }

        check(RaidEventRules.Kind.HIT.channel == RaidEventRules.Channel.HIT, "HIT kind uses HIT channel");
        check(RaidEventRules.roll(RaidEventRules.Channel.HIT, 0).orElse(null) == RaidEventRules.Kind.HIT,
                "event roll succeeds at 0");
        check(RaidEventRules.roll(RaidEventRules.Channel.HIT, 799).orElse(null) == RaidEventRules.Kind.HIT,
                "event roll succeeds at 799");
        check(RaidEventRules.roll(RaidEventRules.Channel.HIT, 800).isEmpty(), "event roll misses at 800");
        check(RaidEventRules.roll(RaidEventRules.Channel.HIT, 9999).isEmpty(), "event roll misses at 9999");
        check(!RaidEventRules.prepopulated(RaidEventRules.Channel.HIT), "hit squad is not prepopulated");
        System.out.println("HitSquadRulesTest: OK");
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError("FAILED: " + label);
    }
}
