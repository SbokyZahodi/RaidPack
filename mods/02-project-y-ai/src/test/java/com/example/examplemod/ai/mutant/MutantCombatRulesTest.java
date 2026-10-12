package com.example.examplemod.ai.mutant;

import java.util.HashSet;
import java.util.Set;

/** Offline tactical scenarios; no Minecraft bootstrap or in-game behaviour claims. */
public final class MutantCombatRulesTest {
    public static void main(String[] args) {
        require(!MutantCombatRules.fleshFlees(1, 5, true), "healthy herd holds under fire");
        require(MutantCombatRules.fleshFlees(1, 1, true), "last survivor retreats after herd losses");
        require(MutantCombatRules.fleshFlees(.3F, 6, false), "severe injury overrides herd strength");
        require(MutantCombatRules.fleshFlees(.6F, 2, true), "small wounded herd breaks under pressure");
        require(!MutantCombatRules.fleshFlees(.8F, 3, false), "supported flesh can resume pursuit");
        require(MutantCombatRules.related("dog", "pseudodog"), "mixed canine pack shares alarms");
        require(!MutantCombatRules.related("dog", "flesh"), "a dog alarm does not recruit unrelated species");

        Set<Double> angles = new HashSet<>();
        int[] activeTicks = new int[8];
        boolean staggered = false;
        for (int slot = 0; slot < 8; slot++) angles.add(MutantCombatRules.flankAngle(slot, 8));
        require(angles.size() == 8, "eight dogs receive distinct surrounding positions");
        for (int tick = 0; tick < 80; tick++) {
            int active = 0;
            for (int slot = 0; slot < 8; slot++) {
                if (MutantCombatRules.canineStrikes(tick, slot, 8)) { active++; activeTicks[slot]++; }
            }
            if (active > 0 && active < 8) staggered = true;
            require(MutantCombatRules.canineStrikes(tick, 0, 1), "lone canine attacks without pack waiting");
        }
        require(staggered, "dogs alternate attack and surrounding roles");
        for (int ticks : activeTicks) require(ticks > 0 && ticks < 80, "every pack member participates and recovers");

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
        System.out.println("Mutant combat scenarios passed: herd morale, mixed kin, surrounding slots, staggered attacks, charge conditions and framed slopes.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
