package com.raidpack.ai.behavior;

/**
 * Offline regression checks for the unified NPC behavior state machine.
 * Verifies strict priority ordering, post-combat settle without patrol leaks,
 * zero-gap handoff into corpse scavenging across GoalSelector's 2-tick cadence,
 * reload extension caps, and clean preemption. No Minecraft started.
 */
public final class NpcBehaviorRulesTest {
    private static int checks;

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static NpcBehaviorRules.Inputs idle() {
        return new NpcBehaviorRules.Inputs(false, false, false, false, false, Integer.MAX_VALUE,
                false, false, false, false, false);
    }

    public static void main(String[] args) {
        // 1. Mode permission invariants.
        check(NpcBehaviorMode.PATROL.allowsPatrol(), "PATROL allows patrol driver");
        check(!NpcBehaviorMode.POST_COMBAT.allowsPatrol(), "POST_COMBAT blocks patrol driver");
        check(!NpcBehaviorMode.SCAVENGE.allowsPatrol(), "SCAVENGE blocks patrol driver");
        check(!NpcBehaviorMode.INVESTIGATE.allowsPatrol(), "INVESTIGATE blocks patrol driver");
        check(!NpcBehaviorMode.COMBAT.allowsPatrol(), "COMBAT blocks patrol driver");
        check(!NpcBehaviorMode.REST.allowsPatrol(), "REST blocks patrol driver");
        check(!NpcBehaviorMode.CONTACT_WAIT.allowsPatrol(), "CONTACT_WAIT blocks patrol driver");
        check(!NpcBehaviorMode.BLOWOUT_HOLD.allowsPatrol(), "BLOWOUT_HOLD blocks patrol driver");

        check(NpcBehaviorMode.SCAVENGE.allowsScavenge() && NpcBehaviorMode.PATROL.allowsScavenge()
                && NpcBehaviorMode.REST.allowsScavenge(), "scavenge allowed only in calm/scavenge modes");
        check(!NpcBehaviorMode.POST_COMBAT.allowsScavenge() && !NpcBehaviorMode.COMBAT.allowsScavenge()
                && !NpcBehaviorMode.INVESTIGATE.allowsScavenge() && !NpcBehaviorMode.BLOWOUT_HOLD.allowsScavenge()
                && !NpcBehaviorMode.CONTACT_WAIT.allowsScavenge(), "priority modes block scavenge");
        check(NpcBehaviorMode.COMBAT.keepsWeaponReady() && NpcBehaviorMode.POST_COMBAT.keepsWeaponReady()
                && NpcBehaviorMode.INVESTIGATE.keepsWeaponReady() && NpcBehaviorMode.BLOWOUT_HOLD.keepsWeaponReady(),
                "threat/alert modes keep weapon ready");
        check(!NpcBehaviorMode.SCAVENGE.keepsWeaponReady() && !NpcBehaviorMode.PATROL.keepsWeaponReady(),
                "scavenge and patrol do not force combat READY over kneeling/travel clips");
        check(!NpcBehaviorMode.PATROL.blocksVirtualization() && NpcBehaviorMode.POST_COMBAT.blocksVirtualization()
                && NpcBehaviorMode.SCAVENGE.blocksVirtualization(), "non-patrol modes block virtualization");

        // 2. Priority hierarchy: COMBAT > BLOWOUT_HOLD > CONTACT_WAIT > INVESTIGATE > POST_COMBAT > SCAVENGE > REST > PATROL.
        var prio = new NpcBehaviorRules.State();
        check(prio.step(10, new NpcBehaviorRules.Inputs(true, true, true, true, true, 5, true, false, true, true, true))
                == NpcBehaviorMode.COMBAT, "COMBAT beats everything");
        check(prio.step(11, new NpcBehaviorRules.Inputs(false, true, true, true, true, 5, true, false, true, true, true))
                == NpcBehaviorMode.BLOWOUT_HOLD, "BLOWOUT_HOLD beats contact/investigate/post-combat");
        check(prio.step(12, new NpcBehaviorRules.Inputs(false, false, true, true, true, 5, true, false, true, true, true))
                == NpcBehaviorMode.CONTACT_WAIT, "CONTACT_WAIT beats investigate/scavenge");
        check(prio.step(13, new NpcBehaviorRules.Inputs(false, false, false, true, true, 5, true, false, true, true, true))
                == NpcBehaviorMode.INVESTIGATE, "INVESTIGATE beats post-combat/scavenge");
        check(prio.step(14, new NpcBehaviorRules.Inputs(false, false, false, false, true, 5, false, false, true, true, true))
                == NpcBehaviorMode.POST_COMBAT, "recent living-attacker hurt enters POST_COMBAT over scavenge/rest");

        // 3. Exact regression for "runs off on patrol right after combat, then walks back to loot":
        // Leaving COMBAT enters POST_COMBAT for POST_COMBAT_TICKS, then hands off DIRECTLY to SCAVENGE
        // with zero PATROL ticks even if GoalSelector takes 2-3 ticks to start NpcScavengeGoal.
        var postFight = new NpcBehaviorRules.State();
        check(postFight.step(100, new NpcBehaviorRules.Inputs(true, false, false, false, false, 999,
                false, false, false, false, false)) == NpcBehaviorMode.COMBAT, "starts in COMBAT");
        for (long t = 101; t < 101 + NpcBehaviorRules.POST_COMBAT_TICKS; t++) {
            boolean wantProbe = postFight.wantsImmediateScavengeProbe(t, false, false, false, false, false, false);
            check(!wantProbe, "does not probe scavenge before POST_COMBAT finishes");
            NpcBehaviorMode mode = postFight.step(t, idle());
            check(mode == NpcBehaviorMode.POST_COMBAT, "holds POST_COMBAT on tick " + t + " (never leaks into PATROL)");
        }
        long endTick = 101 + NpcBehaviorRules.POST_COMBAT_TICKS;
        check(postFight.wantsImmediateScavengeProbe(endTick, false, false, false, false, false, false),
                "arms immediate scavenge probe on exact POST_COMBAT end tick");
        // Tick endTick: corpses exist, GoalSelector has not yet started NpcScavengeGoal (odd tick) -> SCAVENGE handoff!
        check(postFight.step(endTick, new NpcBehaviorRules.Inputs(false, false, false, false, false, 999,
                false, false, false, false, true)) == NpcBehaviorMode.SCAVENGE,
                "zero-gap transition POST_COMBAT -> SCAVENGE on exact end tick");
        // Tick endTick + 1: GoalSelector still pending -> handoff grace keeps SCAVENGE (never leaks into PATROL)!
        check(postFight.wantsImmediateScavengeProbe(endTick + 1, false, false, false, false, false, false),
                "keeps probe active during handoff grace");
        check(postFight.step(endTick + 1, new NpcBehaviorRules.Inputs(false, false, false, false, false, 999,
                false, false, false, false, true)) == NpcBehaviorMode.SCAVENGE,
                "handoff grace prevents 1-tick PATROL leak on odd GoalSelector ticks");
        // Tick endTick + 2: NpcScavengeGoal starts (scavenging=true) and stays continuous across multiple corpses.
        for (long t = endTick + 2; t < endTick + 180; t++) {
            check(postFight.step(t, new NpcBehaviorRules.Inputs(false, false, false, false, false, 999,
                    false, false, true, false, false)) == NpcBehaviorMode.SCAVENGE,
                    "continuous multi-body scavenge stays in SCAVENGE");
        }
        // Once all corpses are looted (scavenging=false), transitions cleanly to PATROL.
        check(postFight.step(endTick + 180, idle()) == NpcBehaviorMode.PATROL,
                "returns cleanly to PATROL after finishing all bodies");

        // 4. POST_COMBAT without nearby corpses transitions cleanly to PATROL (never stuck in SCAVENGE).
        var noCorpses = new NpcBehaviorRules.State();
        noCorpses.step(200, new NpcBehaviorRules.Inputs(true, false, false, false, false, 999,
                false, false, false, false, false));
        check(noCorpses.step(201, idle()) == NpcBehaviorMode.POST_COMBAT, "enters POST_COMBAT");
        check(noCorpses.step(201 + NpcBehaviorRules.POST_COMBAT_TICKS, idle()) == NpcBehaviorMode.PATROL,
                "no corpses after POST_COMBAT resumes PATROL directly");

        // 5. Reloading extends POST_COMBAT until finished, capped by POST_COMBAT_MAX_RELOAD_TICKS.
        var reloadState = new NpcBehaviorRules.State();
        reloadState.step(300, new NpcBehaviorRules.Inputs(true, false, false, false, false, 999,
                false, false, false, false, false));
        reloadState.step(301, new NpcBehaviorRules.Inputs(false, false, false, false, false, 999,
                true, false, false, false, false));
        check(reloadState.step(301 + NpcBehaviorRules.POST_COMBAT_TICKS + 10,
                new NpcBehaviorRules.Inputs(false, false, false, false, false, 999,
                        true, false, false, false, true)) == NpcBehaviorMode.POST_COMBAT,
                "active reload extends POST_COMBAT past baseline settle");
        check(reloadState.step(301 + NpcBehaviorRules.POST_COMBAT_MAX_RELOAD_TICKS,
                new NpcBehaviorRules.Inputs(false, false, false, false, false, 999,
                        true, false, false, false, true)) == NpcBehaviorMode.SCAVENGE,
                "reload extension respects hard cap and hands off to SCAVENGE");

        // 6. Dead attacker (hurtByLivingAttacker=false) does NOT paralyze post-combat transitions.
        var deadHurter = new NpcBehaviorRules.State();
        check(deadHurter.step(400, new NpcBehaviorRules.Inputs(false, false, false, false, false, 10,
                false, false, false, false, false)) == NpcBehaviorMode.PATROL,
                "dead attacker timestamp never traps NPC in post-combat");

        // 7. Shambling infected skip tactical POST_COMBAT settle and never scavenge.
        var zombie = new NpcBehaviorRules.State();
        zombie.step(500, new NpcBehaviorRules.Inputs(true, false, false, false, false, 999,
                false, true, false, false, false));
        check(zombie.step(501, new NpcBehaviorRules.Inputs(false, false, false, false, false, 999,
                false, true, false, false, true)) == NpcBehaviorMode.PATROL,
                "shambling infected skip tactical POST_COMBAT and resume shambling");

        // 8. Finishing INVESTIGATE next to corpses hands off directly to SCAVENGE without leaking to PATROL.
        var inv = new NpcBehaviorRules.State();
        check(inv.step(600, new NpcBehaviorRules.Inputs(false, false, false, true, false, 999,
                false, false, false, false, false)) == NpcBehaviorMode.INVESTIGATE, "enters INVESTIGATE");
        check(inv.wantsImmediateScavengeProbe(601, false, false, false, false, false, false),
                "arms probe when leaving INVESTIGATE");
        check(inv.step(601, new NpcBehaviorRules.Inputs(false, false, false, false, false, 999,
                false, false, false, false, true)) == NpcBehaviorMode.SCAVENGE,
                "INVESTIGATE -> SCAVENGE handoff is seamless");
        // Mid-scavenge enemy spotted -> immediate COMBAT preemption.
        check(inv.step(602, new NpcBehaviorRules.Inputs(true, false, false, false, false, 999,
                false, false, true, false, true)) == NpcBehaviorMode.COMBAT,
                "COMBAT immediately preempts SCAVENGE");

        // 9. REST yields to PATROL cleanly when finished and yields immediately to higher modes.
        var rest = new NpcBehaviorRules.State();
        check(rest.step(700, new NpcBehaviorRules.Inputs(false, false, false, false, false, 999,
                false, false, false, true, false)) == NpcBehaviorMode.REST, "enters REST");
        check(rest.step(701, new NpcBehaviorRules.Inputs(false, false, false, true, false, 999,
                false, false, false, true, false)) == NpcBehaviorMode.INVESTIGATE, "INVESTIGATE preempts REST");

        System.out.println("NPC behavior state machine: " + checks + " checks passed (no Minecraft started).");
    }
}
