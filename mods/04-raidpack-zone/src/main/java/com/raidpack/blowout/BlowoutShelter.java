package com.raidpack.blowout;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;

/**
 * "Roof over the head" shelter check. A player survives the strike only under
 * a real ceiling. The scan follows several vertical rays through the player's
 * footprint and uses the block collision shape instead of relying only on
 * {@code isFaceSturdy}: custom blocks can have a perfectly valid roof shape
 * without advertising a sturdy downward face. Tree crowns still do not count
 * because leaves have no collision shape, while houses, slabs, stairs, glass
 * and caves do.
 */
public final class BlowoutShelter {
    /** How far above the eyes the scan looks for a ceiling, in blocks. */
    public static final int SCAN_HEIGHT = 16;
    /** Number of vertical rays through the player's footprint. */
    public static final int ROOF_SAMPLE_COUNT = 5;
    /** Minimum covered rays required for a roof to count. */
    public static final int MIN_COVERED_SAMPLES = 3;

    private static final double PLAYER_EYE_HEIGHT = 1.62D;
    private static final double[][] ROOF_SAMPLES = {
            {0.50D, 0.50D},
            {0.22D, 0.22D},
            {0.78D, 0.22D},
            {0.22D, 0.78D},
            {0.78D, 0.78D}
    };

    private BlowoutShelter() {
    }

    /**
     * Pure column rule, free of Minecraft types for unit tests: the list
     * holds "sturdy downward face" flags from the eye block upwards.
     * Sheltered when any of the scanned blocks is a real ceiling.
     */
    public static boolean columnSheltered(List<Boolean> sturdyDownAboveEyes) {
        if (sturdyDownAboveEyes == null) {
            return false;
        }
        int limit = Math.min(sturdyDownAboveEyes.size(), SCAN_HEIGHT);
        for (int index = 0; index < limit; index++) {
            if (Boolean.TRUE.equals(sturdyDownAboveEyes.get(index))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Pure coverage rule used by the world query and its standalone tests.
     * A small gap at the edge of a roof is tolerated, but an open majority of
     * the player's footprint is still treated as open sky.
     */
    public static boolean coverageSheltered(int coveredSamples, int sampleCount) {
        return sampleCount > 0
                && coveredSamples >= MIN_COVERED_SAMPLES
                && coveredSamples * 2 >= sampleCount;
    }

    /** Server-side check for one player position (feet block). */
    public static boolean isSheltered(ServerLevel level, BlockPos feet) {
        if (level == null || feet == null) {
            return false;
        }
        int eyeY = feet.getY() + 1;
        int topY = Math.min(eyeY + SCAN_HEIGHT, level.getMaxBuildHeight());
        int coveredSamples = 0;

        for (double[] sample : ROOF_SAMPLES) {
            if (rayHitsRoof(level, feet, eyeY, topY, sample[0], sample[1])) {
                coveredSamples++;
            }
        }

        return coverageSheltered(coveredSamples, ROOF_SAMPLE_COUNT);
    }

    private static boolean rayHitsRoof(ServerLevel level, BlockPos feet, int eyeY,
                                       int topY, double localX, double localZ) {
        for (int y = eyeY; y < topY; y++) {
            BlockPos pos = new BlockPos(feet.getX(), y, feet.getZ());
            if (!level.isLoaded(pos)) {
                // Unknown space is not shelter: fail closed for this ray.
                return false;
            }

            var state = level.getBlockState(pos);
            if (state.isAir()) {
                continue;
            }

            VoxelShape shape = state.getCollisionShape(level, pos);
            double minY = y == feet.getY() + 1 ? PLAYER_EYE_HEIGHT - 1.0D : 0.0D;
            if (shapeCoversRay(shape, localX, localZ, minY, 1.0D)) {
                return true;
            }

            // A few custom blocks expose a sturdy face but no collision
            // shape. Keep that legacy signal for the centre ray only.
            if (shape.isEmpty() && localX == 0.50D && localZ == 0.50D
                    && state.isFaceSturdy(level, pos, Direction.DOWN)) {
                return true;
            }

            // Some map/build blocks intentionally have no collision while
            // still rendering as a solid opaque cube. Treat those as a roof;
            // foliage and decorative transparent blocks do not pass this test.
            if (shape.isEmpty() && state.isSolidRender(level, pos)) {
                return true;
            }
        }
        return false;
    }

    public static boolean shapeCoversRay(VoxelShape shape, double localX, double localZ,
                                         double minY, double maxY) {
        if (shape.isEmpty() || maxY <= minY) {
            return false;
        }
        if (shape == Shapes.block()) {
            return localX >= 0.0D && localX < 1.0D
                    && localZ >= 0.0D && localZ < 1.0D
                    && 1.0D > minY && 0.0D < maxY;
        }
        double top = shape.max(Direction.Axis.Y, localZ, localX);
        if (top <= minY) {
            return false;
        }
        double bottom = shape.min(Direction.Axis.Y, localZ, localX);
        if (bottom >= maxY) {
            return false;
        }
        if (top <= maxY || bottom >= minY) {
            return true;
        }
        // Rare case: column spans both below minY and above maxY (e.g. tall fence/shelf at eye block).
        // Verify whether any solid part actually intersects (minY, maxY) without invoking toAabbs()/forAllBoxes().
        double eps = 1.0E-5D;
        double span = maxY - minY;
        AABB downFromMax = new AABB(
                localX - eps, maxY, localZ - eps,
                localX + eps, maxY + 0.01D, localZ + eps);
        double downMoved = shape.collide(Direction.Axis.Y, downFromMax, -span);
        if (maxY + downMoved > minY + 1.0E-6D) {
            return true;
        }
        double upSpan = top - minY + 0.01D;
        AABB upFromMin = new AABB(
                localX - eps, minY - 0.01D, localZ - eps,
                localX + eps, minY, localZ + eps);
        double upMoved = shape.collide(Direction.Axis.Y, upFromMin, upSpan);
        if (upMoved >= upSpan - 1.0E-5D) {
            // No new voxel starts above minY even though top > maxY: solid wall continues through minY..top.
            return true;
        }
        double nextStart = minY + upMoved;
        if (nextStart < maxY - 1.0E-6D) {
            return true;
        }
        // Check if a solid span runs through maxY and stops below nextStart (e.g. [0, 1.2] U [1.3, 1.5]).
        double probeY = nextStart - 1.0E-4D;
        double probeDrop = probeY - minY;
        if (probeDrop <= 1.0E-6D) {
            return false;
        }
        AABB downBelowNext = new AABB(
                localX - eps, probeY, localZ - eps,
                localX + eps, probeY + 0.01D, localZ + eps);
        double hitBelowNext = probeY + shape.collide(Direction.Axis.Y, downBelowNext, -probeDrop);
        return hitBelowNext > minY + 1.0E-6D;
    }
}
