package com.example.examplemod.extraction;

import com.example.examplemod.region.ZoneRegion;
import net.minecraft.core.BlockPos;

/**
 * Geometry of the raid rule that keeps the base closed.
 *
 * <p>While a raid is active the safe zone cannot be entered: a participant who
 * ends up inside is pushed back into the field, so the only normal way back to
 * the base stays a finished extraction. The rule lives here as side-effect free
 * geometry so it can be checked by {@code RaidSafeZoneGuardTest} without a
 * running level.</p>
 */
public final class RaidSafeZoneGuard {
    /**
     * Safety limit for leaving a chunk-shaped region through a block face that
     * is not aligned with its chunk grid. Box and polygon regions leave after
     * the first step.
     */
    private static final int MAX_PUSHBACK_STEPS = 64;

    private RaidSafeZoneGuard() {
    }

    /** True when a raid participant at this position has to be pushed back out. */
    public static boolean closedAt(ZoneRegion safeZone, String dimensionId, BlockPos position) {
        return safeZone != null && safeZone.contains(dimensionId, position);
    }

    /**
     * Nearest block strictly outside the safe zone, at the same height as the
     * caught position. Used only when no previous field position is known.
     * Polygon and chunk regions are left through their outer X/Z bounding box:
     * anything beyond every contour coordinate is outside the shape as well.
     */
    public static BlockPos nearestOutside(ZoneRegion safeZone, String dimensionId, BlockPos position) {
        int x = position.getX();
        int z = position.getZ();
        int y = position.getY();
        // Distance in blocks to the block just past each bounding-box face.
        int west = x - safeZone.min().getX() + 1;
        int east = safeZone.max().getX() - x + 1;
        int north = z - safeZone.min().getZ() + 1;
        int south = safeZone.max().getZ() - z + 1;

        BlockPos target;
        int stepX = 0;
        int stepZ = 0;
        if (west <= east && west <= north && west <= south) {
            stepX = -1;
            target = new BlockPos(safeZone.min().getX() - 1, y, z);
        } else if (east <= north && east <= south) {
            stepX = 1;
            target = new BlockPos(safeZone.max().getX() + 1, y, z);
        } else if (north <= south) {
            stepZ = -1;
            target = new BlockPos(x, y, safeZone.min().getZ() - 1);
        } else {
            stepZ = 1;
            target = new BlockPos(x, y, safeZone.max().getZ() + 1);
        }
        for (int step = 0; step < MAX_PUSHBACK_STEPS && safeZone.contains(dimensionId, target); step++) {
            target = target.offset(stepX, 0, stepZ);
        }
        return target;
    }
}
