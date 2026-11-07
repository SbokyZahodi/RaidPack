package com.example.examplemod.ai.events;

/** Standalone checks: frequency bounds, cooldown, participation and one-time rewards. No game. */
public final class RaidEventRulesTest {
    private static int checks;
    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
    public static void main(String[] args) {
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
        check(counts[1] == 75 && counts[2] == 75 && counts[0] == 0 && counts[3] == 0,
                "each contact retains 0.75% and cannot consume a combat slot");
        for (var kind : RaidEventRules.Kind.values())
            check(combatCounts[kind.ordinal()] == (kind.channel == RaidEventRules.Channel.COMBAT ? 2500 : 0),
                    "all four active event kinds participate in the combat schedule");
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
        check(combat.check(due, 0, false, () -> 9999).orElseThrow() == RaidEventRules.Kind.UNSTABLE,
                "due combat is selected even when the contact roll would fail");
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
        var assist = new RaidEventRules.Assistance();
        check(!assist.claim(true, true), "watching the battle never earns a reward");
        assist.damage(11.99);
        check(!assist.claim(true, true), "token damage is insufficient");
        assist.damage(Double.NaN);
        assist.damage(-100);
        check(!assist.claim(true, true), "invalid damage cannot add participation");
        assist.damage(.01);
        check(!assist.claim(false, true), "enemies must all be confirmed dead");
        check(!assist.claim(true, false), "a surviving ally must hand over the reward");
        check(assist.claim(true, true), "meaningful damage earns two artifacts after victory");
        check(!assist.claim(true, true), "reward can only be claimed once");
        var kill = new RaidEventRules.Assistance();
        kill.kill();
        check(kill.claim(true, true), "a confirmed player kill also counts as participation");
        var betrayal = new RaidEventRules.Assistance();
        betrayal.kill(); betrayal.damage(1000); betrayal.betray();
        check(!betrayal.claim(true, true), "friendly fire permanently voids the reward");
        System.out.println("Rare event rules: " + checks + " checks passed (no game started).");
    }
}
