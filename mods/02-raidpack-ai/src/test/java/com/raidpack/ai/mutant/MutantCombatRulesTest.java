package com.raidpack.ai.mutant;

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

        for (String kind : new String[]{"boar", "cat", "chimera", "dog", "flesh",
                "krovosos", "pseudodog", "pseudogigant", "snork", "tushkan"}) {
            var swing = MutantAttack.MELEE.timing(kind);
            require(swing.impactTick() >= 5 && swing.impactTick() < swing.durationTicks() - 3,
                    kind + " lands after the entrance blend and before the return");
            require(swing.readyAt(120) == 120 + swing.durationTicks() + 16,
                    kind + " has a full recovery after the last clip frame");
            require(gapAtImpact(kind, swing.impactTick(), .24) <= 1.4,
                    kind + " can reach a player walking directly backwards from the edge of melee range");
            require(gapAtImpact(kind, swing.impactTick(), .45) > 1.4,
                    kind + " can be outranged by a fast retreat");
        }
        require(MutantCombatRules.meleeAdvance(.9, 0, 1.4, .38) == 0,
                "close stationary prey needs no forward step");
        require(MutantCombatRules.meleeAdvance(8, 3.6, 1.4, .38) == 0,
                "the windup cannot indefinitely follow a fleeing target");
        require(MutantCombatRules.inMeleeArc(1, 1), "straight retreat stays in front of the attack");
        require(!MutantCombatRules.inMeleeArc(.2, 1) && !MutantCombatRules.inMeleeArc(-1, 1),
                "sideways and rear dodges can leave the committed attack arc");
        var boar = MutantAttack.MELEE.timing("boar");
        require(boar.durationTicks() == 23 && boar.impactTick() == 7,
                "boar keeps the authored standing swing speed and impact progress");
        var slam = MutantAttack.SLAM.timing("pseudogigant");
        require(slam.durationTicks() == 33 && slam.impactTick() == 17,
                "pseudogiant's stomp connects midway through the accelerated kick");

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
        require(MutantSlopeRules.thinBarrier(1.0, 1.0, 0.088), "thin ZCraft metal fence is classified as a barrier");
        require(MutantSlopeRules.thinBarrier(0.125, 1.0, 0.125), "iron bar post is classified as a barrier");
        require(!MutantSlopeRules.thinBarrier(1.0, 0.5, 1.0), "a half-slab curb is not a vertical barrier");
        require(!MutantSlopeRules.thinBarrier(1.0, 1.0, 1.0), "a full solid block is not a thin barrier");

        // Anomaly avoidance: passive sight ignores sheltered prey, specials never leap/charge into hazards,
        // and prolonged standoffs at an anomaly border disengage instead of piling up.
        require(MutantCombatRules.allowSightTarget(false), "prey on safe ground can be acquired by sight");
        require(!MutantCombatRules.allowSightTarget(true), "prey inside an anomaly is not acquired by passive sight");
        require(!MutantCombatRules.shouldBreakHazardPursuit(20, true, false), "brief standoff keeps pressure at edge");
        require(MutantCombatRules.shouldBreakHazardPursuit(MutantCombatRules.ANOMALY_STANDOFF_TICKS, true, false),
                "prolonged standoff against anomaly-sheltered prey disengages");
        require(MutantCombatRules.shouldBreakHazardPursuit(30, true, true),
                "taking fire from an anomaly-sheltered shooter breaks off faster");
        require(!MutantCombatRules.shouldBreakHazardPursuit(200, false, true),
                "prey outside anomaly hazards never triggers hazard disengage");
        require(MutantCombatRules.allowSpecialAdvance(false, false), "clear lane allows lunge and charge");
        require(!MutantCombatRules.allowSpecialAdvance(true, false), "target in anomaly forbids lunge and charge");
        require(!MutantCombatRules.allowSpecialAdvance(false, true), "anomaly along lane forbids lunge and charge");
        require(MutantCombatRules.allowMeleeStep(false) && !MutantCombatRules.allowMeleeStep(true),
                "melee windup advance stops before stepping into an anomaly");

        // Underground mutant 3D territory containment (NII Agroprom lab snorks & bloodsuckers)
        UndergroundMutantRules.Bounds lower = new UndergroundMutantRules.Bounds(-5315, -5155, 48, 55, 2392, 2604);
        require(UndergroundMutantRules.allowsThreat(lower, -5280.5, 49.0, 2450.5),
                "underground mutant engages a player inside the lower lab");
        require(!UndergroundMutantRules.allowsThreat(lower, -5280.5, 72.0, 2450.5),
                "underground mutant ignores surface gunfire and surface players above the lab");
        require(!UndergroundMutantRules.allowsStrollTarget(lower, -5218.5, 58.0, 2606.5),
                "underground mutant cannot wander up the exit spiral shaft");
        require(UndergroundMutantRules.shouldReturnHome(lower, -5218.5, 55.5, 2600.0),
                "climbing above soft ceiling triggers immediate return underground");
        require(!UndergroundMutantRules.allowsThreat(lower, -5218.5, 55.5, 2600.0),
                "threat above soft ceiling is rejected so mutants never ping-pong on stairs");
        for (double y = 45.0; y <= 60.0; y += 0.1) {
            if (UndergroundMutantRules.allowsThreat(lower, -5250.5, y, 2500.5)) {
                require(!UndergroundMutantRules.shouldReturnHome(lower, -5250.5, y, 2500.5),
                        "allowed threat height must never immediately trigger return-home at y=" + y);
            }
        }
        require(UndergroundMutantRules.safeInsideInterior(lower, -5250.5, 54.0, 2500.5),
                "interior lab floor clears return-home hysteresis");
        require(!UndergroundMutantRules.safeInsideInterior(lower, -5250.5, 55.1, 2500.5),
                "top edge near soft ceiling stays in return-home until back inside");
        require(lower.isHardBreach(-5218.5, 57.0, 2600.0),
                "climbing past hard ceiling triggers safety clamp back underground");
        require(!lower.isHardBreach(-5280.5, 49.0, 2450.5),
                "normal patrol inside the lab is never treated as a breach");

        // Continuous prey panic hysteresis without 4-second halts
        require(MutantCombatRules.stepFearTicks(1, true, 25 * 25, true) == MutantCombatRules.FEAR_TICKS,
                "visible danger inside 20..30m hysteresis refreshes panic smoothly without dropping to 0");
        require(MutantCombatRules.stepFearTicks(10, true, 12 * 12, false) == 9,
                "close unseen danger keeps panic ticking");
        require(MutantCombatRules.stepFearTicks(10, true, 31 * 31, true) == 0,
                "danger beyond break range clears panic");
        require(MutantCombatRules.stepFearTicks(10, false, 5 * 5, true) == 0,
                "invalid/creative/spectator danger clears panic immediately");

        // Cylinder/AABB melee reach (vertical body overlap separated from horizontal reach)
        require(MutantCombatRules.withinMeleeReach(0.7 * 0.7, 1.125, 0.0, 0.65, 1.0, 2.8),
                "tushkan reaches a player standing on a 1-block step");
        require(MutantCombatRules.withinMeleeReach(1.1 * 1.1, 1.30, 0.0, 1.85, 1.5, 3.3),
                "bloodsucker reaches a player standing on a 1.5-block crate");
        require(MutantCombatRules.withinMeleeReach(1.1 * 1.1, 1.35, 0.0, 1.90, 1.5, 3.3),
                "pseudogiant reaches a player standing on a 1.5-block crate");
        require(!MutantCombatRules.withinMeleeReach(0.5 * 0.5, 1.35, 0.0, 1.90, 2.8, 4.6),
                "high roof above mutant reach stays safe from melee");

        // Pseudogiant cylindrical slam shockwave (no diagonal box inflation or upper-floor hits)
        require(MutantCombatRules.inSlamShockwave(7.5, 0.0, 0.0), "slam reaches full 7.5m cardinal inner radius");
        require(!MutantCombatRules.inSlamShockwave(7.6, 0.0, 0.0), "inner slam stops past 7.5m");
        require(!MutantCombatRules.inSlamShockwave(5.5, 0.0, 5.5),
                "slam uses true 7.5m circle instead of inflated diagonal box");
        require(!MutantCombatRules.inSlamShockwave(1.0, 4.0, 1.0),
                "ground shockwave does not hit creatures on an upper floor");

        // Distance-scaled lunges for snork, chimera and cat
        var chimeraClose = MutantCombatRules.lungeImpulse("chimera", 4.0, 0.0, false);
        var chimeraFar = MutantCombatRules.lungeImpulse("chimera", 10.0, 0.0, false);
        require(chimeraClose != null && chimeraFar != null && chimeraClose.horizontal() < chimeraFar.horizontal() * 0.7,
                "close chimera lunge scales down instead of overshooting 10m");
        var snorkOpen = MutantCombatRules.lungeImpulse("snork", 6.0, 0.0, false);
        var snorkLab = MutantCombatRules.lungeImpulse("snork", 6.0, 0.0, true);
        require(snorkOpen != null && snorkLab != null && snorkLab.vertical() < snorkOpen.vertical(),
                "low ceiling flattens underground snork leap arc");
        require(MutantCombatRules.lungeImpulse("boar", 6.0, 0.0, false) == null,
                "non-leaping species never compute lunge impulse");

        // Species-differentiated senses, rear stealth and noise investigation
        double dogFront = MutantCombatRules.sightRange("dog", 0, false, false, false, 1.0, false);
        double dogSprint = MutantCombatRules.sightRange("dog", 0, false, false, true, 1.0, false);
        double dogBehindCrouch = MutantCombatRules.sightRange("dog", 170, true, false, false, 1.0, false);
        double chimeraFront = MutantCombatRules.sightRange("chimera", 0, false, false, false, 1.0, false);
        double chimeraNight = MutantCombatRules.sightRange("chimera", 0, false, false, false, 0.42, false);
        require(dogFront < chimeraFront && dogSprint > dogFront * 1.3,
                "blind dog has shorter calm sight than apex predators and reacts strongly to sprinting");
        require(dogBehindCrouch < 8.0 && dogBehindCrouch < dogFront * 0.4,
                "crouching behind a mutant allows stealthy approach");
        require(chimeraNight < chimeraFront && chimeraNight > chimeraFront * 0.75,
                "darkness modestly reduces mutant sight without blinding nocturnal predators");
        require(MutantCombatRules.investigateTicks(50) > MutantCombatRules.investigateTicks(10),
                "distant gunshot investigation allows more approach time");

        checkBloodsuckerRules();
        checkPseudogiantRules();
        checkChimeraRules();
        checkPackMutantRules();
        checkAntiStrafeCombat();

        System.out.println("Mutant combat scenarios passed: pursuit, threat memory, pack approaches, herd morale, charge, attack timing, recovery, prey panic, framed slopes, anomaly avoidance, underground containment, melee reach, slam, lunges, senses, bloodsucker predator stealth, pseudogiant apex tactics, chimera acrobatic pounces, pack mutant roles/psy-defense and anti-strafe interception/running attacks.");
    }

    private static void checkAntiStrafeCombat() {
        // Running-attack timings exist for every species with valid blend margins and faster cadence than stand attacks.
        for (String kind : new String[]{"boar", "cat", "chimera", "dog", "flesh",
                "krovosos", "pseudodog", "pseudogigant", "snork", "tushkan"}) {
            var runSwing = MutantAttack.MELEE_MOVE.timing(kind);
            var standSwing = MutantAttack.MELEE.timing(kind);
            require(runSwing != null, kind + " has running-attack timing");
            require(runSwing.impactTick() >= 4 && runSwing.impactEndTick() <= runSwing.durationTicks() - 3,
                    kind + " running attack connects inside smooth entry/exit blend margins");
            require(runSwing.readyAt(0) < standSwing.readyAt(0),
                    kind + " running attack recovers faster than stationary attack_stand");
        }

        // Predictive intercept leads laterally ahead of a strafing target instead of aiming at its past spot.
        var lead = MutantCombatRules.interceptPoint(0, 0, 0, 5, 0.22, 0, 0.32, 10, 0.78);
        require(lead.x() > 1.2 && lead.x() < 3.5 && Math.abs(lead.z() - 5.0) < 0.01,
                "intercept cuts ahead of a right-strafing player: " + lead);
        // Approaching prey never pushes the intercept behind the predator.
        var closing = MutantCombatRules.interceptPoint(0, 0, 0, 4, 0, -0.25, 0.32, 10, 0.78);
        require(closing.z() > 1.5, "approaching target keeps intercept ahead of the mutant: " + closing);

        // Velocity-led snork leap intercepts a steadily strafing walking player, while a reactive reversal dodges it.
        var snorkLab = MutantCombatRules.lungeImpulse("snork", 5.5, 0.0, true);
        require(snorkLab != null, "snork lab leap valid at 5.5m");
        double air = MutantCombatRules.lungeAirTicks(snorkLab.vertical(), 0.0);
        require(air >= 7.0 && air <= 11.0, "low-ceiling leap air time matches Minecraft gravity: " + air);
        var aim = MutantCombatRules.lungeAimPoint(0, 0, 0, 5.5, 0.216, 0, air, 0.78);
        double steadyPlayerX = 0.216 * air;
        double pounceReach = MutantCombatRules.pounceReach(0.75, 0.6);
        require(Math.hypot(aim.x() - steadyPlayerX, aim.z() - 5.5) < pounceReach,
                "predicted snork leap lands inside pounce reach against steady strafing");
        double reverseDodgeX = -0.26 * air;
        require(Math.hypot(aim.x() - reverseDodgeX, aim.z() - 5.5) > pounceReach,
                "reactive opposite-direction dodge after takeoff still evades the leap");

        // Pack cutoff puts slot 0 on direct intercept and wingmen ahead of the player's strafe lane on opposite sides.
        require(MutantCombatRules.canPackFlank("snork") && MutantCombatRules.canPackFlank("cat")
                && MutantCombatRules.canPackFlank("dog"), "pack predators coordinate cutoffs");
        require(MutantCombatRules.packCutoffPoint(0, 0, 0, 6, 0.22, 0, 0, false) == null,
                "lead hunter intercepts directly");
        var wing1 = MutantCombatRules.packCutoffPoint(0, 0, 0, 6, 0.22, 0, 1, false);
        var wing2 = MutantCombatRules.packCutoffPoint(0, 0, 0, 6, 0.22, 0, 2, false);
        require(wing1 != null && wing2 != null && wing1.x() > 1.0 && wing2.x() > 1.0
                && (wing1.z() - 6.0) * (wing2.z() - 6.0) < 0,
                "wingmen cut off ahead of the player's strafe direction on alternating flanks");

        // Species-aware melee arcs & point-blank overlap grace.
        require(MutantCombatRules.inMeleeArc("snork", Math.cos(Math.toRadians(72)), 1.0, 0.9),
                "sweeping claw attack covers 72 degrees");
        require(!MutantCombatRules.inMeleeArc("snork", Math.cos(Math.toRadians(82)), 1.0, 0.5),
                "wide flanks outside sweep arc still evade");
        require(MutantCombatRules.inMeleeArc("dog", -0.05, 0.5 * 0.5, 0.9),
                "torso-to-torso overlap does not whiff at point-blank range");

        // 2D kinematic combat simulation: casual left-right strafing (walking 4.32 b/s oscillating every 1.2s)
        // must be punished with real melee hits across all 10 species instead of infinite whiffing.
        double[][] speciesSpecs = {
                // width, pursueMult
                {1.20, 1.55}, // boar
                {0.75, 1.75}, // cat
                {1.30, 1.68}, // chimera
                {0.75, 1.70}, // dog
                {1.20, 1.65}, // flesh
                {0.80, 1.90}, // krovosos
                {0.99, 1.68}, // pseudodog
                {0.90, PseudogiantRules.PRESS_SPEED}, // pseudogigant
                {0.75, 1.60}, // snork
                {0.45, 1.65}  // tushkan
        };
        String[] speciesIds = {"boar", "cat", "chimera", "dog", "flesh",
                "krovosos", "pseudodog", "pseudogigant", "snork", "tushkan"};
        for (int i = 0; i < speciesIds.length; i++) {
            String kind = speciesIds[i];
            double width = speciesSpecs[i][0];
            double mult = speciesSpecs[i][1];
            int strafeHits = simulateLeftRightStrafe(kind, width, mult, 0.216, 120);
            int minExpected = "pseudogigant".equals(kind) ? 1 : 2;
            require(strafeHits >= minExpected,
                    kind + " must reliably hit a walking left-right strafer (got " + strafeHits + " hits in 6s)");
            if (!"pseudogigant".equals(kind) && !"flesh".equals(kind)) {
                int circleHits = simulateCircleStrafe(kind, width, mult, 0.216, 2.2, 120);
                require(circleHits >= 2,
                        kind + " must intercept a walking circle-strafer (got " + circleHits + " hits in 6s)");
            }
        }
        // Even against a sprinting (5.61 b/s) oscillating strafer, fast predators still land hits.
        for (String fast : new String[]{"snork", "dog", "pseudodog", "cat", "chimera", "krovosos"}) {
            double width = "chimera".equals(fast) ? 1.30 : "pseudodog".equals(fast) ? 0.99
                    : "krovosos".equals(fast) ? 0.80 : 0.75;
            double mult = "krovosos".equals(fast) ? 1.90 : "cat".equals(fast) ? 1.75
                    : "dog".equals(fast) ? 1.70 : "snork".equals(fast) ? 1.60 : 1.68;
            int sprintHits = simulateLeftRightStrafe(fast, width, mult, 0.281, 140);
            require(sprintHits >= 1,
                    fast + " must catch a sprinting oscillating strafer (got " + sprintHits + " hits in 7s)");
        }
    }

    /** Offline 2D simulation mirroring MutantMoveControl + MutantCombatGoal against a left-right strafing player. */
    private static int simulateLeftRightStrafe(String kind, double width, double speedMult,
                                               double playerSpeed, int ticks) {
        double mx = 0.0, mz = 0.0, mvx = 0.0, mvz = 0.0;
        float yaw = 0.0F;
        double px = 0.0, pz = 4.5, prevPx = px, prevPz = pz, tvx = 0.0, tvz = 0.0;
        int hits = 0;
        int attackTick = -1;
        int readyAt = 0;
        boolean connected = false;
        float strikeYaw = 0.0F;
        var timing = MutantAttack.MELEE_MOVE.timing(kind);
        var gait = MutantLocomotion.gait(kind);
        double runSpeed = MutantCombatRules.expectedRunSpeedPerTick(kind, speedMult);
        double triggerReach = MutantCombatRules.meleeTriggerReach(kind, width, 0.6, true);
        double impactReach = MutantCombatRules.meleeImpactReach(kind, width, 0.6);
        double pointBlank = (width + 0.6) * 0.5 + 0.25;
        int commit = MutantCombatRules.attackCommitTicks(kind, true);
        float trackTurn = MutantCombatRules.attackTrackTurnDegrees(kind);
        double[] steered = new double[2];

        for (int t = 0; t < ticks; t++) {
            // Player jukes left-right every 24 ticks (1.2s) while gently backpedaling when mob closes in.
            double dir = ((t / 24) % 2 == 0) ? 1.0 : -1.0;
            double rx = px - mx, rz = pz - mz;
            double dist = Math.hypot(rx, rz);
            double awayX = dist > 1.0E-4 ? rx / dist : 0.0;
            double awayZ = dist > 1.0E-4 ? rz / dist : 1.0;
            double perpX = -awayZ * dir, perpZ = awayX * dir;
            double backBias = dist < 2.2 ? 0.35 : 0.0;
            double stepX = perpX * (1.0 - backBias) + awayX * backBias;
            double stepZ = perpZ * (1.0 - backBias) + awayZ * backBias;
            double stepLen = Math.hypot(stepX, stepZ);
            px += (stepX / stepLen) * playerSpeed;
            pz += (stepZ / stepLen) * playerSpeed;

            double rawVx = px - prevPx, rawVz = pz - prevPz;
            tvx = tvx * 0.55 + rawVx * 0.45;
            tvz = tvz * 0.55 + rawVz * 0.45;
            prevPx = px;
            prevPz = pz;

            boolean locked = false;
            double wishX = 0.0, wishZ = 0.0;
            if (attackTick >= 0) {
                int elapsed = t - attackTick;
                if (elapsed >= timing.durationTicks()) {
                    attackTick = -1;
                } else if (elapsed <= timing.impactEndTick()) {
                    if (elapsed >= timing.impactTick() && !connected) {
                        double dx = px - mx, dz = pz - mz;
                        double dSqr = dx * dx + dz * dz;
                        double fx = -Math.sin(Math.toRadians(strikeYaw));
                        double fz = Math.cos(Math.toRadians(strikeYaw));
                        if (dSqr <= impactReach * impactReach
                                && MutantCombatRules.inMeleeArc(kind, dx * fx + dz * fz, dSqr, pointBlank)) {
                            connected = true;
                            hits++;
                        }
                    }
                    if (!connected) {
                        locked = true;
                        boolean tracking = elapsed < Math.max(1, timing.impactTick() - commit);
                        if (tracking) {
                            int rem = Math.max(1, timing.impactTick() - elapsed);
                            double aimX = px + tvx * Math.min(rem, 4) * 0.70;
                            double aimZ = pz + tvz * Math.min(rem, 4) * 0.70;
                            float desired = (float) Math.toDegrees(Math.atan2(aimZ - mz, aimX - mx)) - 90.0F;
                            strikeYaw = MutantLocomotion.steerYaw(strikeYaw, desired, trackTurn, 1.0F);
                        }
                        yaw = MutantLocomotion.steerYaw(yaw, strikeYaw, trackTurn, 1.0F);
                        double fx = -Math.sin(Math.toRadians(strikeYaw));
                        double fz = Math.cos(Math.toRadians(strikeYaw));
                        double fwdGap = (px - mx) * fx + (pz - mz) * fz;
                        double fwdVel = tvx * fx + tvz * fz;
                        double adv = MutantCombatRules.runningAttackAdvance(fwdGap, fwdVel, impactReach, runSpeed);
                        wishX = fx * adv;
                        wishZ = fz * adv;
                    }
                }
            }
            if (!locked) {
                double dx = px - mx, dz = pz - mz;
                if (attackTick < 0 && t >= readyAt && dx * dx + dz * dz <= triggerReach * triggerReach) {
                    attackTick = t;
                    readyAt = (int) timing.readyAt(t);
                    connected = false;
                    strikeYaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0F;
                }
                var intercept = MutantCombatRules.interceptPoint(mx, mz, px, pz, tvx, tvz, runSpeed, 10.0, 0.78);
                float targetYaw = (float) Math.toDegrees(Math.atan2(intercept.z() - mz, intercept.x() - mx)) - 90.0F;
                yaw = MutantLocomotion.steerYaw(yaw, targetYaw, gait.turnDegrees() * 1.30F, Math.min(0.70F, gait.ease() * 1.25F));
                float app = MutantLocomotion.combatApproachSpeed(yaw, targetYaw, Math.hypot(intercept.x() - mx, intercept.z() - mz), false);
                double fx = -Math.sin(Math.toRadians(yaw));
                double fz = Math.cos(Math.toRadians(yaw));
                wishX = fx * runSpeed * app;
                wishZ = fz * runSpeed * app;
            }
            float acc = locked ? MutantCombatRules.ATTACK_ACCELERATION : gait.accelerate();
            float brk = locked ? MutantCombatRules.ATTACK_BRAKING : gait.brake();
            MutantLocomotion.steerPlanar(mvx, mvz, wishX, wishZ, acc, brk, steered);
            mvx = steered[0];
            mvz = steered[1];
            mx += mvx;
            mz += mvz;
        }
        return hits;
    }

    /** Offline 2D simulation against a player circling steadily around the arena. */
    private static int simulateCircleStrafe(String kind, double width, double speedMult,
                                            double playerSpeed, double radius, int ticks) {
        double mx = 0.0, mz = 0.0, mvx = 0.0, mvz = 0.0;
        float yaw = 0.0F;
        double angle = 0.0;
        double omega = playerSpeed / radius;
        double px = radius, pz = 0.0, prevPx = px, prevPz = pz, tvx = 0.0, tvz = 0.0;
        int hits = 0, attackTick = -1, readyAt = 0;
        boolean connected = false;
        float strikeYaw = 0.0F;
        var timing = MutantAttack.MELEE_MOVE.timing(kind);
        var gait = MutantLocomotion.gait(kind);
        double runSpeed = MutantCombatRules.expectedRunSpeedPerTick(kind, speedMult);
        double triggerReach = MutantCombatRules.meleeTriggerReach(kind, width, 0.6, true);
        double impactReach = MutantCombatRules.meleeImpactReach(kind, width, 0.6);
        double pointBlank = (width + 0.6) * 0.5 + 0.25;
        int commit = MutantCombatRules.attackCommitTicks(kind, true);
        float trackTurn = MutantCombatRules.attackTrackTurnDegrees(kind);
        double[] steered = new double[2];

        for (int t = 0; t < ticks; t++) {
            angle += omega;
            px = Math.cos(angle) * radius;
            pz = Math.sin(angle) * radius;
            tvx = tvx * 0.55 + (px - prevPx) * 0.45;
            tvz = tvz * 0.55 + (pz - prevPz) * 0.45;
            prevPx = px;
            prevPz = pz;

            boolean locked = false;
            double wishX = 0.0, wishZ = 0.0;
            if (attackTick >= 0) {
                int elapsed = t - attackTick;
                if (elapsed >= timing.durationTicks()) {
                    attackTick = -1;
                } else if (elapsed <= timing.impactEndTick()) {
                    if (elapsed >= timing.impactTick() && !connected) {
                        double dx = px - mx, dz = pz - mz;
                        double dSqr = dx * dx + dz * dz;
                        double fx = -Math.sin(Math.toRadians(strikeYaw));
                        double fz = Math.cos(Math.toRadians(strikeYaw));
                        if (dSqr <= impactReach * impactReach
                                && MutantCombatRules.inMeleeArc(kind, dx * fx + dz * fz, dSqr, pointBlank)) {
                            connected = true;
                            hits++;
                        }
                    }
                    if (!connected) {
                        locked = true;
                        boolean tracking = elapsed < Math.max(1, timing.impactTick() - commit);
                        if (tracking) {
                            int rem = Math.max(1, timing.impactTick() - elapsed);
                            double aimX = px + tvx * Math.min(rem, 4) * 0.70;
                            double aimZ = pz + tvz * Math.min(rem, 4) * 0.70;
                            float desired = (float) Math.toDegrees(Math.atan2(aimZ - mz, aimX - mx)) - 90.0F;
                            strikeYaw = MutantLocomotion.steerYaw(strikeYaw, desired, trackTurn, 1.0F);
                        }
                        yaw = MutantLocomotion.steerYaw(yaw, strikeYaw, trackTurn, 1.0F);
                        double fx = -Math.sin(Math.toRadians(strikeYaw));
                        double fz = Math.cos(Math.toRadians(strikeYaw));
                        double adv = MutantCombatRules.runningAttackAdvance(
                                (px - mx) * fx + (pz - mz) * fz, tvx * fx + tvz * fz, impactReach, runSpeed);
                        wishX = fx * adv;
                        wishZ = fz * adv;
                    }
                }
            }
            if (!locked) {
                double dx = px - mx, dz = pz - mz;
                if (attackTick < 0 && t >= readyAt && dx * dx + dz * dz <= triggerReach * triggerReach) {
                    attackTick = t;
                    readyAt = (int) timing.readyAt(t);
                    connected = false;
                    strikeYaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0F;
                }
                var intercept = MutantCombatRules.interceptPoint(mx, mz, px, pz, tvx, tvz, runSpeed, 10.0, 0.78);
                float targetYaw = (float) Math.toDegrees(Math.atan2(intercept.z() - mz, intercept.x() - mx)) - 90.0F;
                yaw = MutantLocomotion.steerYaw(yaw, targetYaw, gait.turnDegrees() * 1.30F, Math.min(0.70F, gait.ease() * 1.25F));
                float app = MutantLocomotion.combatApproachSpeed(yaw, targetYaw, Math.hypot(intercept.x() - mx, intercept.z() - mz), false);
                double fx = -Math.sin(Math.toRadians(yaw));
                double fz = Math.cos(Math.toRadians(yaw));
                wishX = fx * runSpeed * app;
                wishZ = fz * runSpeed * app;
            }
            float acc = locked ? MutantCombatRules.ATTACK_ACCELERATION : gait.accelerate();
            float brk = locked ? MutantCombatRules.ATTACK_BRAKING : gait.brake();
            MutantLocomotion.steerPlanar(mvx, mvz, wishX, wishZ, acc, brk, steered);
            mvx = steered[0];
            mvz = steered[1];
            mx += mvx;
            mz += mvz;
        }
        return hits;
    }

    private static void checkBloodsuckerRules() {
        // Cloak entry gates
        require(BloodsuckerRules.canEnterCloak(0, false, 5.0, true, false),
                "bloodsucker enters optical cloak beyond visible threshold");
        require(!BloodsuckerRules.canEnterCloak(0, false, 2.5, true, false),
                "bloodsucker does not cloak point-blank in plain sight");
        require(BloodsuckerRules.canEnterCloak(0, false, 2.8, false, false),
                "bloodsucker can re-cloak closer once line of sight is broken");
        require(!BloodsuckerRules.canEnterCloak(10, false, 12.0, true, false),
                "cloak cooldown blocks immediate re-stealth");
        require(!BloodsuckerRules.canEnterCloak(0, true, 12.0, true, false),
                "mid-swing bloodsucker cannot cloak");
        require(!BloodsuckerRules.canEnterCloak(0, false, 12.0, true, true),
                "bloodsucker does not start stealth ambush against anomaly-sheltered target");

        // Ambush reveal triggers right before contact (slightly wider from the front)
        require(BloodsuckerRules.shouldAmbushReveal(3.0, true, -0.8),
                "rear ambush reveals right before claw strike");
        require(!BloodsuckerRules.shouldAmbushReveal(3.6, true, -0.8),
                "rear stalk stays fully invisible until close strike threshold");
        require(BloodsuckerRules.shouldAmbushReveal(3.6, true, 0.8),
                "frontal approach reveals slightly earlier for reaction window");
        require(!BloodsuckerRules.shouldAmbushReveal(2.5, false, 0.9),
                "occluded bloodsucker behind a wall does not waste ambush reveal");

        // Target gaze dot and curved flanking around the prey's blind spot
        double front = BloodsuckerRules.targetFrontDot(0, 0, 0, 1, 0, 10);
        double rear = BloodsuckerRules.targetFrontDot(0, 0, 0, 1, 0, -10);
        require(front > 0.99 && rear < -0.99, "gaze dot distinguishes front from rear");
        var frontFlank = BloodsuckerRules.flankWaypoint(0, 10, 0, 0, 0, 1, 1, false);
        require(Math.abs(frontFlank.x()) > 3.5, "frontal cloaked approach peels off the player's barrel: " + frontFlank);
        var rearDive = BloodsuckerRules.flankWaypoint(0, -10, 0, 0, 0, 1, 1, false);
        require(Math.abs(rearDive.x()) < 0.01 && Math.abs(rearDive.z()) < 0.01,
                "bloodsucker behind the prey dives directly onto the back");
        var kinOrbit = BloodsuckerRules.flankWaypoint(0, -10, 0, 0, 0, 1, 1, true);
        require(Math.hypot(kinOrbit.x(), kinOrbit.z()) >= 5.0,
                "second bloodsucker holds a wider pincer orbit while a kin presses close");

        // Speed & agility: bloodsucker outruns every other mutant decisively without skating past ~10 b/s
        require(MutantCombatRules.baseSpeed("krovosos") > MutantCombatRules.baseSpeed("chimera")
                        && MutantCombatRules.baseSpeed("chimera") > MutantCombatRules.baseSpeed("dog"),
                "bloodsucker has the highest predator base speed");
        double krovososAmbushBps = Math.pow(MutantCombatRules.baseSpeed("krovosos"), 2)
                * BloodsuckerRules.AMBUSH_LUNGE_SPEED * 44.053D;
        double chimeraBps = Math.pow(MutantCombatRules.baseSpeed("chimera"), 2) * 1.68D * 44.053D;
        require(BloodsuckerRules.AMBUSH_LUNGE_SPEED > BloodsuckerRules.STALK_FLANK_SPEED
                        && BloodsuckerRules.STALK_FLANK_SPEED >= 1.70
                        && krovososAmbushBps > chimeraBps && krovososAmbushBps < 10.5D,
                "bloodsucker stays fastest without overshooting or skating past animation limits: " + krovososAmbushBps);

        // Pair pincer always puts slot 0 and slot 1 on opposite flanks regardless of solo preference
        for (int soloA : new int[]{-1, 1}) for (int soloB : new int[]{-1, 1}) for (int parity : new int[]{-1, 1}) {
            int s0 = BloodsuckerRules.packFlankSide(0, 2, soloA, parity);
            int s1 = BloodsuckerRules.packFlankSide(1, 2, soloB, parity);
            require(s0 * s1 == -1, "bloodsucker pair always flanks from opposite sides");
        }

        // Post-strike diagonal disengage and gunfire-disrupted weave/counter-rush
        var breakLeft = BloodsuckerRules.disengageWaypoint(0, 2, 0, 0, 0, 1, 1);
        var breakRight = BloodsuckerRules.disengageWaypoint(0, 2, 0, 0, 0, 1, -1);
        require(breakLeft.z() > 5.0 && breakLeft.x() * breakRight.x() < 0,
                "disengage darts diagonally away and mirrors cleanly on opposite flank side");
        require(BloodsuckerRules.shouldCounterRush(5.0, 0.8F),
                "healthy disrupted bloodsucker rushes close shooter");
        require(!BloodsuckerRules.shouldCounterRush(5.0, 0.25F),
                "heavily wounded bloodsucker weaves instead of face-tanking");
        require(!BloodsuckerRules.shouldCounterRush(12.0, 1.0F),
                "mid-range disrupted bloodsucker weaves rather than jogging straight into gunfire");
        var weave = BloodsuckerRules.evadeWeaveWaypoint(0, 12, 0, 0, 5L, 1);
        require(Math.hypot(weave.x(), weave.z()) < 12.0, "evasive weave still closes distance");

        // Smooth optical cloak step rates, full invisibility, transition window and shadows
        float c = 0.0F;
        for (int t = 0; t < 8; t++) c = BloodsuckerRules.stepCloak(c, BloodsuckerRules.CLOAK_STALKING);
        require(BloodsuckerRules.isFullyInvisible(c, 0.0F) && !BloodsuckerRules.isTransitioning(c, 0.0F),
                "optical cloak reaches 100% invisibility cleanly within ~0.4s");
        require(BloodsuckerRules.isTransitioning(0.5F, 0.0F) && !BloodsuckerRules.isFullyInvisible(0.5F, 0.0F),
                "mid-transition renders dissolve wave");
        require(BloodsuckerRules.isTransitioning(1.0F, 0.4F) && !BloodsuckerRules.isFullyInvisible(1.0F, 0.4F),
                "gunfire glitch interrupts full invisibility");
        require(!BloodsuckerRules.castsShadow(c) && BloodsuckerRules.shadowScale(c) == 0.0F,
                "fully cloaked bloodsucker casts no opaque shadow");
        float ambushStep = BloodsuckerRules.stepCloak(1.0F, BloodsuckerRules.CLOAK_AMBUSH);
        float disruptStep = BloodsuckerRules.stepCloak(1.0F, BloodsuckerRules.CLOAK_DISRUPTED);
        float idleStep = BloodsuckerRules.stepCloak(1.0F, BloodsuckerRules.CLOAK_VISIBLE);
        require(disruptStep < ambushStep && ambushStep < idleStep,
                "gunfire shatter reveals fastest, ambush reveal snaps fast, idle decloak is gentle");
        float g = 1.0F;
        for (int t = 0; t < 25; t++) g = BloodsuckerRules.stepGlitch(g);
        require(g == 0.0F, "optical disruption glitch decays cleanly to zero");

        // Human NPC visual perception respects full invisibility (no close-range aimbot through full cloak)
        require(BloodsuckerRules.npcCanTrackVisually(0.0F) && BloodsuckerRules.npcCanTrackVisually(0.4F),
                "visible and transitioning bloodsucker remains trackable by human NPCs");
        require(!BloodsuckerRules.npcCanTrackVisually(0.65F) && !BloodsuckerRules.npcCanTrackVisually(1.0F),
                "fully cloaked bloodsucker breaks human NPC live visual lock at every distance");
        require(BloodsuckerRules.npcVisibilityScale(0.0F, 40.0, true) == 1.0,
                "uncloaked bloodsucker is spotted normally");
        require(BloodsuckerRules.npcVisibilityScale(1.0F, 12.0, true) == 0.0,
                "cloaked bloodsucker breaks human NPC visual lock");
        double closeSprintVis = BloodsuckerRules.npcVisibilityScale(1.0F, 4.0, true);
        double closeSlowVis = BloodsuckerRules.npcVisibilityScale(1.0F, 4.0, false);
        require(closeSprintVis > closeSlowVis && closeSlowVis > 0.0 && closeSprintVis < 0.35,
                "only point-blank motion gives human NPCs a faint chance to sense a cloaked bloodsucker");
    }

    private static void checkPseudogiantRules() {
        // Momentum & speeds: pressing pursuit matches player sprint; enrage exceeds sprint; bull-charge stays inside run clip cap.
        double base = MutantCombatRules.baseSpeed("pseudogigant");
        double pressBps = Math.pow(base, 2) * PseudogiantRules.pursuitSpeed(false) * 44.053D;
        double enragedBps = Math.pow(base, 2) * PseudogiantRules.pursuitSpeed(true) * 44.053D;
        double chargeBps = Math.pow(base, 2) * PseudogiantRules.chargeSpeed(false) * 44.053D;
        double enragedChargeBps = Math.pow(base, 2) * PseudogiantRules.chargeSpeed(true) * 44.053D;
        require(pressBps >= 5.50D && pressBps <= 5.80D,
                "pseudogiant press matches player sprint (~5.6 b/s): " + pressBps);
        require(enragedBps > 6.00D && enragedBps < 6.40D,
                "enraged pseudogiant outpaces plain straight-line player sprint: " + enragedBps);
        require(chargeBps >= 7.20D && enragedChargeBps <= 8.35D,
                "juggernaut bull-charge closes rapidly within run-clip speed cap: " + enragedChargeBps);

        // Enrage triggers from wounded health OR burst gunfire surge.
        require(!PseudogiantRules.isEnraged(0.80F, 0), "healthy calm giant is not enraged");
        require(PseudogiantRules.isEnraged(0.50F, 0), "wounded giant below 55% HP stays enraged");
        require(PseudogiantRules.isEnraged(0.95F, 60), "burst gunfire puts even a healthy giant into temporary enrage");
        require(PseudogiantRules.chargeCooldown(true) < PseudogiantRules.chargeCooldown(false)
                        && PseudogiantRules.slamCooldown(true) < PseudogiantRules.slamCooldown(false),
                "enrage shortens both bull-charge and seismic slam cooldowns");

        // Bull-charge & anti-cheese slam initiation gates.
        require(PseudogiantRules.canStartCharge(16.0, 0.0, true, false), "mid-range visible lane starts bull-charge");
        require(!PseudogiantRules.canStartCharge(16.0, 0.0, false, false), "never charges blind through walls");
        require(!PseudogiantRules.canStartCharge(4.0, 0.0, true, false), "point-blank uses melee/slam instead of charge");
        require(PseudogiantRules.canStartCharge(28.0, 0.0, true, true)
                        && !PseudogiantRules.canStartCharge(28.0, 0.0, true, false),
                "enrage extends bull-charge initiation range");
        require(PseudogiantRules.canStartSlam(10.0, 0.0, true, false), "slam triggers at mid-close range");
        require(PseudogiantRules.canStartSlam(9.0, 2.5, true, false),
                "slam triggers against players camping on crates/vehicles");
        require(!PseudogiantRules.canStartSlam(4.0, 4.0, true, true),
                "upper floors beyond vertical shockwave clearance stay safe");

        // Two-ring seismic shockwave & STALKER jump counterplay.
        var innerGround = PseudogiantRules.evaluateSlam(2.0, 0.0, 0.0, 16.0, true);
        var innerAir = PseudogiantRules.evaluateSlam(2.0, 0.0, 0.0, 16.0, false);
        require(innerGround.affected() && innerGround.damage() > 20.0 && innerGround.slownessTicks() > 0
                        && innerGround.breakSprint() && innerGround.concussionTrauma() >= 0.7F,
                "grounded inner slam deals heavy damage, slowness, sprint break and concussion");
        require(innerAir.affected() && innerAir.damage() < innerGround.damage() * 0.40
                        && innerAir.slownessTicks() == 0 && !innerAir.breakSprint(),
                "jumping in inner ring drastically reduces damage and avoids slowness/sprint break");

        var outerGround = PseudogiantRules.evaluateSlam(11.0, 0.0, 0.0, 16.0, true);
        var outerAir = PseudogiantRules.evaluateSlam(11.0, 0.0, 0.0, 16.0, false);
        var farOuterGround = PseudogiantRules.evaluateSlam(14.0, 0.0, 0.0, 16.0, true);
        var beyond = PseudogiantRules.evaluateSlam(15.5, 0.0, 0.0, 16.0, true);
        require(outerGround.affected() && outerGround.damage() > 0.0 && outerGround.slownessTicks() > 0
                        && outerGround.breakSprint() && outerGround.concussionTrauma() > 0.15F,
                "grounded outer ring breaks sprint and staggers fleeing players");
        require(!outerAir.affected(), "jumping cleanly clears the outer seismic ring");
        require(farOuterGround.affected() && farOuterGround.damage() == 0.0 && farOuterGround.breakSprint(),
                "far outer ring (12.5..15m) disrupts footing without cheap damage");
        require(!beyond.affected(), "beyond 15m shockwave has no effect");

        // Wall-crash stagger counterplay rewards dodging behind pillars/walls with +40% damage window.
        require(!PseudogiantRules.shouldWallCrash(3, true), "early bump during launch does not self-stagger");
        require(PseudogiantRules.shouldWallCrash(10, true), "high-momentum wall impact triggers stagger");
        require(PseudogiantRules.incomingDamageScale(true) > 1.35F
                        && PseudogiantRules.incomingDamageScale(false) == 1.0F,
                "wall-staggered giant takes bonus vulnerability damage");

        // Client seismic camera shake attenuation.
        float closeShake = PseudogiantRules.shakeIntensity(4.0, PseudogiantRules.SLAM_SHAKE_RANGE, 1.2F);
        float midShake = PseudogiantRules.shakeIntensity(16.0, PseudogiantRules.SLAM_SHAKE_RANGE, 1.2F);
        float zeroShake = PseudogiantRules.shakeIntensity(30.0, PseudogiantRules.SLAM_SHAKE_RANGE, 1.2F);
        require(closeShake > midShake && midShake > 0.05F && zeroShake == 0.0F,
                "seismic shake attenuates smoothly with distance");
    }

    private static void checkChimeraRules() {
        // Speeds stay within chimera.locomotion.json runStride playback cap (~7.74 b/s at 2.45x) so paws never skate.
        double base = MutantCombatRules.baseSpeed("chimera");
        double arcBps = Math.pow(base, 2) * ChimeraRules.ARC_SPEED * 44.053D;
        double evadeBps = Math.pow(base, 2) * ChimeraRules.EVADE_SPEED * 44.053D;
        require(arcBps >= 7.2D && arcBps <= 7.8D, "chimera flanking arc speed matches gallop clip: " + arcBps);
        require(evadeBps >= arcBps && evadeBps <= 7.85D, "chimera evade gallop stays within animation stride cap: " + evadeBps);

        // Coil/leap initiation and distance-scaled ballistic impulse (5..16m).
        require(ChimeraRules.canStartCoil(10.0, 0.0, true, 0, false), "mid-range clear lane triggers coil");
        require(!ChimeraRules.canStartCoil(3.0, 0.0, true, 0, false), "too close uses melee/evade instead of coil");
        require(!ChimeraRules.canStartCoil(10.0, 0.0, false, 0, false), "occluded target does not start coil");
        require(!ChimeraRules.canStartCoil(10.0, 0.0, true, 10, false), "leap cooldown blocks immediate re-coil");
        require(!ChimeraRules.canStartCoil(10.0, 0.0, true, 0, true), "never leaps into anomaly hazard");

        var leapNear = ChimeraRules.leapImpulse(5.5, 0.0, false);
        var leapFar = ChimeraRules.leapImpulse(14.5, 0.0, false);
        var leapLow = ChimeraRules.leapImpulse(10.0, 0.0, true);
        var leapOpen = ChimeraRules.leapImpulse(10.0, 0.0, false);
        require(leapNear != null && leapFar != null && leapNear.horizontal() < leapFar.horizontal() * 0.72,
                "chimera leap scales cleanly from 5.5m to 14.5m without overshooting");
        require(leapLow != null && leapOpen != null && leapLow.vertical() < leapOpen.vertical(),
                "low ceiling flattens chimera leap arc");

        // Wounded chimera cycles jumps faster, especially after a miss.
        require(ChimeraRules.leapCooldown(0.40F, false) < ChimeraRules.leapCooldown(0.90F, false),
                "wounded chimera shortens pounce cooldown");
        require(ChimeraRules.leapCooldown(0.40F, true) < ChimeraRules.leapCooldown(0.40F, false),
                "missed pounce while wounded triggers faster follow-up jump");

        // Flanking arc peels off the player's crosshair; diagonal evade moves away & sideways.
        var frontalArc = ChimeraRules.arcWaypoint(0, 11, 0, 0, 0, 1, 1, true);
        require(Math.abs(frontalArc.x()) > 4.5, "frontal arc whips off the player's barrel: " + frontalArc);
        var evadeL = ChimeraRules.evadeWaypoint(0, 2.5, 0, 0, 0, 1, 1);
        var evadeR = ChimeraRules.evadeWaypoint(0, 2.5, 0, 0, 0, 1, -1);
        require(evadeL.z() > 6.0 && evadeL.x() * evadeR.x() < 0,
                "diagonal evade pulls out to leap distance and mirrors cleanly by flank side");

        // Seamless skeletal pose curves: coil progresses monotonically; leap -> land connects with zero seam.
        float c0 = ChimeraRules.coilClipTime(0);
        float cMid = ChimeraRules.coilClipTime(ChimeraRules.COIL_TICKS * 0.5F);
        float cEnd = ChimeraRules.coilClipTime(ChimeraRules.COIL_TICKS);
        require(c0 < cMid && cMid < cEnd && Math.abs(cEnd - ChimeraRules.COIL_END_SEC) < 1.0E-4F,
                "coil pose smoothly enters authored feline crouch");
        float lTakeoff = ChimeraRules.leapClipTime(0, 0.45);
        float lDive = ChimeraRules.leapClipTime(11, -0.45);
        float landStart = ChimeraRules.landClipTime(0);
        float landEnd = ChimeraRules.landClipTime(ChimeraRules.LAND_POSE_TICKS);
        require(lTakeoff < lDive && Math.abs(lDive - landStart) < 1.0E-4F && landEnd > landStart,
                "leap-to-land clip time is completely continuous without any pop");

        // Ballistic pitch and banking turn roll stay strictly bounded and zero out on level straight ground.
        require(ChimeraRules.leapPitchDegrees(0.45, true) < -6.0F, "takeoff pitches nose up mildly");
        require(ChimeraRules.leapPitchDegrees(-0.40, true) > 6.0F, "dive pitches nose down mildly onto prey");
        require(ChimeraRules.leapPitchDegrees(0.45, false) == 0.0F, "grounded pitch returns cleanly to zero");
        require(ChimeraRules.turnRollDegrees(18.0F, 0.32F) > 3.0F
                        && Math.abs(ChimeraRules.turnRollDegrees(90.0F, 0.5F)) <= ChimeraRules.MAX_TURN_ROLL_DEG,
                "high-speed turns bank smoothly within bounded roll angle");
        require(ChimeraRules.turnRollDegrees(20.0F, 0.05F) == 0.0F, "stationary turning does not roll");
    }

    private static void checkPackMutantRules() {
        // Pseudodog psy-aim defense: triple vision & reticle drift when aiming directly at a visible alpha.
        float directPsy = PackMutantRules.pseudodogAimPsyTarget(10.0, 0.999);
        float offAxisPsy = PackMutantRules.pseudodogAimPsyTarget(10.0, 0.90);
        float farPsy = PackMutantRules.pseudodogAimPsyTarget(30.0, 1.0);
        require(directPsy > 0.70F && offAxisPsy == 0.0F && farPsy == 0.0F,
                "pseudodog psy defense engages only when aiming near a pseudodog within 26m: " + directPsy);
        float[] drift = new float[2];
        PackMutantRules.psyAimDrift(0.10F, 15.0F, drift);
        require(drift[0] == 0.0F && drift[1] == 0.0F, "low psy strength does not pull reticle");
        PackMutantRules.psyAimDrift(0.85F, 15.0F, drift);
        require((Math.abs(drift[0]) > 0.05F || Math.abs(drift[1]) > 0.05F)
                        && Math.abs(drift[0]) <= 0.65F && Math.abs(drift[1]) <= 0.50F,
                "active psy drift gently disrupts headshots without hijacking aim");
        require(PackMutantRules.pseudodogLungeImpulse(5.5, 0.0) != null
                        && PackMutantRules.pseudodogLungeImpulse(2.0, 0.0) == null
                        && PackMutantRules.pseudodogLungeImpulse(11.0, 0.0) == null,
                "pseudodog hamstring lunge stays in 4..7.5m window");

        // Blind dog pack distraction/backstab & morale tied to alpha survival.
        double backSpeed = PackMutantRules.dogPursuitSpeed(-0.6, 4, false);
        double frontSpeed = PackMutantRules.dogPursuitSpeed(0.85, 4, false);
        double ralliedSpeed = PackMutantRules.dogPursuitSpeed(-0.6, 4, true);
        require(backSpeed > frontSpeed && ralliedSpeed > backSpeed,
                "flanking/rear dogs accelerate faster than front decoy and rally on alpha howl");
        require(!PackMutantRules.dogShouldRetreat(0.60F, 3, true, true, 0),
                "dogs hold firm while an alpha pseudodog leads the pack");
        require(PackMutantRules.dogShouldRetreat(0.75F, 3, false, false, 80),
                "alpha death shakes nearby blind dogs into brief morale retreat");
        require(PackMutantRules.dogShouldRetreat(0.30F, 2, false, false, 0),
                "wounded small remnants without alpha break off briefly");

        // Snork staggered pack leaps and seamless attack_move flight/landing curves.
        require(PackMutantRules.canSnorkLeapWithPack(100, Long.MIN_VALUE), "first snork may leap immediately");
        require(!PackMutantRules.canSnorkLeapWithPack(110, 100), "packmate waits instead of simultaneous pounce");
        require(PackMutantRules.canSnorkLeapWithPack(125, 100), "second snork leaps cleanly after stagger gap");
        float sTakeoff = PackMutantRules.snorkLeapClipTime(0, 0.42);
        float sDive = PackMutantRules.snorkLeapClipTime(11, -0.45);
        float sLand0 = PackMutantRules.snorkLandClipTime(0);
        float sLandEnd = PackMutantRules.snorkLandClipTime(PackMutantRules.SNORK_LAND_POSE_TICKS);
        require(sTakeoff < sDive && sLandEnd > sLand0 && sLand0 > sDive,
                "snork leap and landing poses stay in horizontal flight and low touchdown windows");
        require(PackMutantRules.snorkLeapPitchDegrees(0.4, true) < -6.0F
                        && PackMutantRules.snorkLeapPitchDegrees(-0.4, true) > 6.0F
                        && PackMutantRules.snorkLeapPitchDegrees(0.4, false) == 0.0F,
                "snork ballistic pitch tilts smoothly in flight and resets on ground");

        // Bayun cat drowsiness & hit-and-dart geometry.
        require(PackMutantRules.bayunDrowsyTarget(1, 5.0) == 0.0F, "single cat does not trigger Bayun drowsiness");
        require(PackMutantRules.bayunDrowsyTarget(3, 6.0) > PackMutantRules.bayunDrowsyTarget(2, 11.0)
                        && PackMutantRules.bayunDrowsyTarget(2, 15.0) == 0.0F,
                "Bayun drowsiness scales with circling pack size and proximity inside 14m");
        var dartL = PackMutantRules.diagonalDartWaypoint(0, 2, 0, 0, 1, PackMutantRules.CAT_DART_DISTANCE);
        var dartR = PackMutantRules.diagonalDartWaypoint(0, 2, 0, 0, -1, PackMutantRules.CAT_DART_DISTANCE);
        require(dartL.z() > 4.0 && dartL.x() * dartR.x() < 0, "diagonal dart escapes sideways and away");

        // Boar wave charges and long-range fan spread.
        require(!PackMutantRules.canBoarChargeWithPack(150, 100, true), "second boar waits while packmate charges");
        require(!PackMutantRules.canBoarChargeWithPack(110, 100, false), "boar wave stagger separates charges");
        require(PackMutantRules.canBoarChargeWithPack(125, 100, false), "next boar wave launches after stagger");
        require(PackMutantRules.boarFanWaypoint(0, 0, 0, 24, 0) == null, "lead boar stays centered");
        var fan1 = PackMutantRules.boarFanWaypoint(0, 0, 0, 24, 1);
        var fan2 = PackMutantRules.boarFanWaypoint(0, 0, 0, 24, 2);
        require(fan1 != null && fan2 != null && fan1.x() * fan2.x() < 0,
                "herd boars fan out laterally on long-range approach");

        // Tushkan radial scatter splits different individuals into diverging escape lanes.
        var scA = PackMutantRules.tushkanScatterWaypoint(0, 2, 0, 0, 10L);
        var scB = PackMutantRules.tushkanScatterWaypoint(0, 2, 0, 0, 240L);
        require(Math.hypot(scA.x() - scB.x(), scA.z() - scB.z()) > 3.0 && scA.z() > 2.0 && scB.z() > 2.0,
                "panicked tushkans scatter radially away from danger");
    }

    private static double gapAtImpact(String kind, int windupTicks, double targetSpeed) {
        double reach = 1.4;
        double target = reach;
        double attacker = 0;
        double[] motion = new double[2];
        for (int tick = 0; tick < windupTicks; tick++) {
            double advance = MutantCombatRules.meleeAdvance(target - attacker, attacker, reach,
                    MutantCombatRules.baseSpeed(kind));
            MutantLocomotion.steerPlanar(motion[0], 0, advance, 0,
                    MutantCombatRules.ATTACK_ACCELERATION, MutantCombatRules.ATTACK_BRAKING, motion);
            attacker += motion[0];
            target += targetSpeed;
        }
        return target - attacker;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
