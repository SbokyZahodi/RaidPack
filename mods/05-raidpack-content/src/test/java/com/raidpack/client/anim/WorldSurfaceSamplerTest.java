package com.raidpack.client.anim;

import com.raidpack.blowout.BlowoutShelter;
import com.raidpack.compat.zcraft.ZcraftShapePerf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;

/**
 * Offline geometry & performance regression tests for {@link WorldSurfaceSampler#supportTopInShape}
 * and {@link BlowoutShelter#shapeCoversRay}, verifying exact equivalence without {@code forAllBoxes()}.
 */
public final class WorldSurfaceSamplerTest {
    public static void main(String[] args) {
        testBasicShapes();
        testSteppedSlopes();
        testOverhangsAndInternalCuts();
        testDenseZcraftLikeShape();
        testBlowoutShelterRayCases();
        System.out.println("WorldSurfaceSamplerTest passed.");
    }

    private static void testBasicShapes() {
        require(!Double.isFinite(WorldSurfaceSampler.supportTopInShape(Shapes.empty(), 0.5, 0.5, 1.0)),
                "empty shape must return -Infinity");
        near(WorldSurfaceSampler.supportTopInShape(Shapes.block(), 0.5, 0.5, 1.0), 1.0, "full block at limit");
        near(WorldSurfaceSampler.supportTopInShape(Shapes.block(), 0.0, 0.0, 1.5), 1.0, "full block corner");
        require(!Double.isFinite(WorldSurfaceSampler.supportTopInShape(Shapes.block(), 0.5, 0.5, 0.55)),
                "full block above localMaxY must be rejected");

        VoxelShape slab = Shapes.box(0.0, 0.0, 0.0, 1.0, 0.5, 1.0);
        near(WorldSurfaceSampler.supportTopInShape(slab, 0.25, 0.75, 0.55), 0.5, "bottom slab");
        near(WorldSurfaceSampler.supportTopInShape(slab, 0.25, 0.75, 0.50), 0.5, "slab at exact localMaxY");
        require(!Double.isFinite(WorldSurfaceSampler.supportTopInShape(slab, 0.25, 0.75, 0.45)),
                "slab above localMaxY must be rejected");

        VoxelShape fence = Shapes.box(0.375, 0.0, 0.375, 0.625, 1.5, 0.625);
        near(WorldSurfaceSampler.supportTopInShape(fence, 0.5, 0.5, 1.6), 1.5, "tall fence top");
        require(!Double.isFinite(WorldSurfaceSampler.supportTopInShape(fence, 0.5, 0.5, 0.55)),
                "tall fence above localMaxY must be rejected");
        require(!Double.isFinite(WorldSurfaceSampler.supportTopInShape(fence, 0.1, 0.1, 1.6)),
                "outside narrow fence must return -Infinity");
    }

    private static void testSteppedSlopes() {
        for (int dir = 0; dir < 4; dir++) {
            VoxelShape slope = Shapes.empty();
            for (int i = 0; i < 16; i++) {
                double lo = i / 16.0;
                double hi = (i + 1) / 16.0;
                double h = (dir % 2 == 0 ? i + 1 : 16 - i) / 16.0;
                slope = Shapes.or(slope, dir < 2
                        ? Shapes.box(lo, 0.0, 0.0, hi, h, 1.0)
                        : Shapes.box(0.0, 0.0, lo, 1.0, h, hi));
            }
            for (int i = 0; i < 16; i++) {
                double mid = (i + 0.5) / 16.0;
                double lx = dir < 2 ? mid : 0.5;
                double lz = dir < 2 ? 0.5 : mid;
                double expected = (dir % 2 == 0 ? i + 1 : 16 - i) / 16.0;
                near(WorldSurfaceSampler.supportTopInShape(slope, lx, lz, expected + 0.55), expected,
                        "slope dir=" + dir + " step=" + i);
            }
        }
    }

    private static void testOverhangsAndInternalCuts() {
        // Two-tier shelf: [0, 0.25] + [0.70, 1.00]
        VoxelShape shelf = Shapes.or(
                Shapes.box(0.0, 0.0, 0.0, 1.0, 0.25, 1.0),
                Shapes.box(0.0, 0.70, 0.0, 1.0, 1.00, 1.0));
        near(WorldSurfaceSampler.supportTopInShape(shelf, 0.5, 0.5, 0.55), 0.25,
                "lower shelf beneath overhang");
        near(WorldSurfaceSampler.supportTopInShape(shelf, 0.5, 0.5, 1.05), 1.00,
                "upper shelf when within localMaxY");

        // Solid pillar [0..0.5, 0..0.75] next to step [0.5..1.0, 0..0.50]:
        // BitSetDiscreteVoxelShape splits the pillar at Y=0.50, creating an internal slice.
        VoxelShape pillarAndStep = Shapes.or(
                Shapes.box(0.0, 0.0, 0.0, 0.5, 0.75, 1.0),
                Shapes.box(0.5, 0.0, 0.0, 1.0, 0.50, 1.0));
        require(!Double.isFinite(WorldSurfaceSampler.supportTopInShape(pillarAndStep, 0.25, 0.5, 0.55)),
                "internal voxel slice at 0.50 inside solid 0.75 pillar must be rejected");
        near(WorldSurfaceSampler.supportTopInShape(pillarAndStep, 0.75, 0.5, 0.55), 0.50,
                "step next to pillar");
        // Point on the step just 3mm from the pillar (inside +-5mm HORIZ_TOL): narrow probe must still find 0.50.
        near(WorldSurfaceSampler.supportTopInShape(pillarAndStep, 0.503, 0.5, 0.55), 0.50,
                "step 3mm from taller wall");

        // Overhanging canopy [0.45..0.80] split internally at Y=0.50 by adjacent step, above open floor [0..0.20].
        VoxelShape splitCanopyAboveFloor = Shapes.or(
                Shapes.or(
                        Shapes.box(0.0, 0.0, 0.0, 0.5, 0.20, 1.0),
                        Shapes.box(0.0, 0.45, 0.0, 0.5, 0.80, 1.0)),
                Shapes.box(0.5, 0.0, 0.0, 1.0, 0.50, 1.0));
        near(WorldSurfaceSampler.supportTopInShape(splitCanopyAboveFloor, 0.25, 0.5, 0.55), 0.20,
                "open floor below internally-split overhanging canopy");
    }

    private static void testDenseZcraftLikeShape() {
        // Build a dense multi-box VoxelShape with many non-aligned fractional coordinates (64x48x48 ~147k voxel grid).
        List<AABB> boxes = new ArrayList<>();
        for (int i = 0; i < 48; i++) {
            double x0 = 0.02 + (i * 0.0191) % 0.86;
            double z0 = 0.03 + (i * 0.0317) % 0.84;
            double y0 = 0.0 + (i % 5) * 0.007;
            double y1 = 0.08 + ((i * 7) % 23) * 0.013;
            boxes.add(new AABB(x0, y0, z0, Math.min(0.99, x0 + 0.09), y1, Math.min(0.99, z0 + 0.11)));
        }
        VoxelShape dense = ZcraftShapePerf.unionOptimizedBoxes(boxes);

        // Verify accuracy against brute-force box list on 64 sample points (strictly away from sub-millimetre seams).
        for (int ix = 1; ix <= 8; ix++) {
            for (int iz = 1; iz <= 8; iz++) {
                double lx = ix / 9.0;
                double lz = iz / 9.0;
                double actual = WorldSurfaceSampler.supportTopInShape(dense, lx, lz, 0.55);
                double expected = referenceTop(boxes, lx, lz, 0.55, 0.005);
                if (Double.isFinite(expected)) {
                    require(Double.isFinite(actual) && Math.abs(actual - expected) <= 1.0E-4,
                            "dense mismatch at (" + lx + "," + lz + "): actual=" + actual + " expected=" + expected);
                } else {
                    require(!Double.isFinite(actual),
                            "dense expected empty at (" + lx + "," + lz + ") but got " + actual);
                }
            }
        }

        // Performance check: 2000 queries on the dense shape must finish in well under 250ms.
        long startNs = System.nanoTime();
        double sink = 0.0;
        for (int i = 0; i < 2000; i++) {
            double lx = ((i * 37) % 97) / 100.0;
            double lz = ((i * 53) % 97) / 100.0;
            double h = WorldSurfaceSampler.supportTopInShape(dense, lx, lz, 0.55);
            if (Double.isFinite(h)) {
                sink += h;
            }
        }
        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
        require(sink > 0.0, "dense shape benchmark must hit support boxes");
        require(elapsedMs < 250L, "dense shape queries too slow: " + elapsedMs + " ms for 2000 calls");
    }

    private static double referenceTop(List<AABB> boxes, double lx, double lz, double localMaxY, double tol) {
        double best = Double.NEGATIVE_INFINITY;
        for (AABB b : boxes) {
            if (lx >= b.minX - tol && lx <= b.maxX + tol && lz >= b.minZ - tol && lz <= b.maxZ + tol) {
                if (b.maxY <= localMaxY + 1.0E-6 && b.maxY > best) {
                    best = b.maxY;
                }
            }
        }
        return best;
    }

    private static void testBlowoutShelterRayCases() {
        require(BlowoutShelter.shapeCoversRay(Shapes.block(), 0.5, 0.5, 0.62, 1.0), "full block covers eye ray");
        require(!BlowoutShelter.shapeCoversRay(Shapes.empty(), 0.5, 0.5, 0.62, 1.0), "empty never covers");

        VoxelShape lowSlab = Shapes.box(0.0, 0.0, 0.0, 1.0, 0.5, 1.0);
        require(!BlowoutShelter.shapeCoversRay(lowSlab, 0.5, 0.5, 0.62, 1.0), "low slab below eye ray");
        require(BlowoutShelter.shapeCoversRay(lowSlab, 0.5, 0.5, 0.0, 1.0), "low slab covers full-block ray");

        // All 6 topological cases where bottom < minY (0.62) and top > maxY (1.0):
        VoxelShape solidWall = Shapes.box(0.0, 0.0, 0.0, 1.0, 1.5, 1.0);
        require(BlowoutShelter.shapeCoversRay(solidWall, 0.5, 0.5, 0.62, 1.0), "case 1: solid wall [0, 1.5]");

        VoxelShape gapOnly = Shapes.or(
                Shapes.box(0.0, 0.0, 0.0, 1.0, 0.30, 1.0),
                Shapes.box(0.0, 1.20, 0.0, 1.0, 1.50, 1.0));
        require(!BlowoutShelter.shapeCoversRay(gapOnly, 0.5, 0.5, 0.62, 1.0), "case 2: gap (0.30, 1.20)");

        VoxelShape lowerOverlap = Shapes.or(
                Shapes.box(0.0, 0.0, 0.0, 1.0, 0.80, 1.0),
                Shapes.box(0.0, 1.20, 0.0, 1.0, 1.50, 1.0));
        require(BlowoutShelter.shapeCoversRay(lowerOverlap, 0.5, 0.5, 0.62, 1.0), "case 3: lower overlap [0, 0.80]");

        VoxelShape upperOverlap = Shapes.or(
                Shapes.box(0.0, 0.0, 0.0, 1.0, 0.30, 1.0),
                Shapes.box(0.0, 0.80, 0.0, 1.0, 1.50, 1.0));
        require(BlowoutShelter.shapeCoversRay(upperOverlap, 0.5, 0.5, 0.62, 1.0), "case 4: upper overlap [0.80, 1.50]");

        VoxelShape island = Shapes.or(
                Shapes.or(
                        Shapes.box(0.0, 0.0, 0.0, 1.0, 0.30, 1.0),
                        Shapes.box(0.0, 0.70, 0.0, 1.0, 0.80, 1.0)),
                Shapes.box(0.0, 1.20, 0.0, 1.0, 1.50, 1.0));
        require(BlowoutShelter.shapeCoversRay(island, 0.5, 0.5, 0.62, 1.0), "case 5: island [0.70, 0.80]");

        VoxelShape wallPlusCap = Shapes.or(
                Shapes.box(0.0, 0.0, 0.0, 1.0, 1.20, 1.0),
                Shapes.box(0.0, 1.30, 0.0, 1.0, 1.50, 1.0));
        require(BlowoutShelter.shapeCoversRay(wallPlusCap, 0.5, 0.5, 0.62, 1.0), "case 6: wall [0, 1.20] + cap [1.30, 1.50]");
    }

    private static void near(double actual, double expected, String msg) {
        require(Double.isFinite(actual) && Math.abs(actual - expected) <= 1.0E-5,
                msg + ": actual=" + actual + " expected=" + expected);
    }

    private static void require(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError(msg);
        }
    }
}
