package com.example.examplemod.pda;

import java.util.ArrayList;
import java.util.List;

/** Shared territory objective rules, independent of world and rendering state. */
public final class TerritoryCheckRules {
    public static final int HOLD_TICKS = 10 * 20;
    public static final int POINT_COUNT = 3;
    public static final int TARGET_RADIUS = 6;
    public static final int AREA_RADIUS = 96;
    public static final int MIN_POINT_DISTANCE = 32;

    private TerritoryCheckRules() {
    }

    public record Point(int x, int y, int z, boolean checked, int ticks) {
        public boolean nearHorizontal(int playerX, int playerZ) {
            return distanceSquared(x, z, playerX, playerZ) <= (long) TARGET_RADIUS * TARGET_RADIUS;
        }

        public boolean contains(int playerX, int playerY, int playerZ) {
            return nearHorizontal(playerX, playerZ)
                    && Math.abs((long) playerY - y) <= TARGET_RADIUS;
        }
    }

    public record Progress(List<Point> points, int checked, int pointTicks, boolean wrongHeight) {
        public List<Point> pendingPoints() {
            return points.stream().filter(point -> !point.checked()).toList();
        }
    }

    /** Checked points stay saved, but never keep a hold timer or start another check. */
    public static Progress tick(List<Point> points, int playerX, int playerY, int playerZ) {
        List<Point> updated = new ArrayList<>(points.size());
        int checked = 0;
        int pointTicks = 0;
        boolean wrongHeight = false;
        for (Point point : points) {
            boolean complete = point.checked();
            int ticks = 0;
            if (!complete) {
                if (point.contains(playerX, playerY, playerZ)) {
                    ticks = Math.min(HOLD_TICKS, Math.min(HOLD_TICKS, Math.max(0, point.ticks())) + 1);
                    complete = ticks >= HOLD_TICKS;
                } else if (point.nearHorizontal(playerX, playerZ)) {
                    wrongHeight = true;
                }
            }
            if (complete) {
                checked++;
                ticks = 0;
            }
            pointTicks = Math.max(pointTicks, ticks);
            updated.add(new Point(point.x(), point.y(), point.z(), complete, ticks));
        }
        return new Progress(List.copyOf(updated), checked, pointTicks, wrongHeight);
    }

    /** All points share one broad district and have separate hold circles. */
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
