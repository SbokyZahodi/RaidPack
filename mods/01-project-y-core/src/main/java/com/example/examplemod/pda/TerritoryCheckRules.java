package com.example.examplemod.pda;

import java.util.ArrayList;
import java.util.List;

/**
 * Shared territory objective rules, independent of world and rendering state.
 *
 * <p>A field point is verified the moment the player steps into its marker:
 * there is no hold timer, so walking through the mark is enough. The points of
 * one quest are deliberately scattered over a wide district instead of
 * clustering around a single anchor.</p>
 */
public final class TerritoryCheckRules {
    /** Number of field points a single territory-check quest asks to verify. */
    public static final int POINT_COUNT = 3;
    /** Horizontal and vertical tolerance of one point marker, in blocks. */
    public static final int TARGET_RADIUS = 6;
    /** Radius of the district the points of one quest are scattered over. */
    public static final int AREA_RADIUS = 160;
    /** Smallest allowed distance between two points of the same district. */
    public static final int MIN_POINT_DISTANCE = 96;

    private TerritoryCheckRules() {
    }

    public record Point(int x, int y, int z, boolean checked) {
        public boolean nearHorizontal(int playerX, int playerZ) {
            return distanceSquared(x, z, playerX, playerZ) <= (long) TARGET_RADIUS * TARGET_RADIUS;
        }

        public boolean contains(int playerX, int playerY, int playerZ) {
            return nearHorizontal(playerX, playerZ)
                    && Math.abs((long) playerY - y) <= TARGET_RADIUS;
        }
    }

    public record Progress(List<Point> points, int checked, boolean wrongHeight) {
        public List<Point> pendingPoints() {
            return points.stream().filter(point -> !point.checked()).toList();
        }
    }

    /**
     * Verifies every point the player currently stands in. Verification is
     * immediate: no time has to be spent inside the marker. Checked points stay
     * saved and are never reverted, so passing through the same marker again
     * changes nothing.
     */
    public static Progress visit(List<Point> points, int playerX, int playerY, int playerZ) {
        List<Point> updated = new ArrayList<>(points.size());
        int checked = 0;
        boolean wrongHeight = false;
        for (Point point : points) {
            boolean complete = point.checked();
            if (!complete) {
                if (point.contains(playerX, playerY, playerZ)) {
                    complete = true;
                } else if (point.nearHorizontal(playerX, playerZ)) {
                    wrongHeight = true;
                }
            }
            if (complete) {
                checked++;
            }
            updated.add(new Point(point.x(), point.y(), point.z(), complete));
        }
        return new Progress(List.copyOf(updated), checked, wrongHeight);
    }

    /** All points share one broad district and stay far apart from each other. */
    public static boolean fitsArea(int x, int z, int centerX, int centerZ, List<Point> selected) {
        if (distanceSquared(x, z, centerX, centerZ) > (long) AREA_RADIUS * AREA_RADIUS) {
            return false;
        }
        return selected.stream().allMatch(point -> distanceSquared(x, z, point.x(), point.z())
                >= (long) MIN_POINT_DISTANCE * MIN_POINT_DISTANCE);
    }

    private static long distanceSquared(int x, int z, int otherX, int otherZ) {
        long dx = (long) x - otherX;
        long dz = (long) z - otherZ;
        return dx * dx + dz * dz;
    }
}
