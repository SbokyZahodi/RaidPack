package com.raidpack.ai.mutant;

/** Offline steering checks; no world and no claim about in-game motion. */
public final class MutantLocomotionTest {
    public static void main(String[] args) {
        var giant = MutantLocomotion.gait("pseudogigant");
        var boar = MutantLocomotion.gait("boar");
        var dog = MutantLocomotion.gait("dog");
        var cat = MutantLocomotion.gait("cat");
        require(giant.turnDegrees() < boar.turnDegrees() && boar.turnDegrees() < dog.turnDegrees()
                && dog.turnDegrees() < cat.turnDegrees(), "heavier mutants turn more slowly");
        require(giant.accelerate() < boar.accelerate() && boar.accelerate() < dog.accelerate()
                && dog.accelerate() < cat.accelerate(), "heavier mutants take longer to reach speed");
        require(giant.brake() > giant.accelerate() && cat.brake() > cat.accelerate(),
                "stopping is firmer than the launch but still gradual");

        require(near(MutantLocomotion.steerYaw(0, 90, 8, 1), 8), "a turn never exceeds the cap");
        require(near(MutantLocomotion.steerYaw(0, 90, 10, .5F), 10), "easing is still capped");
        require(near(MutantLocomotion.steerYaw(0, 100, 80, .25F), 25), "small heading errors ease instead of snapping");
        require(near(MutantLocomotion.steerYaw(350, 40, 15, 1), 365), "heading wraps across north without spinning the long way");
        require(near(MutantLocomotion.steerYaw(40, 40, 20, .3F), 40), "an aligned heading stays put");

        require(near(MutantLocomotion.approachSpeed(0, 0, 2), 1), "straight paths keep full speed");
        require(near(MutantLocomotion.approachSpeed(0, 180, 2), 0), "a node behind the body cannot drive a forward circle");
        require(MutantLocomotion.approachSpeed(0, 75, 2) < .1, "a sharp turn brakes before accelerating");
        require(near(MutantLocomotion.approachSpeed(350, 10, 2),
                MutantLocomotion.approachSpeed(0, 20, 2)), "turn speed wraps across north");
        require(MutantLocomotion.approachSpeed(0, 0, .2) < .3, "nearby nodes slow the approach");
        require(near(MutantLocomotion.approachSpeed(0, 0, 0), 0), "arrived nodes stop forward input");

        // Intermediate path nodes must never brake for 1-block distance or stall on gentle A* corners.
        require(near(MutantLocomotion.approachSpeed(0, 0, .2, false), 1),
                "intermediate path nodes keep full cruising speed right up to arrival");
        require(MutantLocomotion.approachSpeed(0, 45, .4, false) > .7,
                "gentle corners keep momentum along an ongoing path");
        require(near(MutantLocomotion.approachSpeed(0, 120, 2, false), 0),
                "sharp reversals still shed speed before turning around");
        require(near(MutantLocomotion.approachSpeed(0, 0, .2, true),
                MutantLocomotion.approachSpeed(0, 0, .2)),
                "final nodes keep gentle arrival braking");
        require(MutantLocomotion.combatApproachSpeed(0, 90, 2, false) >= .29F,
                "combat pursuit keeps cutting momentum through 90-degree strafes instead of stalling");
        require(MutantLocomotion.combatApproachSpeed(0, 110, 2, false) > .08F,
                "combat pursuit pivots smoothly through sharp angles");
        require(near(MutantLocomotion.combatApproachSpeed(0, 130, 2, false), 0),
                "true combat reversals still shed forward drive before turning around");

        // Human operators pivot faster than heavy mutants and never freeze dead on 90-degree corners
        // or brake mid-route during combat strafing.
        var human = MutantLocomotion.gait("human");
        require(human.turnDegrees() >= 30F && human.ease() >= .5F,
                "human operators turn crisply without boar-like lag");
        require(near(MutantLocomotion.humanApproachSpeed(0, 0, .2, false), 1),
                "human intermediate nodes keep full straight cruising speed");
        require(MutantLocomotion.humanApproachSpeed(0, 90, .4, false) >= .34F,
                "human 90-degree A* corners keep moving instead of dropping to zero velocity");
        require(MutantLocomotion.humanApproachSpeed(0, 105, .4, false) > .1F,
                "human sharp detours ease smoothly while turning");
        require(near(MutantLocomotion.humanApproachSpeed(0, 135, 2, false), 0),
                "human 180-degree reversals still pause briefly to pivot");
        require(near(MutantLocomotion.humanApproachSpeed(0, 0, .2, true),
                MutantLocomotion.approachSpeed(0, 0, .2)),
                "human final nodes keep gentle arrival braking");
        require(near(MutantLocomotion.combatThrottle(.2, false), 1),
                "combat movement never brakes for 1-block intermediate path nodes");
        require(MutantLocomotion.combatThrottle(.2, true) < .3F
                        && near(MutantLocomotion.combatThrottle(1.2, true), 1),
                "combat movement eases only at the final cover/destination waypoint");

        // Backtrack prevention: fresh repaths placing node 0 behind the entity advance immediately.
        require(MutantLocomotion.nodePassed(10.96, 5.5, 10.5, 5.5, 11.5, 5.5, .9F),
                "a body past block center along the route skips node 0 instead of reversing");
        require(!MutantLocomotion.nodePassed(9.8, 5.5, 10.5, 5.5, 11.5, 5.5, .9F),
                "a body still ahead of the node does not skip it");
        require(!MutantLocomotion.nodePassed(10.8, 8.0, 10.5, 5.5, 11.5, 5.5, .9F),
                "a body offset laterally behind a wall does not cut the corner");

        // Real bandit inspections: useful paths stayed at node 0 for hundreds of
        // ticks, a few centimetres below the .5 centre, with no horizontal collision.
        double[][] inspected = {{-5096.500, 75, 2438.440, -5096.5, 75, 2438.5},
                {-5094.500, 75, 2437.447, -5094.5, 75, 2437.5},
                {-5093.500, 75, 2438.463, -5093.5, 75, 2438.5}};
        for (double[] sample : inspected) {
            require(MutantLocomotion.waypointReached(sample[0] - sample[3], sample[1] - sample[4],
                            sample[2] - sample[5], .75F),
                    "recorded bandits already reached their first steering point within the arrival radius");
        }
        for (float width : new float[]{.6F, .75F, .9F, .975F, 1.125F, 1.2F, 1.65F, 1.95F, 2.7F}) {
            for (int sx : new int[]{-1, 1}) for (int sz : new int[]{-1, 1}) {
                require(MutantLocomotion.waypointReached(sx * .06, 0, sz * .06, width),
                        "arrival tolerates a small remainder from either side, for operators and every mutant width");
            }
            require(!MutantLocomotion.waypointReached(2, 0, 0, width)
                            && !MutantLocomotion.waypointReached(0, 0, 2, width),
                    "an upcoming waypoint two blocks away is not skipped");
            require(!MutantLocomotion.waypointReached(0, 1, 0, width),
                    "a point one block overhead still needs a real climb");
            require(MutantLocomotion.waypointReached(0, .5, 0, width),
                    "the vertical arrival tolerance still accepts a nearby step");
        }
        require(MutantLocomotion.waypointReached(.374, 0, -.374, .75F),
                "operators keep the existing horizontal arrival radius");
        require(!MutantLocomotion.waypointReached(.376, 0, 0, .75F),
                "normalizing the centre does not widen an operator's arrival radius");

        float yaw = 0;
        for (int tick = 0; tick < 4; tick++) yaw = MutantLocomotion.steerYaw(yaw, 90, giant.turnDegrees(), giant.ease());
        require(yaw > 20 && yaw < 70, "a heavy mutant is still inside a right-angle turn after a fifth of a second");

        double[] out = new double[2];
        MutantLocomotion.steerPlanar(0, 0, 1, 0, .10F, .16F, out);
        require(out[0] > .05 && out[0] < .2, "the first step only takes a fraction of full speed");
        MutantLocomotion.steerPlanar(.8, 0, 0, .8, .24F, .34F, out);
        require(out[0] > .4 && out[1] > .05 && out[1] < .5, "a sharp corner keeps forward momentum");
        MutantLocomotion.steerPlanar(.8, 0, -.8, 0, .10F, .16F, out);
        require(out[0] >= 0 && out[0] < .15, "opposite wishes brake the old velocity before reversing");

        double speed = 1;
        int steps = 0;
        while (speed > .15 && steps < 30) {
            MutantLocomotion.steerPlanar(speed, 0, 0, 0, giant.accelerate(), giant.brake(), out);
            speed = out[0];
            steps++;
        }
        require(steps >= 8, "a heavy mutant needs several ticks to shed its speed");
        MutantLocomotion.steerPlanar(.4, -.2, .4, -.2, .2F, .3F, out);
        require(near(out[0], .4) && near(out[1], -.2), "matching the desired velocity does not add a shove");

        // Quadruped body alignment: reject vanilla 180-degree backward flips, resist reverse collision pushbacks,
        // and animate gentle stepping when pivoting in place.
        require(near(MutantLocomotion.bodyTargetYaw(180F, 0F), 0F),
                "vanilla 180-degree backward flip is suppressed in favor of server facing");
        require(near(MutantLocomotion.bodyTargetYaw(45F, 0F), 45F),
                "normal turn angles under 95 degrees are preserved");
        float pushedBack = MutantLocomotion.nextMotionYaw(0F, 0F, 0D, -0.04D, boar);
        require(Math.abs(MutantLocomotion.wrapDegrees(pushedBack)) < 5F,
                "a backward wall/curb pushback against server facing does not whip the body 180 degrees");
        float forwardTurn = MutantLocomotion.nextMotionYaw(0F, 45F, -0.05D, 0.05D, boar);
        require(forwardTurn > 5F && forwardTurn <= boar.turnDegrees() * 1.15F + 1.0E-3F,
                "normal forward-diagonal travel steers smoothly toward motion heading");
        require(MutantLocomotion.effectiveStrideSpeed(0F, 12F, true, false) > 0.01F,
                "pivoting in place on ground produces gentle foot stepping");
        require(near(MutantLocomotion.effectiveStrideSpeed(0F, 1.5F, true, false), 0F),
                "micro jitter below threshold keeps idle pose");
        require(near(MutantLocomotion.effectiveStrideSpeed(0F, 15F, false, false), 0F),
                "airborne rotation does not add ground foot stepping");

        System.out.println("Mutant locomotion passed: heavier turns, capped yaw, launch inertia, corner drift and recorded waypoint stalls.");
    }

    private static boolean near(double value, double expected) {
        return Math.abs(value - expected) < 1.0E-3;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
