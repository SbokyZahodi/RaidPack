package com.example.examplemod.ai.tactics;

import java.util.HashSet;
import java.util.Set;

/**
 * Standalone checks for peek-cover scoring. No Minecraft.
 */
public final class CoverSearchTest {
    private static int checks;

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    public static void main(String[] args) {
        Fake open = new Fake();
        CoverSearch.Query query = new CoverSearch.Query(0.5, 64, 0.5, 20.5, 64, 0.5, 1, 0);
        CoverSearch.Candidate openField = CoverSearch.find(query, open);
        if (openField != null) {
            check(open.los(openField.x(), openField.y() + 1.5, openField.z(), 20.5, 65.4, 0.5),
                    "open-field relocate still has line of sight");
            check(Math.hypot(openField.x() - 0.5, openField.z() - 0.5) >= CoverSearch.START_DISTANCE,
                    "open-field relocate is far enough to bother walking");
        }

        Fake wall = new Fake();
        for (int z = -2; z <= 2; z++) {
            wall.solids.add(key(6, 65, z));
        }
        CoverSearch.Candidate peek = CoverSearch.find(query, wall);
        check(peek != null, "a wall between the fighter and the target yields a peek");
        check(CoverSearch.peekCover(wall, peek.x(), peek.y(), peek.z(), 20.5, 0.5),
                "chosen peek stands next to cover toward the target");
        check(wall.los(peek.x(), peek.y() + 1.5, peek.z(), 20.5, 65.4, 0.5),
                "peek keeps a shooting lane");
        check(Math.abs(peek.z() - 0.5) > 1.5, "peek steps beside the wall, not behind its centre");

        Fake banned = new Fake();
        for (int z = -2; z <= 2; z++) {
            banned.solids.add(key(6, 65, z));
        }
        banned.restrictAll = true;
        check(CoverSearch.find(query, banned) == null, "restricted ground is never chosen");

        CoverSearch.Query wounded = new CoverSearch.Query(0.5, 64, 0.5, 20.5, 64, 0.5, 0.3, 1);
        CoverSearch.Candidate retreat = CoverSearch.find(wounded, wall);
        check(retreat != null, "a wounded fighter still finds cover");
        double healthyRange = Math.hypot(peek.x() - 20.5, peek.z() - 0.5);
        double woundedRange = Math.hypot(retreat.x() - 20.5, retreat.z() - 0.5);
        check(woundedRange + 0.25 >= healthyRange, "low health does not close the distance");

        boolean rejected = false;
        try {
            CoverSearch.find(null, open);
        } catch (IllegalArgumentException error) {
            rejected = true;
        }
        check(rejected, "null query is rejected");

        System.out.println("Cover search: " + checks + " checks passed (no Minecraft started).");
    }

    private static long key(int x, int y, int z) {
        return ((x & 0xFFFFL) << 32) | ((y & 0xFFFFL) << 16) | (z & 0xFFFFL);
    }

    private static final class Fake implements CoverSearch.World {
        final Set<Long> solids = new HashSet<>();
        boolean restrictAll;

        @Override
        public int groundY(int x, int z) {
            return 64;
        }

        @Override
        public boolean standable(int x, int y, int z) {
            return y == 64;
        }

        @Override
        public boolean restricted(int x, int y, int z) {
            return restrictAll;
        }

        @Override
        public boolean los(double x, double y, double z, double tx, double ty, double tz) {
            for (int i = 1; i <= 12; i++) {
                double t = i / 12.0;
                int sx = (int) Math.floor(x + (tx - x) * t);
                int sy = (int) Math.floor(y + (ty - y) * t);
                int sz = (int) Math.floor(z + (tz - z) * t);
                if (solids.contains(key(sx, sy, sz))) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public boolean solid(int x, int y, int z) {
            return solids.contains(key(x, y, z));
        }
    }
}
