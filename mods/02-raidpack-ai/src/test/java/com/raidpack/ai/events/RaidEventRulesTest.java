package com.raidpack.ai.events;

import com.raidpack.ai.SquadRank;
import com.raidpack.content.ArtefactCatalog;
import com.raidpack.pda.QuestLocation;
import com.raidpack.pda.RatingProgression.Rank;
import com.raidpack.simulation.api.Faction;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Standalone checks: frequency bounds, cooldown, evidence and one-time rewards. No game. */
public final class RaidEventRulesTest {
    private static int checks;
    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        check(!RaidEventRules.airdropDistance(160 * 160), "drop cannot appear at the previous close range");
        check(!RaidEventRules.airdropDistance(Math.pow(RaidEventRules.AIRDROP_MIN_DISTANCE - .01, 2)),
                "distance gate checks the full horizontal radius");
        check(RaidEventRules.airdropDistance(Math.pow(RaidEventRules.AIRDROP_MIN_DISTANCE, 2)),
                "minimum drop distance is inclusive");
        check(RaidEventRules.airdropDistance(240 * 240), "distant loaded drop remains eligible");
        check(!RaidEventRules.airdropDistance(Double.NaN) && !RaidEventRules.airdropDistance(Double.POSITIVE_INFINITY),
                "invalid placement distances are rejected");
        check(!RaidEventRules.airdropDistance(Math.pow(RaidEventRules.AIRDROP_FALLBACK_MIN - .01, 2),
                        RaidEventRules.AIRDROP_FALLBACK_MIN),
                "the fallback gate also checks the full horizontal radius");
        check(RaidEventRules.airdropDistance(Math.pow(RaidEventRules.AIRDROP_FALLBACK_MIN, 2),
                        RaidEventRules.AIRDROP_FALLBACK_MIN),
                "the minimum fallback distance is inclusive");
        check(RaidEventRules.airdropDistance(160 * 160, RaidEventRules.AIRDROP_FALLBACK_MIN)
                        && !RaidEventRules.airdropDistance(160 * 160),
                "the fallback band accepts ground the preferred band rejects");
        check(RaidEventRules.AIRDROP_FALLBACK_MIN < RaidEventRules.AIRDROP_MIN_DISTANCE
                        && RaidEventRules.AIRDROP_FALLBACK_MIN > RaidEventRules.AIRDROP_SQUAD_SIZE * 20,
                "the fallback band stays shorter than the preferred one and clear of the guard slots");
        int[] counts = new int[RaidEventRules.Kind.values().length];
        int[] combatCounts = new int[counts.length];
        int absent = 0;
        for (int i = 0; i < 10_000; i++) {
            var kind = RaidEventRules.roll(RaidEventRules.Channel.CONTACT, i);
            if (kind.isPresent()) counts[kind.get().ordinal()]++; else absent++;
            check(RaidEventRules.roll(RaidEventRules.Channel.COMBAT, i).orElseThrow().channel == RaidEventRules.Channel.COMBAT,
                    "combat never selects a trader");
            combatCounts[RaidEventRules.roll(RaidEventRules.Channel.COMBAT, i).orElseThrow().ordinal()]++;
        }
        check(absent == 9850, "contacts retain 1.5% total chance per eligible minute");
        check(counts[1] == 75 && counts[2] == 75 && counts[RaidEventRules.Kind.RUNNER.ordinal()] == 0 && counts[0] == 0 && counts[3] == 0,
                "contacts split 75/75 between roamer and lucky without sharing a slot with runner");
        check(RaidEventRules.roll(RaidEventRules.Channel.CONTACT, 74).orElseThrow() == RaidEventRules.Kind.ROAMER
                        && RaidEventRules.roll(RaidEventRules.Channel.CONTACT, 75).orElseThrow() == RaidEventRules.Kind.LUCKY
                        && RaidEventRules.roll(RaidEventRules.Channel.CONTACT, 149).orElseThrow() == RaidEventRules.Kind.LUCKY
                        && RaidEventRules.roll(RaidEventRules.Channel.CONTACT, 150).isEmpty(),
                "contact channel splits evenly between roamer and lucky");
        int runnerHits = 0;
        for (int i = 0; i < 10_000; i++) {
            if (RaidEventRules.roll(RaidEventRules.Channel.RUNNER, i).isPresent()) runnerHits++;
        }
        check(runnerHits == RaidEventRules.RUNNER_SPAWN_CHANCE_BPS
                        && RaidEventRules.roll(RaidEventRules.Channel.RUNNER, RaidEventRules.RUNNER_SPAWN_CHANCE_BPS - 1).orElseThrow() == RaidEventRules.Kind.RUNNER
                        && RaidEventRules.roll(RaidEventRules.Channel.RUNNER, RaidEventRules.RUNNER_SPAWN_CHANCE_BPS).isEmpty(),
                "runner has its own 5% per-minute channel");
        check(RaidEventRules.Kind.RUNNER.channel == RaidEventRules.Channel.RUNNER,
                "runner uses its own independent channel");
        check(RaidEventRules.RUNNER_MIN_DISTANCE == 96 && RaidEventRules.RUNNER_MAX_DISTANCE == 160,
                "runner anchors stay in the 96-160 band");
        check(RaidEventRules.runnerReward(0) == 20_000 && RaidEventRules.runnerReward(20) == 30_000
                        && RaidEventRules.RUNNER_REWARD_STEPS == 20,
                "runner payment spans 20,000 to 30,000 in 500 rouble steps");
        boolean runnerStepRejected = false;
        try { RaidEventRules.runnerReward(21); } catch (IllegalArgumentException expected) { runnerStepRejected = true; }
        check(runnerStepRejected, "runner payment step is bounded");
        for (var kind : RaidEventRules.Kind.values())
            check(combatCounts[kind.ordinal()] == (kind == RaidEventRules.Kind.ASSIST ? 10000 : 0),
                    "only assistance uses the recurring combat schedule");
        var schedule = new RaidEventRules.Schedule(RaidEventRules.Channel.CONTACT, 100, () -> 0);
        int[] draws = {0};
        java.util.function.IntSupplier random = () -> { draws[0]++; return 0; };
        check(schedule.check(100 + RaidEventRules.GRACE - 1, 0, false, random).isEmpty() && draws[0] == 0,
                "grace period consumes no randomness");
        long first = 100 + RaidEventRules.GRACE;
        check(schedule.check(first, first + RaidEventRules.MINUTE, false, random).isEmpty() && draws[0] == 0,
                "saved world cooldown prevents a fresh raid from rolling");
        check(schedule.check(first + 1, 0, false, random).isEmpty(), "cooldown cannot cause per-tick retries");
        long second = first + RaidEventRules.MINUTE;
        check(schedule.check(second, 0, true, random).isEmpty() && draws[0] == 0, "blowout suppresses new events");
        check(schedule.check(second + RaidEventRules.MINUTE, 0, false, random).orElseThrow() == RaidEventRules.Kind.ROAMER,
                "first eligible check rolls exactly once");
        check(draws[0] == 1, "no hidden extra rolls");
        check(schedule.check(second + RaidEventRules.MINUTE + 1, 0, false, random).isEmpty(), "failed placement waits a minute");
        schedule.spawned();
        check(schedule.check(second + 100 * RaidEventRules.MINUTE, 0, false, random).isEmpty() && draws[0] == 1,
                "one successful contact permanently consumes this raid's contact quota");
        schedule.completed(second, random);
        check(schedule.used(), "finishing a contact does not replenish its raid quota");
        var combat = new RaidEventRules.Schedule(RaidEventRules.Channel.COMBAT, 100, () -> 0);
        var lateCombat = new RaidEventRules.Schedule(RaidEventRules.Channel.COMBAT, 100, () -> 9999);
        check(combat.nextCheck() == 100 + RaidEventRules.COMBAT_MIN, "earliest first combat is four minutes");
        check(lateCombat.nextCheck() == 100 + RaidEventRules.COMBAT_MAX, "latest first combat is seven minutes");
        long due = combat.nextCheck();
        check(combat.check(due - 1, 0, false, () -> 0).isEmpty(), "combat cannot start before its interval");
        check(combat.check(due, 0, false, () -> 9999).orElseThrow() == RaidEventRules.Kind.ASSIST,
                "assistance remains independent of the other event rolls");
        check(combat.check(due + 1, 0, false, () -> 0).isEmpty(), "failed combat placement does not retry every tick");
        check(combat.check(due + RaidEventRules.MINUTE, 0, false, () -> 0).isPresent(),
                "failed combat placement preserves eligibility");
        combat.spawned();
        check(combat.check(due + 30 * RaidEventRules.MINUTE, 0, false, () -> 0).isEmpty(),
                "a long encounter cannot overlap another combat event");
        long finished = due + 30 * RaidEventRules.MINUTE;
        combat.completed(finished, () -> 9999);
        check(!combat.used() && combat.nextCheck() == finished + RaidEventRules.COMBAT_MAX,
                "rest is measured from completion rather than spawn");
        check(combat.check(combat.nextCheck() - 1, 0, false, () -> 0).isEmpty(), "full rest is enforced");
        check(combat.check(combat.nextCheck(), 0, false, () -> 0).isPresent() && schedule.used(),
                "combat can recur in the same raid without replenishing contact quota");
        var pausedCombat = new RaidEventRules.Schedule(RaidEventRules.Channel.COMBAT, 0, () -> 0);
        check(pausedCombat.check(RaidEventRules.COMBAT_MIN, 0, true, () -> 0).isEmpty(), "blowout blocks combat");
        check(pausedCombat.check(RaidEventRules.COMBAT_MIN + RaidEventRules.MINUTE,
                RaidEventRules.COMBAT_MAX, false, () -> 0).isEmpty(), "saved combat cooldown blocks a new raid");
        for (var channel : new RaidEventRules.Channel[]{RaidEventRules.Channel.RIFT,
                RaidEventRules.Channel.UNSTABLE, RaidEventRules.Channel.AIRDROP}) {
            int successes = 0;
            for (int ticket = 0; ticket < 10_000; ticket++)
                if (RaidEventRules.roll(channel, ticket).isPresent()) successes++;
            check(successes == 3000, "each separate event has exactly 30% chance");
            check(RaidEventRules.roll(channel, 2999).isPresent()
                    && RaidEventRules.roll(channel, 3000).isEmpty(), "30% boundary");
        }
        check(RaidEventRules.roll(RaidEventRules.Channel.RIFT, 0).orElseThrow() == RaidEventRules.Kind.RIFT
                && RaidEventRules.roll(RaidEventRules.Channel.UNSTABLE, 0).orElseThrow() == RaidEventRules.Kind.UNSTABLE,
                "static events can both be selected in one raid");
        for (var channel : new RaidEventRules.Channel[]{RaidEventRules.Channel.RIFT, RaidEventRules.Channel.UNSTABLE,
                RaidEventRules.Channel.HOTZONE}) {
            var fixed = new RaidEventRules.Schedule(channel, 100, () -> 0);
            check(fixed.check(100 + 60 * RaidEventRules.MINUTE, 0, false,
                    () -> { throw new AssertionError("static encounter rerolled during raid"); }).isEmpty(),
                    "no mid-raid rolls for prepopulated events");
            fixed.spawned(); fixed.completed(1000, () -> 0);
            check(fixed.used(), "completed static events never respawn");
        }
        check(RaidEventRules.roll(RaidEventRules.Channel.HOTZONE, 9999).orElseThrow() == RaidEventRules.Kind.HOTZONE,
                "hot zone has no additional chance gate on raid entry");
        check(HotZones.guards(bound -> 0) == 8 && HotZones.guards(bound -> bound - 1) == 10,
                "hot zone has an independent budget of 8 to 10 guards");
        Set<Faction> factions = new HashSet<>();
        for (int i = 0; i < 3; i++) {
            int roll = i;
            factions.add(HotZones.faction(bound -> roll));
        }
        check(factions.equals(Set.of(Faction.MILITARY, Faction.MERCENARY, Faction.BANDIT)),
                "only the three hostile factions can hold a hot zone");
        check(HotZones.sites(QuestLocation.AGROPROM).isEmpty() && HotZones.sites(QuestLocation.CORDON).isEmpty(),
                "no hot zones on tier one");
        var sites = HotZones.sites(QuestLocation.SVALKA);
        check(sites.size() >= 2, "Svalka offers multiple random sites");
        check(sites.stream().map(HotZones.Site::stash).distinct().count() == sites.size(),
                "each site has a different stash");
        for (var site : sites) {
            check(site.posts().stream().distinct().count() >= HotZones.MAX_GUARDS,
                    "a site can hold the full guard budget");
            var radiusSqr = site.radius() * site.radius();
            check(site.center().distSqr(site.stash()) <= radiusSqr
                            && site.posts().stream().allMatch(post -> site.center().distSqr(post) <= radiusSqr),
                    "the displayed sector includes its stash and all guard posts");
        }
        // Standard flow: perimeter -> cleared (marker drops) -> read PDA (stash marked) -> looted (marker drops).
        var hotZoneFlow = new HotZones.Progress();
        check(hotZoneFlow.marker() == HotZones.MarkerMode.PERIMETER, "active hot zone shows its perimeter");
        check(hotZoneFlow.markCleared(), "first sweep clears the garrison");
        check(!hotZoneFlow.markCleared(), "sweep transition happens only once");
        check(hotZoneFlow.marker() == HotZones.MarkerMode.NONE, "clearing all guards removes the red perimeter");
        check(hotZoneFlow.revealStash(), "reading the last guard's PDA reveals the internal stash");
        check(!hotZoneFlow.revealStash(), "re-reading the PDA does not re-trigger the first reveal");
        check(hotZoneFlow.marker() == HotZones.MarkerMode.STASH, "revealed hot-zone stash gets its own map marker");
        check(hotZoneFlow.markStashFound(), "opening the stash marks it found once");
        check(!hotZoneFlow.markStashFound(), "re-opening the stash is a no-op");
        check(hotZoneFlow.marker() == HotZones.MarkerMode.NONE, "looting the stash clears its marker");
        // Early-loot flow: looting the stash while guards are still alive keeps the red perimeter until cleared.
        var earlyLoot = new HotZones.Progress();
        check(earlyLoot.markStashFound(), "player may find the stash before wiping the garrison");
        check(earlyLoot.marker() == HotZones.MarkerMode.PERIMETER, "red perimeter stays up while guards remain alive");
        check(!earlyLoot.revealStash(), "an already looted stash cannot be re-revealed");
        check(earlyLoot.markCleared(), "eliminating the remaining guards completes the sweep");
        check(earlyLoot.marker() == HotZones.MarkerMode.NONE, "perimeter clears once the last guard falls");
        var drop = new RaidEventRules.Schedule(RaidEventRules.Channel.AIRDROP, 100, () -> 0);
        long minute = 100 + RaidEventRules.MINUTE;
        check(drop.check(minute - 1, 0, false, () -> 0).isEmpty(), "no drop before the first minute");
        check(drop.check(minute, 0, false, () -> 3000).isEmpty(), "failed drop roll");
        check(drop.check(minute + 1, 0, false,
                () -> { throw new AssertionError("drop rerolled inside minute"); }).isEmpty(), "one roll per minute");
        check(drop.check(minute + RaidEventRules.MINUTE, 0, false, () -> 2999).orElseThrow()
                == RaidEventRules.Kind.AIRDROP, "next minute gets a new 30% roll");
        drop.spawned();
        check(drop.check(minute + 20 * RaidEventRules.MINUTE, 0, false, () -> 0).isEmpty(),
                "active airdrop prevents another airdrop but does not consume a static event");
        drop.completed(minute, () -> 9999);
        check(!drop.used() && drop.nextCheck() == minute + RaidEventRules.MINUTE,
                "drop resumes minute rolls without a shared combat cooldown");
        var evidence = new UUID(0, 1);
        var assist = new RaidEventRules.Assistance(evidence, 100);
        check(assist.evidenceId().equals(evidence), "corpse loot uses the encounter's evidence id");
        check(!assist.claim(null, 50), "an unmarked PDA never completes the encounter");
        check(!assist.claim(new UUID(0, 2), 50), "another encounter's PDA is rejected");
        check(!assist.claim(evidence, 100), "the report window closes at expiry");
        check(assist.claim(evidence, 99), "recovering the correct PDA completes the encounter");
        check(!assist.claim(evidence, 99), "reacquiring the PDA cannot send another report");
        check(RaidEventBalance.missingStalkers().equals(
                        new RaidEventBalance.Squad(SquadRank.VETERAN, SquadRank.SKILLED)),
                "the missing stalkers are a veteran-led squad");
        check(RaidEventBalance.assistEnemies(1).equals(
                        new RaidEventBalance.Squad(SquadRank.SKILLED, SquadRank.NOVICE)),
                "the first location fields a skilled patrol leader with novice members");
        check(RaidEventBalance.assistEnemies(2).equals(
                        new RaidEventBalance.Squad(SquadRank.VETERAN, SquadRank.SKILLED)),
                "the second location keeps the veteran patrol and skilled members");
        check(RaidEventBalance.assistEnemies(3).equals(RaidEventBalance.assistEnemies(2)),
                "higher-level locations do not fall back to the first-location patrol");
        check(RaidEventRules.AIRDROP_SQUAD_SIZE == 3,
                "each drop squad has three soldiers");
        check(RaidEventBalance.airdropSquads(1) == 2,
                "the first location fields two drop squads");
        check(RaidEventBalance.airdropSquads(2) == 2,
                "the second location also fields two drop squads");
        check(RaidEventBalance.airdropGuards(1).equals(
                        new RaidEventBalance.Squad(SquadRank.SKILLED, SquadRank.SKILLED)),
                "the first-location drop squads are fully experienced");
        check(RaidEventBalance.airdropGuards(2).equals(
                        new RaidEventBalance.Squad(SquadRank.VETERAN, SquadRank.SKILLED)),
                "the second-location drop squads keep veteran leaders and experienced members");
        check(RaidEventBalance.airdropGearRank(1) == Rank.EXPERIENCED,
                "the first-location drop pays experienced gear");
        check(RaidEventBalance.airdropGearRank(2) == Rank.VETERAN,
                "the second-location drop pays veteran gear");
        check(RaidEventBalance.airdropWeaponChance(2) > RaidEventBalance.airdropWeaponChance(1),
                "the second-location drop rolls weapons more often");
        check(RaidEventBalance.airdropArmorChance(2) > RaidEventBalance.airdropArmorChance(1),
                "the second-location drop rolls armor more often");
        check(RaidEventBalance.airdropArmorChance(1) < RaidEventBalance.airdropWeaponChance(1)
                        && RaidEventBalance.airdropArmorChance(2) < RaidEventBalance.airdropWeaponChance(2),
                "drop armor stays rarer than a dropped weapon at every location");
        check(RaidEventBalance.airdropWeaponChance(1) > 0 && RaidEventBalance.airdropWeaponChance(1) < 1
                        && RaidEventBalance.airdropWeaponChance(2) > 0 && RaidEventBalance.airdropWeaponChance(2) < 1
                        && RaidEventBalance.airdropArmorChance(1) > 0 && RaidEventBalance.airdropArmorChance(1) < 1
                        && RaidEventBalance.airdropArmorChance(2) > 0 && RaidEventBalance.airdropArmorChance(2) < 1,
                "drop gear chances are strict probabilities");
        check(RaidEventBalance.riftGuards() == 5
                        && RaidEventBalance.riftGuardRank(1) == SquadRank.SKILLED,
                "the first-location rift is held by five experienced mercenaries");
        check(RaidEventBalance.riftGuards() == 5
                        && RaidEventBalance.riftGuardRank(2) == SquadRank.VETERAN,
                "the second-location rift is held by five veteran mercenaries");
        check(RaidEventBalance.riftWaveMutants(1, 0).equals(java.util.List.of("dog", "dog", "dog", "dog"))
                        && RaidEventBalance.riftWaveMutants(1, 1).equals(java.util.List.of("pseudodog", "pseudodog", "pseudodog", "boar")),
                "first-location rift keeps dogs then pseudodogs and a boar");
        check(RaidEventBalance.riftWaveMutants(2, 0).equals(java.util.List.of("pseudodog", "pseudodog", "boar", "boar"))
                        && RaidEventBalance.riftWaveMutants(2, 1).equals(java.util.List.of("snork", "snork", "pseudodog", "krovosos")),
                "second-location rift escalates mutant waves");
        int[] assistT1 = new int[ArtefactCatalog.Tier.values().length];
        int[] assistT2 = new int[ArtefactCatalog.Tier.values().length];
        for (int roll = 0; roll < 100; roll++) {
            assistT1[RaidEventBalance.assistanceArtefactTier(1, roll).ordinal()]++;
            assistT2[RaidEventBalance.assistanceArtefactTier(2, roll).ordinal()]++;
        }
        check(assistT1[ArtefactCatalog.Tier.COMMON.ordinal()] == 65
                        && assistT1[ArtefactCatalog.Tier.UNCOMMON.ordinal()] == 25
                        && assistT1[ArtefactCatalog.Tier.RARE.ordinal()] == 9
                        && assistT1[ArtefactCatalog.Tier.EPIC.ordinal()] == 1,
                "first-location assistance artefacts stay 65/25/9/1");
        check(assistT2[ArtefactCatalog.Tier.COMMON.ordinal()] == 35
                        && assistT2[ArtefactCatalog.Tier.UNCOMMON.ordinal()] == 40
                        && assistT2[ArtefactCatalog.Tier.RARE.ordinal()] == 20
                        && assistT2[ArtefactCatalog.Tier.EPIC.ordinal()] == 5,
                "second-location assistance artefacts scale to 35/40/20/5");
        int convoys = 0;
        for (int ticket = 0; ticket < 10_000; ticket++)
            if (RaidEventRules.roll(RaidEventRules.Channel.CONVOY, ticket).isPresent()) convoys++;
        check(convoys == 1500, "convoy keeps a 15% chance per eligible minute");
        check(RaidEventRules.roll(RaidEventRules.Channel.CONVOY, 1499).orElseThrow()
                        == RaidEventRules.Kind.CONVOY
                        && RaidEventRules.roll(RaidEventRules.Channel.CONVOY, 1500).isEmpty(),
                "convoy chance boundary");
        var convoy = new RaidEventRules.Schedule(RaidEventRules.Channel.CONVOY, 100, () -> 0);
        check(convoy.nextCheck() == 100 + 2 * RaidEventRules.MINUTE,
                "the first convoy check waits two minutes after raid start");
        check(convoy.check(convoy.nextCheck() - 1, 0, false, () -> 0).isEmpty(),
                "no convoy roll before the second minute");
        check(convoy.check(convoy.nextCheck(), 0, true, () -> 0).isEmpty(),
                "a blowout blocks the convoy and still schedules the next minute");
        check(convoy.check(convoy.nextCheck(), 0, false, () -> 1499).orElseThrow()
                        == RaidEventRules.Kind.CONVOY,
                "the next minute gets a fresh convoy roll");
        convoy.spawned();
        check(convoy.check(convoy.nextCheck() + 30 * RaidEventRules.MINUTE, 0, false,
                () -> { throw new AssertionError("convoy rerolled after spawning"); }).isEmpty(),
                "a spawned convoy never rerolls during the same raid");
        convoy.completed(convoy.nextCheck() + 30 * RaidEventRules.MINUTE, () -> 0);
        check(convoy.used(), "a completed convoy still counts as the raid's single convoy");
        System.out.println("Rare event rules: " + checks + " checks passed (no game started).");
    }
}
