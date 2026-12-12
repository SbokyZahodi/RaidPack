package com.raidpack.ai.tactics;

/** Non-game checks for reaction budgets and push/retreat decisions. */
public final class NpcCombatTimingTest {
    public static void main(String[] args) {
        NpcCombatMovementTest.run();
        NpcContactTacticsTest.run();
        RealisticCombatAiTest.run();
        for (int jitter = -100; jitter <= 100; jitter++) {
            int reaction = NpcCombatTiming.reactionTicks(jitter);
            check(reaction >= 2 && reaction <= 4, "initial reaction stays within 100-200 ms at 20 TPS");
            for (int weapon : new int[]{2, 3, 5, 8, 12}) {
                int pause = NpcCombatTiming.burstPauseTicks(weapon, jitter);
                check(pause >= 2 && pause <= 8, "burst pauses cannot reintroduce multi-second waits");
            }
            double healthy = NpcCombatTiming.preferredRange(1, jitter);
            double wounded = NpcCombatTiming.preferredRange(0.3, jitter);
            check(healthy >= 9 && healthy <= 12, "healthy fighters close to medium range");
            check(wounded > healthy, "wounded fighters keep more distance");
            check(NpcCombatTiming.forward(24, healthy) > 0, "visible distant targets cause a push");
            check(NpcCombatTiming.forward(healthy, healthy) == 0, "strafe at preferred range");
            check(NpcCombatTiming.forward(3, healthy) < 0, "back away from point-blank targets");
        }
        System.out.println("NPC combat timing: reaction and movement checks passed (no game started).");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
