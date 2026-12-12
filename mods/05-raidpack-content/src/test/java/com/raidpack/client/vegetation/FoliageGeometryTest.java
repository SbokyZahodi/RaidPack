package com.raidpack.client.vegetation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Geometric safety, shading, and canopy-log bark checks without a client or graphics context. */
public final class FoliageGeometryTest {
    private record Point(float x, float y, float z, float u, float v,
                         float nx, float ny, float nz,
                         float r, float g, float b, int spray) { }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static List<Point> face(int side, int variant, boolean conifer, boolean topOccluded) {
        List<Point> points = new ArrayList<>();
        FoliageGeometry.face((x, y, z, u, v, nx, ny, nz, r, g, b, spray) ->
                points.add(new Point(x, y, z, u, v, nx, ny, nz, r, g, b, spray)),
                side, variant, conifer, topOccluded);
        return points;
    }

    private static List<Point> core(int variant, boolean conifer, boolean topOccluded) {
        List<Point> points = new ArrayList<>();
        FoliageGeometry.core((x, y, z, u, v, nx, ny, nz, r, g, b, spray) ->
                points.add(new Point(x, y, z, u, v, nx, ny, nz, r, g, b, spray)),
                variant, conifer, topOccluded);
        return points;
    }

    private static void verifyQuads(List<Point> points, int expectedQuads, Set<Integer> seenSprays) {
        require(points.size() == expectedQuads * 4, "Canopy exceeded geometry budget");
        float minB = -FoliageGeometry.MAX_EXTENT;
        float maxB = 1.0f + FoliageGeometry.MAX_EXTENT;
        for (Point p : points) {
            require(Float.isFinite(p.x + p.y + p.z + p.nx + p.ny + p.nz + p.r + p.g + p.b),
                    "Non-finite canopy vertex");
            require(p.x >= minB && p.x <= maxB && p.y >= minB && p.y <= maxB && p.z >= minB && p.z <= maxB,
                    "Spray escaped block shell bounds: (" + p.x + ", " + p.y + ", " + p.z + ")");
            require(p.u >= 0 && p.u <= 1 && p.v >= 0 && p.v <= 1, "UV escaped atlas sprite");
            require(Math.abs(p.nx * p.nx + p.ny * p.ny + p.nz * p.nz - 1) < 0.0001f, "Invalid leaf normal");
            require(p.r >= 0f && p.r <= 1f && p.g >= 0f && p.g <= 1f && p.b >= 0f && p.b <= 1f,
                    "Invalid vertex RGB color");
            require(p.spray >= 0 && p.spray < FoliageGeometry.SPRAY_COUNT, "Spray index out of range");
            seenSprays.add(p.spray);
        }
        for (int quad = 0; quad < points.size(); quad += 4) {
            Point a = points.get(quad), b = points.get(quad + 1), c = points.get(quad + 2);
            float ux = b.x - a.x, uy = b.y - a.y, uz = b.z - a.z;
            float vx = c.x - a.x, vy = c.y - a.y, vz = c.z - a.z;
            float facing = (uy * vz - uz * vy) * a.nx + (uz * vx - ux * vz) * a.ny + (ux * vy - uy * vx) * a.nz;
            require(facing > 0.01f, "Leaf winding disagrees with normal or quad collapsed");
        }
        // Opposite faces of each card must occupy identical space with reversed normals.
        for (int pair = 0; pair < points.size(); pair += 8) {
            for (int vertex = 0; vertex < 4; vertex++) {
                Point a = points.get(pair + vertex), b = points.get(pair + 7 - vertex);
                require(a.x == b.x && a.y == b.y && a.z == b.z
                        && a.nx == -b.nx && a.ny == -b.ny && a.nz == -b.nz,
                        "Back faces drift or keep front normals");
            }
        }
    }

    private static float averageBrightness(List<Point> points) {
        double sum = 0;
        for (Point p : points) sum += (p.r + p.g + p.b) / 3.0;
        return (float) (sum / points.size());
    }

    private static void verifyCanopyLogHelpers() {
        // Direct adjacent leaf -> canopy branch.
        require(CanopyLogModels.isCanopyBranch((dx, dy, dz) -> dx == 0 && dy == 1 && dz == 0),
                "Direct top leaf must mark log as canopy branch");
        require(CanopyLogModels.isCanopyBranch((dx, dy, dz) -> dx == -1 && dy == 0 && dz == 0),
                "Direct side leaf must mark log as canopy branch");
        // Two upper-diagonal leaves -> protruding branch stub beneath canopy.
        require(CanopyLogModels.isCanopyBranch((dx, dy, dz) -> dy == 1 && ((dx == 1 && dz == 0) || (dx == 0 && dz == 1))),
                "Two upper-diagonal leaves must mark stub as canopy branch");
        // Isolated log (stump, firewood, wall beam) -> untouched cut-log end.
        require(!CanopyLogModels.isCanopyBranch((dx, dy, dz) -> false),
                "Isolated log must keep original cut-log end");
        // Single distant diagonal leaf -> should not accidentally hide a stump's cut top.
        require(!CanopyLogModels.isCanopyBranch((dx, dy, dz) -> dx == 1 && dy == 1 && dz == 1),
                "Single diagonal leaf must not retexture a stump");

        // UV remap from one atlas sub-rect to another preserves normalized corner mapping.
        int[] verts = new int[32];
        float[][] srcCorners = {{0.2f, 0.4f}, {0.3f, 0.4f}, {0.3f, 0.6f}, {0.2f, 0.6f}};
        for (int i = 0; i < 4; i++) {
            verts[i * 8 + 4] = Float.floatToRawIntBits(srcCorners[i][0]);
            verts[i * 8 + 5] = Float.floatToRawIntBits(srcCorners[i][1]);
        }
        CanopyLogModels.remapQuadUvs(verts, 0.2f, 0.3f, 0.4f, 0.6f, 0.5f, 0.7f, 0.1f, 0.2f);
        float[][] expected = {{0.5f, 0.1f}, {0.7f, 0.1f}, {0.7f, 0.2f}, {0.5f, 0.2f}};
        for (int i = 0; i < 4; i++) {
            float u = Float.intBitsToFloat(verts[i * 8 + 4]);
            float v = Float.intBitsToFloat(verts[i * 8 + 5]);
            require(Math.abs(u - expected[i][0]) < 1e-5f && Math.abs(v - expected[i][1]) < 1e-5f,
                    "Bark UV remap drifted at vertex " + i);
        }
    }

    public static void main(String[] args) {
        Set<Integer> seenSprays = new HashSet<>();
        for (boolean conifer : new boolean[]{false, true}) {
            for (boolean topOccluded : new boolean[]{false, true}) {
                for (int variant = 0; variant < FoliageGeometry.VARIANTS; variant++) {
                    List<Point> corePts = core(variant, conifer, topOccluded);
                    require(corePts.equals(core(variant, conifer, topOccluded)), "Non-deterministic core geometry");
                    verifyQuads(corePts, FoliageGeometry.CORE_QUADS, seenSprays);
                    for (int side = 0; side < 6; side++) {
                        List<Point> pts = face(side, variant, conifer, topOccluded);
                        require(pts.equals(face(side, variant, conifer, topOccluded)), "Non-deterministic canopy geometry");
                        verifyQuads(pts, FoliageGeometry.QUADS_PER_FACE, seenSprays);
                    }
                }
            }
        }
        require(seenSprays.size() == FoliageGeometry.SPRAY_COUNT, "Not all spray texture variants were used");
        require(!face(3, 0, true, false).equals(face(3, 1, true, false)), "Canopies all share a single arrangement");
        // Volumetric depth check: shadowed interior core and underside must be darker than upper crown tips.
        float coreBright = averageBrightness(core(0, true, true));
        float downBright = averageBrightness(face(0, 0, true, true));
        float upBright = averageBrightness(face(1, 0, true, false));
        require(coreBright < downBright && downBright < upBright,
                "Expected core < underside < top canopy shading: " + coreBright + " / " + downBright + " / " + upBright);
        verifyCanopyLogHelpers();
        System.out.println("Foliage geometry & canopy log tests passed: 8 variants, 3 sprays, shadowed core, bounded overhangs, canopy bark capping (no game started).");
    }
}
