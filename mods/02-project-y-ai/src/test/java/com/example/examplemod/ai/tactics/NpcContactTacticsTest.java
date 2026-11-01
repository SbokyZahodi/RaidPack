package com.example.examplemod.ai.tactics;

import com.example.examplemod.ai.awareness.ThreatPosition;

/** Regression scenarios for losing contact, switching enemies and paired cover/fire phases. */
public final class NpcContactTacticsTest {
    public static void main(String[] args) { run(); }

    static void run() {
        Object enemy = new Object(), other = new Object();
        ThreatPosition memory = new ThreatPosition();
        memory.select(enemy);
        check(memory.known(enemy) == null, "an externally assigned unseen target reveals no position");
        memory.observe(enemy, 20, 64, 3);
        for (int tick = 0; tick < 200; tick++) {
            memory.select(enemy);
            check(memory.known(enemy).x() == 20 && memory.known(enemy).z() == 3,
                    "retaining the enemy identity cannot track movement behind a building");
        }
        memory.observe(enemy, 24, 64, -8);
        check(memory.known(enemy).z() == -8, "fresh sight or a heard point updates the snapshot");
        memory.select(other);
        check(memory.known(other) == null && memory.known(enemy) == null, "switching targets discards the old bearing");
        memory.observe(other, 1, 2, 3);
        memory.clear();
        check(memory.known(other) == null, "expired contact releases its position");

        NpcCombatCycle cycle = new NpcCombatCycle();
        cycle.arrive(100, false, 0);
        cycle.tick(105);
        check(!cycle.canFire(), "arrival requires settling before a shot");
        cycle.tick(106);
        check(cycle.canFire() && !cycle.decide(106), "a settled firing position is held");
        cycle.burst(108);
        cycle.burst(112);
        check(!cycle.decide(125) && cycle.decide(126), "short bursts still leave a deliberate firing window");
        cycle.move();
        cycle.tick(500);
        check(!cycle.canFire() && !cycle.decide(500), "elapsed time never permits firing during a route");
        cycle.arrive(500, true, 0);
        cycle.tick(524);
        check(!cycle.canFire() && cycle.decide(524), "resting behind cover requests an exit rather than shooting through it");
        cycle.move();
        cycle.arrive(540, false, 0);
        cycle.tick(546);
        check(cycle.canFire() && !cycle.decide(546) && cycle.decide(606), "returning to the lane resets the burst and hold budgets");

        CoverSearch.World wall = new CoverSearch.World() {
            public int groundY(int x, int z) { return 64; }
            public boolean solid(int x, int y, int z) { return x == 2 && Math.abs(z) <= 2 && y >= 64 && y <= 66; }
            public boolean restricted(int x, int y, int z) { return false; }
            public boolean standable(int x, int y, int z) { return !solid(x, y, z) && !solid(x, y + 1, z); }
            public boolean los(double x, double y, double z, double tx, double ty, double tz) {
                for (int i = 0; i <= 200; i++) {
                    double t = i / 200.;
                    if (solid((int) Math.floor(x + (tx - x) * t), (int) Math.floor(y + (ty - y) * t),
                            (int) Math.floor(z + (tz - z) * t))) return false;
                }
                return true;
            }
        };
        CoverSearch.Query query = new CoverSearch.Query(1.5, 64, 3.5, 20.5, 64, .5, 1, 0);
        var pair = CoverSearch.findShelter(query, wall);
        check(pair != null, "a wall edge provides both shelter and a nearby exit");
        var hidden = pair.hidden(); var firing = pair.firing();
        check(!CoverSearch.protectedAt(wall, firing.x(), firing.y(), firing.z(), query),
                "standing near a hidden point is not arrival in shelter while the firing lane is exposed");
        check(CoverSearch.protectedAt(wall, hidden.x(), hidden.y(), hidden.z(), query),
                "arrival requires actual protection at the body position");
        check(!wall.los(hidden.x(), hidden.y() + 1.6, hidden.z(), 20.5, 65.5, .5), "the head is behind the wall");
        check(!wall.los(hidden.x(), hidden.y() + .9, hidden.z(), 20.5, 65.5, .5), "the torso is behind the wall");
        check(wall.los(firing.x(), firing.y() + 1.5, firing.z(), 20.5, 65.4, .5), "the exit has a shooting lane");
        check(Math.hypot(hidden.x() - firing.x(), hidden.z() - firing.z()) <= 2,
                "leaving cover is a short local move");
        System.out.println("NPC contact tactics: hidden movement, target changes, firing windows and paired cover passed.");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
