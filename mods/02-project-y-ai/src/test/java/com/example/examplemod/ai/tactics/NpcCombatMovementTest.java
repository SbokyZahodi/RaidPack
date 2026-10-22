package com.example.examplemod.ai.tactics;

/** Offline regression scenarios for sustained repositioning and blocked navigation. */
public final class NpcCombatMovementTest {
    public static void main(String[] args) { run(); }

    static void run() {
        for (int salt = -10; salt <= 10; salt++) {
            double range = NpcCombatTiming.preferredRange(1, salt);
            for (int side : new int[]{-1, 1}) {
                var push = NpcCombatMovement.candidates(0, 0, 24, 0, range, true, side, salt);
                check(push[0].x() >= 10 && Math.hypot(24 - push[0].x(), push[0].z()) < 24,
                        "a distant visible enemy produces a substantial push");
                var shift = NpcCombatMovement.candidates(0, 0, range, 0, range, true, side, salt);
                check(Math.abs(shift[0].z()) >= 5 && shift[0].z() * side > 0,
                        "at firing range the fighter moves several blocks to its chosen side");
                check(shift[0].z() * shift[1].z() < 0,
                        "a blocked flank has an alternative on the opposite side");
                var retreat = NpcCombatMovement.candidates(0, 0, 2, 0, range, true, side, salt);
                check(retreat[0].x() < 0, "point-blank pressure creates a retreat waypoint");
                var pursuit = NpcCombatMovement.candidates(0, 0, 30, 0, range, false, side, salt);
                check(pursuit[0].x() == 12 && pursuit[0].z() == 0,
                        "an unseen enemy is pursued through a bounded local waypoint");
            }
        }
        var rotated = NpcCombatMovement.candidates(10, 10, 10, 34, 10, true, 1, 0);
        check(rotated[0].z() > 10 && rotated[0].x() < 10, "waypoints rotate with the enemy bearing");
        var overlapping = NpcCombatMovement.candidates(3, 4, 3, 4, 10, true, 1, 0);
        check(Double.isFinite(overlapping[0].x()) && Double.isFinite(overlapping[0].z()),
                "overlapping fighters still have a finite escape waypoint");

        for (int yaw = -180; yaw <= 180; yaw += 30) {
            for (double[] direction : new double[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {3, 4}}) {
                var input = NpcCombatMovement.input(direction[0], direction[1], yaw);
                double angle = Math.toRadians(yaw), length = Math.hypot(direction[0], direction[1]);
                double worldX = input.lateral() * Math.cos(angle) - input.forward() * Math.sin(angle);
                double worldZ = input.forward() * Math.cos(angle) + input.lateral() * Math.sin(angle);
                check(Math.abs(worldX - direction[0] / length) < 1e-6
                                && Math.abs(worldZ - direction[1] / length) < 1e-6,
                        "path steering follows its waypoint while facing a different firing direction");
            }
        }
        var stopped = NpcCombatMovement.input(0, 0, 60);
        check(stopped.forward() == 0 && stopped.lateral() == 0, "an arrived path node adds no movement");

        var route = new NpcCombatMovement.Route();
        check(!route.follow(0, 0, true), "navigation without a combat plan is not retained");
        route.start(0, 0);
        for (int tick = 1; tick <= 60; tick++) {
            check(route.follow(tick * .1, 0, true),
                    "a progressing route survives multiple old strafe-direction periods");
        }
        check(!route.follow(6, 0, false), "arrival allows the next manoeuvre immediately");
        route.start(0, 0);
        for (int tick = 1; tick < 20; tick++) {
            check(route.follow(0, 0, true), "a short obstruction does not cancel the detour");
        }
        check(!route.follow(0, 0, true) && route.stalled(),
                "one second without progress triggers replanning");
        route.start(0, 0);
        check(!route.stalled(), "a replacement route clears the previous stall");
        for (int tick = 1; tick < 80; tick++) {
            check(route.follow(tick * .4, 0, true), "a useful path stays committed within the manoeuvre budget");
        }
        check(!route.follow(32, 0, true), "a long route eventually reassesses a moving enemy");
        route.start(0, 0);
        route.clear();
        check(!route.active() && !route.follow(1, 0, true), "combat interruption releases the route");
        System.out.println("NPC combat movement: push, flanks, retreat, route retention and stuck recovery passed (no game started).");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
