package com.example.examplemod.ai.events;

/** Standalone checks: frequency bounds, cooldown, participation and one-time rewards. No game. */
public final class RaidEventRulesTest {
    private static int checks;
    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        int[] counts = new int[4];
        int absent = 0;
        for (int i = 0; i < 10_000; i++) {
            var kind = RaidEventRules.roll(i);
            if (kind.isPresent()) counts[kind.get().ordinal()]++; else absent++;
        }
        check(absent == 9700, "97% of eligible rolls create nothing");
        for (int count : counts) check(count == 75, "each kind has exactly 0.75% chance");
        var schedule = new RaidEventRules.Schedule(100);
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
        check(schedule.check(second + RaidEventRules.MINUTE, 0, false, random).orElseThrow() == RaidEventRules.Kind.AIRDROP,
                "first eligible check rolls exactly once");
        check(draws[0] == 1, "no hidden extra rolls");
        check(schedule.check(second + RaidEventRules.MINUTE + 1, 0, false, random).isEmpty(), "failed placement waits a minute");
        schedule.spawned();
        check(schedule.check(second + 100 * RaidEventRules.MINUTE, 0, false, random).isEmpty() && draws[0] == 1,
                "one successful event permanently consumes this raid's quota");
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
