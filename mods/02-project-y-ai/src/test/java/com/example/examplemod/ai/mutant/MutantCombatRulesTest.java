package com.example.examplemod.ai.mutant;

/** Offline tactical scenarios; no Minecraft bootstrap or in-game behaviour claims. */
public final class MutantCombatRulesTest {
    public static void main(String[] args) {
        // Regression: a route may end between scheduled moving-target refreshes.
        for (int remaining = 1; remaining <= 24; remaining++) {
            require(MutantCombatRules.refreshPath(remaining, 0, true, false, 0, false),
                    "finished pursuit resumes without waiting for the old refresh timer");
            require(!MutantCombatRules.refreshPath(remaining, 0, false, false, 16, false),
                    "moving targets do not replace an active route every tick");
        }
        require(MutantCombatRules.refreshPath(0, 0, false, false, 4, false),
                "an active route refreshes when the target moved two blocks");
        require(MutantCombatRules.refreshPath(0, 0, false, false, 1, false),
                "one-block prey movement is enough to update pursuit");
        require(!MutantCombatRules.refreshPath(0, 0, false, false, 0, false),
                "an unchanged active route is retained");
        require(MutantCombatRules.refreshPath(20, 0, false, true, 0, false),
                "switching from flank to pursuit replaces the route immediately");
        require(MutantCombatRules.refreshPath(0, 0, false, false, 0, true),
                "a blocked active route can refresh after its timer expires");
        for (int retry = 10; retry > 0; retry--) {
            require(!MutantCombatRules.refreshPath(0, retry, true, false, 16, true),
                    "unreachable prey does not trigger a failed search every tick");
            require(!MutantCombatRules.refreshPath(0, retry, true, true, 16, true),
                    "tactical mode changes respect failed-search backoff");
        }
        require(MutantCombatRules.refreshPath(14, 0, true, false, 0, false),
                "retry expiry resumes an ended path despite the longer refresh timer");

        require(!MutantCombatRules.fleshFlees(1, 5, true), "healthy herd holds under fire");
        require(MutantCombatRules.fleshFlees(1, 1, true), "last survivor retreats after herd losses");
        require(MutantCombatRules.fleshFlees(.3F, 6, false), "severe injury overrides herd strength");
        require(MutantCombatRules.fleshFlees(.6F, 2, true), "small wounded herd breaks under pressure");
        require(!MutantCombatRules.fleshFlees(.8F, 3, false), "supported flesh can resume pursuit");
        require(MutantCombatRules.related("dog", "pseudodog"), "mixed canine pack shares alarms");
        require(!MutantCombatRules.related("dog", "flesh"), "a dog alarm does not recruit unrelated species");

        // Prey never opens a fight, so flight is the only reaction a herd can show.
        require(MutantCombatRules.prey("flesh"), "flesh answers a threat by running");
        require(!MutantCombatRules.prey("dog") && !MutantCombatRules.prey("tushkan")
                        && !MutantCombatRules.prey("pseudodog"),
                "predators keep their combat response");
        require(!MutantCombatRules.panicEnds(20 * 20, true), "a visible danger at the fear edge keeps the herd running");
        require(!MutantCombatRules.panicEnds(12 * 12, false),
                "breaking line of sight at close range does not stop a stampede");
        require(MutantCombatRules.panicEnds(25 * 25, false),
                "a danger left behind out of sight calms the herd down");
        require(MutantCombatRules.panicEnds(31 * 31, true), "a herd calms down once the danger is far away");
        require(MutantCombatRules.FEAR_RANGE < MutantCombatRules.FEAR_BREAK_RANGE,
                "panic starts closer than it ends, so a fleeing herd does not jitter at the edge");
        require(MutantCombatRules.FEAR_TICKS >= 40 && MutantCombatRules.FEAR_TICKS <= 200,
                "a flight lasts a few seconds: long enough to read, short enough to resume roaming");
        require(MutantCombatRules.FEAR_RANGE < MutantCombatRules.PURSUIT_RANGE,
                "prey notices a threat long before it would be cornered");

        double previousOffset = 0;
        for (double distance = 0; distance <= 30; distance += .25) {
            double offset = MutantCombatRules.approachOffset(distance);
            require(offset >= previousOffset && offset <= 3, "pack approach is bounded and converges as prey gets closer");
            if (distance <= 3) require(offset == 0, "close prey can be bitten without circling a fixed slot");
            previousOffset = offset;
        }
        require(MutantCombatRules.inPursuitRange(150 * 150), "a distant hit beyond old 96-block limit retains the attacker");
        require(!MutantCombatRules.inPursuitRange(193 * 193), "pursuit is still bounded");
        int memory = MutantCombatRules.threatMemory(0, true);
        for (int tick = 0; tick < 599; tick++) memory = MutantCombatRules.threatMemory(memory, false);
        require(memory == 1, "an unseen attacker remains remembered for thirty seconds");
        require(MutantCombatRules.threatMemory(memory, false) == 0, "unseen threats eventually expire");
        require(MutantCombatRules.threatMemory(memory, true) == 600, "seeing the threat renews memory");

        require(MutantCombatRules.canCharge(12, 0, true), "open level lane allows charge");
        require(!MutantCombatRules.canCharge(12, 0, false), "boar does not charge through unseen obstacle");
        require(!MutantCombatRules.canCharge(12, 4, true), "boar does not charge prey on a high ledge");
        require(!MutantCombatRules.canCharge(2, 0, true), "close prey uses melee instead of repeated windups");
        require(!MutantCombatRules.canCharge(30, 0, true), "distant prey uses pursuit");
        require(MutantCombatRules.baseSpeed("dog") > MutantCombatRules.baseSpeed("flesh"), "dogs outrun flesh");
        require(MutantCombatRules.baseSpeed("boar") > MutantCombatRules.baseSpeed("pseudogigant"), "heavy apex remains slower than boar");

        double[] slope = {0.25, 0.5, 0.75, 0.25, 0.5, 0.75, 0.25, 0.5, 0.75};
        double[] slab = {0.5, 0.5, 0.5, 0.5, 0.5, 0.5, 0.5, 0.5, 0.5};
        double[] wall = {1, 1, 1, 1, 1, 1, 1, 1, 1};
        double[] panel = {0, 0, 0, 1, 1, 1, 0, 0, 0};
        require(MutantSlopeRules.standable(slope), "a framed slope is walkable ground");
        require(MutantSlopeRules.standable(slab), "a framed slab is walkable ground");
        require(!MutantSlopeRules.standable(wall), "a full framed wall stays blocked");
        require(!MutantSlopeRules.standable(panel), "a thin framed panel is not a floor");
        float step = (float) (0.6D + MutantSlopeRules.STEP_BONUS);
        require(!MutantSlopeRules.jump(0.4, 0.2, step, 1.6F, true, true), "standing inside a slope does not jump");
        require(!MutantSlopeRules.jump(1.0, 0.2, step, 1.6F, true, true), "a one-block ramp is stepped, not jumped");
        require(MutantSlopeRules.jump(0.2, 0.2, step, 1.6F, true, false), "embedding in a solid block still jumps free");
        require(MutantSlopeRules.jump(2.0, 0.2, step, 1.6F, true, true), "a real ledge above step height is still a jump");
        System.out.println("Mutant combat scenarios passed: continuous pursuit decisions, threat memory/range, converging pack approaches, herd morale, mixed kin, charge conditions, prey panic thresholds and framed slopes.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
