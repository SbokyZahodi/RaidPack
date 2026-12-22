package com.raidpack.client.anim;

import com.raidpack.anim.AnimMath.Vec3d;
import com.raidpack.anim.SurfaceSampler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Samples real Minecraft block collision {@link VoxelShape} heights under each foot
 * (stairs, slabs, curbs, slopes, uneven terrain) for grounded 2-Bone Leg IK.
 */
public final class WorldSurfaceSampler implements SurfaceSampler {
    private static final double HORIZ_TOL = 0.005;
    private static final double NARROW_TOL = 1.0E-4;
    private static final int MAX_OVERHANG_STEPS = 16;

    private final Level level;
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

    public WorldSurfaceSampler(Level level) {
        this.level = level;
    }

    @Override
    public SurfaceSample sample(double x, double z, double refY) {
        double h = queryHeight(x, z, refY);
        // Wide enough (0.26m) to smooth out 1/8-block FramedBlocks slope collision micro-steps into a steady plane normal.
        double eps = 0.26;
        double hxP = queryHeight(x + eps, z, refY);
        double hxM = queryHeight(x - eps, z, refY);
        double hzP = queryHeight(x, z + eps, refY);
        double hzM = queryHeight(x, z - eps, refY);

        // Ignore sheer wall jumps (>0.38m) when estimating local slope normal
        double dhdx = (Math.abs(hxP - h) <= 0.38 && Math.abs(hxM - h) <= 0.38) ? (hxP - hxM) / (2.0 * eps) : 0.0;
        double dhdz = (Math.abs(hzP - h) <= 0.38 && Math.abs(hzM - h) <= 0.38) ? (hzP - hzM) / (2.0 * eps) : 0.0;
        Vec3d normal = new Vec3d(-dhdx, 1.0, -dhdz).normalize();
        return new SurfaceSample(h, normal);
    }

    @Override
    public double heightAt(double x, double z, double refY) {
        return queryHeight(x, z, refY);
    }

    /**
     * Vertical clearance from {@code y} down to the nearest solid support below within ~1.2m,
     * or {@link Double#POSITIVE_INFINITY} when no support exists (cliff/pit/airborne jump).
     * Used to distinguish FramedBlocks slope/stair micro-drops from genuine jumping or falling.
     */
    public double heightAboveSupport(double x, double y, double z) {
        double h = queryHeightRaw(x, z, y, 0.35);
        return h > Double.NEGATIVE_INFINITY ? Math.max(0.0, y - h) : Double.POSITIVE_INFINITY;
    }

    private double queryHeight(double x, double z, double refY) {
        double bestH = queryHeightRaw(x, z, refY, 0.55);
        return bestH > Double.NEGATIVE_INFINITY ? bestH : refY;
    }

    private double queryHeightRaw(double x, double z, double refY, double maxAbove) {
        if (level == null) {
            return Double.NEGATIVE_INFINITY;
        }
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        double lx = x - bx;
        double lz = z - bz;
        int baseY = (int) Math.floor(refY);

        double bestH = Double.NEGATIVE_INFINITY;
        double worldMaxY = refY + maxAbove;
        // Scan from +1 block above down to -1 block below feet to pick highest valid support <= refY + maxAbove
        for (int dy = 1; dy >= -1; dy--) {
            int by = baseY + dy;
            cursor.set(bx, by, bz);
            if (!level.isLoaded(cursor)) {
                continue;
            }
            BlockState state = level.getBlockState(cursor);
            if (state.isAir()) {
                continue;
            }
            VoxelShape shape = state.getCollisionShape(level, cursor);
            if (shape.isEmpty()) {
                continue;
            }
            if (shape == Shapes.block()) {
                double worldTop = by + 1.0;
                if (worldTop <= worldMaxY + 1.0E-6 && worldTop > bestH) {
                    bestH = worldTop;
                }
                continue;
            }
            if (by + shape.max(Direction.Axis.Y) <= bestH) {
                continue;
            }
            double localTop = supportTopInShape(shape, lx, lz, worldMaxY - by);
            if (localTop > Double.NEGATIVE_INFINITY) {
                double worldTop = by + localTop;
                if (worldTop <= worldMaxY + 1.0E-6 && worldTop > bestH) {
                    bestH = worldTop;
                }
            }
        }
        return bestH;
    }

    /**
     * Finds the highest open top surface of {@code shape} at local horizontal coordinates
     * {@code (lx, lz)} with {@code y <= localMaxY}. Uses {@link VoxelShape#collide}
     * ({@code O(log Nx + log Nz + Ny)}) instead of {@link VoxelShape#forAllBoxes} so dense
     * multi-million-cell voxel shapes (e.g. ZCraft full-mode props) never stall the render thread.
     */
    static double supportTopInShape(VoxelShape shape, double lx, double lz, double localMaxY) {
        if (shape.isEmpty()) {
            return Double.NEGATIVE_INFINITY;
        }
        if (shape == Shapes.block()) {
            if (lx < -HORIZ_TOL || lx > 1.0 + HORIZ_TOL || lz < -HORIZ_TOL || lz > 1.0 + HORIZ_TOL) {
                return Double.NEGATIVE_INFINITY;
            }
            return 1.0 <= localMaxY + 1.0E-6 ? 1.0 : Double.NEGATIVE_INFINITY;
        }
        double minX = shape.min(Direction.Axis.X);
        double maxX = shape.max(Direction.Axis.X);
        if (lx < minX - HORIZ_TOL || lx > maxX + HORIZ_TOL) {
            return Double.NEGATIVE_INFINITY;
        }
        double minZ = shape.min(Direction.Axis.Z);
        double maxZ = shape.max(Direction.Axis.Z);
        if (lz < minZ - HORIZ_TOL || lz > maxZ + HORIZ_TOL) {
            return Double.NEGATIVE_INFINITY;
        }
        double minY = shape.min(Direction.Axis.Y);
        if (minY > localMaxY + 1.0E-6) {
            return Double.NEGATIVE_INFINITY;
        }
        double maxY = shape.max(Direction.Axis.Y);

        // Fast path (terrain, slabs, stairs, slopes, floor props): sweep down from above shape.max(Y).
        double startY = maxY + 0.01;
        double maxDrop = startY - minY + 0.01;
        AABB topProbe = new AABB(
                lx - HORIZ_TOL, startY, lz - HORIZ_TOL,
                lx + HORIZ_TOL, startY + 0.01, lz + HORIZ_TOL);
        double moved = shape.collide(Direction.Axis.Y, topProbe, -maxDrop);
        if (moved <= -maxDrop + 1.0E-5) {
            return Double.NEGATIVE_INFINITY;
        }
        double topY = startY + moved;
        if (topY <= localMaxY + 1.0E-6) {
            return topY;
        }

        // Shape rises above localMaxY (wall, shelf, arch, or adjacent high step).
        // Re-test with a narrow probe at (lx, lz) so an adjacent wall within +-0.005 does not mask a low step.
        if (lx >= minX - NARROW_TOL && lx <= maxX + NARROW_TOL
                && lz >= minZ - NARROW_TOL && lz <= maxZ + NARROW_TOL) {
            AABB narrowTop = new AABB(
                    lx - NARROW_TOL, startY, lz - NARROW_TOL,
                    lx + NARROW_TOL, startY + 0.01, lz + NARROW_TOL);
            double narrowMoved = shape.collide(Direction.Axis.Y, narrowTop, -maxDrop);
            if (narrowMoved <= -maxDrop + 1.0E-5) {
                return Double.NEGATIVE_INFINITY;
            }
            double narrowY = startY + narrowMoved;
            if (narrowY <= localMaxY + 1.0E-6) {
                return narrowY;
            }

            // Look below the overhang for an open top face (empty immediately above candY),
            // rejecting internal voxel-grid cuts inside a solid vertical pillar/wall.
            double cursorY = localMaxY;
            for (int iter = 0; iter < MAX_OVERHANG_STEPS && cursorY > minY + 1.0E-6; iter++) {
                double drop = cursorY - minY + 0.01;
                AABB downProbe = new AABB(
                        lx - NARROW_TOL, cursorY, lz - NARROW_TOL,
                        lx + NARROW_TOL, cursorY + 0.01, lz + NARROW_TOL);
                double dyMoved = shape.collide(Direction.Axis.Y, downProbe, -drop);
                if (dyMoved <= -drop + 1.0E-5) {
                    break;
                }
                double candY = cursorY + dyMoved;
                AABB upProbe = new AABB(
                        lx - NARROW_TOL, candY - 1.0E-3, lz - NARROW_TOL,
                        lx + NARROW_TOL, candY, lz + NARROW_TOL);
                double clearance = shape.collide(Direction.Axis.Y, upProbe, 2.0E-3);
                if (clearance > 1.0E-5) {
                    return candY;
                }
                cursorY = candY - 1.0E-4;
            }
        }
        return Double.NEGATIVE_INFINITY;
    }
}
