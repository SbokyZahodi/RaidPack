package com.example.examplemod.client.vegetation;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/** Offline regression for slicing a dense mesh across frames without moving roots or light IDs. */
final class GrassBuildTest {
    private record Root(long seed, float x, float y, float z, int slot, int segments, GrassSurface.Point normal) { }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static void run() {
        AtomicLong time = new AtomicLong();
        GrassWorkBudget budget = new GrassWorkBudget(100, 10, time::get);
        require(budget.take(), "Fresh frame has no budget");
        time.set(100);
        require(!budget.take(), "A leaf was started after the frame deadline");
        budget = new GrassWorkBudget(100, 1, time::get);
        require(budget.take() && !budget.take(), "Unit cap must bound a fast frame");

        GrassSurface.Point a = new GrassSurface.Point(0, 0, 0), b = new GrassSurface.Point(1, 1, 0);
        GrassSurface.Point c = new GrassSurface.Point(1, 1, 1), d = new GrassSurface.Point(0, 0, 1);
        GrassSurface split = new GrassSurface(List.of(new GrassSurface.Triangle(a, b, c, true),
                new GrassSurface.Triangle(a, c, d, false)));
        List<GrassMeshCursor.Site> sites = new ArrayList<>();
        for (int x = -8; x < 0; x++) for (int z = -8; z < 0; z++) {
            sites.add(new GrassMeshCursor.Site(x, 70, z, (x - z + 8) % 3, 0x567843, 0x00f000f0,
                    x == -8 ? split : GrassSurface.flat(1), false));
        }
        sites.add(new GrassMeshCursor.Site(-5, 72, -3, 2, 0x567843, 0, GrassSurface.flat(0), true));
        for (double density : new double[] {0.5, 2.0, 3.0}) {
            for (int lod = 0; lod < 3; lod++) {
                List<Root> expected = reference(sites, lod, density);
                for (int units : new int[] {1, 17, 4096}) {
                    GrassMeshCursor cursor = new GrassMeshCursor(sites, lod, density, -8, 64, -8);
                    List<Root> actual = new ArrayList<>();
                    GrassMeshCursor.Sink sink = (site, seed, x, y, z, slot, segments, normal) -> {
                        actual.add(new Root(seed, x, y, z, slot, segments, normal));

                    };
                    require(!cursor.advance(new GrassWorkBudget(100, 0, time::get), sink) && actual.isEmpty(),
                            "An expired frame emitted partial geometry");
                    int frames = 0;
                    while (!cursor.advance(new GrassWorkBudget(100, units, time::get), sink)) {
                        require(++frames <= 15000, "Resumable mesh stopped making progress");
                    }
                    require(expected.equals(actual), "Frame boundaries changed roots, normals or light slots");
                    int slots = sites.stream().mapToInt(site -> GrassDensity.count(0, site.kind(), density)).sum();
                    require(cursor.slots() == slots, "LOD shrank or reordered the reserved lighting atlas");
                }
            }
        }
        GrassMeshCursor empty = new GrassMeshCursor(List.of(), 0, 2, 0, 0, 0);
        require(empty.advance(new GrassWorkBudget(100, 0, time::get), (site, seed, x, y, z, slot, segments, normal) -> {
            throw new AssertionError("Empty tile emitted a root");
        }) && empty.slots() == 0, "Empty tile did not complete");
        int sparseCount = 0, denseCount = 0, dryCount = 0;
        for (int gx = -64; gx < 64; gx += 2) for (int gz = -64; gz < 64; gz += 2) {
            float coverVal = GrassPatch.cover(gx + 0.5f, gz + 0.5f);
            float dryVal = GrassPatch.dryness(gx + 0.5f, gz + 0.5f);
            if (coverVal < 0.35f) sparseCount++;
            if (coverVal > 0.60f) denseCount++;
            if (dryVal > 0.50f) dryCount++;
        }
        require(sparseCount > 100 && denseCount > 100 && dryCount > 100,
                "Patch field must produce both sparse openings, dense tufts and dry islands");
        System.out.println("Grass build passed: deadlines and 27 sliced/reference comparisons, 65 sites including stone occlusion/slopes/unsupported tall grass; no game or GL context.");
    }

    /** Original whole-tile enumeration, independent of the production cursor. */
    private static List<Root> reference(List<GrassMeshCursor.Site> sites, int lod, double density) {
        List<Root> result = new ArrayList<>();
        int slots = 0;
        for (var site : sites) {
            int count = GrassDensity.count(lod, site.kind(), density);
            long seed = GrassGeometry.seed(site.x(), site.y() + (site.plantGround() ? 0 : 1), site.z());
            for (int blade = 0; blade < count; blade++) {
                long leafSeed = seed + blade * 104729L;
                float x = GrassGeometry.random(leafSeed, 7), z = GrassGeometry.random(leafSeed, 8);
                if (!GrassPatch.keep(site.x() + x, site.z() + z, leafSeed, site.kind())) continue;
                GrassSurface.Triangle support = site.surface().grassTriangle(x, z);
                if (support == null) continue;
                result.add(new Root(leafSeed, site.x() + 8 + x, site.y() - 64 + support.height(x, z) - 0.012f,
                        site.z() + 8 + z, slots + blade, lod == 0 ? 3 : lod == 1 ? 2 : 1, support.normal()));
            }
            slots += GrassDensity.count(0, site.kind(), density);
        }
        return result;
    }
}
