package com.raidpack.client.model;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Exposed skin span on an authored sleeve, measured in neutral player space. */
public record ArmorSleeveCuff(float skinStartY, float skinEndY, float centerX, float centerZ,
                              float halfWidth, float halfDepth) {
    public static final ArmorSleeveCuff BARE_ARM = new ArmorSleeveCuff(0, Float.POSITIVE_INFINITY, 0, 0, 0, 0);
    // Weld matching positions across texture seams at one thousandth of a model pixel.
    private static final int WELD_UNITS_PER_BLOCK = 16_000;
    private static final int WELD_UNITS_PER_PIXEL = 1_000;
    private static final float GAP_SAMPLE_STEP = 0.01F;
    private static final float GAP_RAY_MAX = 0.22F;
    private static final float GAP_OVERLAP = 0.015F;
    private static final float GAP_CLEARANCE = 0.003F;
    private static final int SOLID_WALL_RUN = 5;

    public ArmorSleeveCuff(float skinStartY, float centerX, float centerZ, float halfWidth, float halfDepth) {
        this(skinStartY, Float.POSITIVE_INFINITY, centerX, centerZ, halfWidth, halfDepth);
    }

    static ArmorSleeveCuff find(float[] triangles) {
        if (triangles.length == 0) return BARE_ARM;
        int endY = Integer.MIN_VALUE;
        for (int i = 1; i < triangles.length; i += 3) endY = Math.max(endY, snap(triangles[i]));

        // Inspect the final pixel of sleeve. Closed gloves have no opening here.
        Map<Edge, Integer> uses = new HashMap<>();
        for (int i = 0; i < triangles.length; i += 9) {
            for (int corner = 0; corner < 3; corner++) {
                int first = i + corner * 3;
                int second = i + (corner + 1) % 3 * 3;
                if (Math.min(snap(triangles[first + 1]), snap(triangles[second + 1]))
                        < endY - WELD_UNITS_PER_PIXEL) continue;
                Point a = point(triangles, first);
                Point b = point(triangles, second);
                if (!a.equals(b)) uses.merge(new Edge(a, b), 1, Integer::sum);
            }
        }
        Map<Point, List<Point>> boundary = new HashMap<>();
        uses.forEach((edge, count) -> {
            if (count == 1) {
                boundary.computeIfAbsent(edge.a, ignored -> new ArrayList<>()).add(edge.b);
                boundary.computeIfAbsent(edge.b, ignored -> new ArrayList<>()).add(edge.a);
            }
        });

        ArmorSleeveCuff cuff = null;
        int furthestOpening = Integer.MIN_VALUE;
        while (!boundary.isEmpty()) {
            List<Point> loop = takeLoop(boundary);
            if (loop.isEmpty()) continue;
            int end = loop.stream().mapToInt(Point::y).max().orElseThrow();
            ArmorSleeveCuff opening = fitRectangle(loop);
            if (opening == null || hasEndCap(opening, triangles)) continue;
            if (cuff == null || end > furthestOpening || end == furthestOpening
                    && opening.halfWidth * opening.halfDepth < cuff.halfWidth * cuff.halfDepth) {
                cuff = opening;
                furthestOpening = end;
            }
        }
        if (cuff != null) return cuff;
        return findMidArmGap(triangles);
    }

    /**
     * Detects a bare forearm opening between a rolled-up sleeve and a closed
     * glove (for example, short sleeves with wrist straps and tactical gloves).
     */
    private static ArmorSleeveCuff findMidArmGap(float[] triangles) {
        float minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
        for (int i = 1; i < triangles.length; i += 3) {
            minY = Math.min(minY, triangles[i]);
            maxY = Math.max(maxY, triangles[i]);
        }
        if (maxY < 0.65F) return null;

        List<ArmorSleeveCuff> loops = findBoundaryRectangles(triangles);
        List<Float> xs = new ArrayList<>();
        List<Float> zs = new ArrayList<>();
        for (ArmorSleeveCuff loop : loops) {
            if (loop.skinStartY > 0.15F && loop.skinStartY < maxY - 0.05F) {
                xs.add(loop.centerX);
                zs.add(loop.centerZ);
            }
        }
        if (xs.isEmpty()) return null;
        xs.sort(Float::compare);
        zs.sort(Float::compare);
        float cx = xs.get(xs.size() / 2);
        float cz = zs.get(zs.size() / 2);

        float sampleStart = Math.max(0.15F, minY + 0.06F);
        float sampleEnd = maxY - 0.06F;
        if (sampleEnd <= sampleStart + GAP_SAMPLE_STEP) return null;

        int count = (int) Math.floor((sampleEnd - sampleStart) / GAP_SAMPLE_STEP) + 1;
        float[] ys = new float[count];
        boolean[] solid = new boolean[count];
        int firstOpen = -1, lastOpen = -1, openCount = 0;
        for (int i = 0; i < count; i++) {
            float y = sampleStart + i * GAP_SAMPLE_STEP;
            ys[i] = y;
            int hits = 0;
            if (raySideDistance(triangles, cx, y, cz, 1, 0) > 0) hits++;
            if (raySideDistance(triangles, cx, y, cz, -1, 0) > 0) hits++;
            if (raySideDistance(triangles, cx, y, cz, 0, 1) > 0) hits++;
            if (raySideDistance(triangles, cx, y, cz, 0, -1) > 0) hits++;
            solid[i] = hits == 4;
            if (hits <= 1) {
                if (firstOpen < 0) firstOpen = i;
                lastOpen = i;
                openCount++;
            }
        }
        if (openCount < 2) return null;

        float sleeveEnd = ys[0];
        for (int i = firstOpen, run = 0; i >= 0; i--) {
            if (solid[i]) {
                if (++run >= SOLID_WALL_RUN) {
                    sleeveEnd = ys[i + SOLID_WALL_RUN - 1];
                    break;
                }
            } else {
                run = 0;
            }
        }
        float gloveStart = ys[count - 1];
        for (int i = lastOpen, run = 0; i < count; i++) {
            if (solid[i]) {
                if (++run >= SOLID_WALL_RUN) {
                    gloveStart = ys[i - SOLID_WALL_RUN + 1];
                    break;
                }
            } else {
                run = 0;
            }
        }

        float skinStart = Math.max(minY, sleeveEnd - GAP_OVERLAP);
        float skinEnd = Math.min(maxY - 0.01F, gloveStart + GAP_OVERLAP);
        if (skinEnd <= skinStart + 0.02F) return null;

        float minPosX = GAP_RAY_MAX, minNegX = GAP_RAY_MAX, minPosZ = GAP_RAY_MAX, minNegZ = GAP_RAY_MAX;
        for (float y = skinStart; y <= skinEnd + 1.0E-5F; y += 0.005F) {
            float d;
            if ((d = raySideDistance(triangles, cx, y, cz, 1, 0)) > 0) minPosX = Math.min(minPosX, d);
            if ((d = raySideDistance(triangles, cx, y, cz, -1, 0)) > 0) minNegX = Math.min(minNegX, d);
            if ((d = raySideDistance(triangles, cx, y, cz, 0, 1)) > 0) minPosZ = Math.min(minPosZ, d);
            if ((d = raySideDistance(triangles, cx, y, cz, 0, -1)) > 0) minNegZ = Math.min(minNegZ, d);
        }
        float x0 = cx - minNegX + GAP_CLEARANCE;
        float x1 = cx + minPosX - GAP_CLEARANCE;
        float z0 = cz - minNegZ + GAP_CLEARANCE;
        float z1 = cz + minPosZ - GAP_CLEARANCE;
        if (x1 <= x0 + 0.05F || z1 <= z0 + 0.05F) return null;
        return new ArmorSleeveCuff(skinStart, skinEnd, (x0 + x1) * 0.5F, (z0 + z1) * 0.5F,
                (x1 - x0) * 0.5F, (z1 - z0) * 0.5F);
    }

    private static List<ArmorSleeveCuff> findBoundaryRectangles(float[] triangles) {
        Map<Edge, Integer> uses = new HashMap<>();
        for (int i = 0; i < triangles.length; i += 9) {
            for (int corner = 0; corner < 3; corner++) {
                Point a = point(triangles, i + corner * 3);
                Point b = point(triangles, i + (corner + 1) % 3 * 3);
                if (!a.equals(b)) uses.merge(new Edge(a, b), 1, Integer::sum);
            }
        }
        Map<Point, List<Point>> boundary = new HashMap<>();
        uses.forEach((edge, count) -> {
            if (count == 1) {
                boundary.computeIfAbsent(edge.a, ignored -> new ArrayList<>()).add(edge.b);
                boundary.computeIfAbsent(edge.b, ignored -> new ArrayList<>()).add(edge.a);
            }
        });
        List<ArmorSleeveCuff> loops = new ArrayList<>();
        while (!boundary.isEmpty()) {
            List<Point> loop = takeLoop(boundary);
            if (loop.isEmpty()) continue;
            ArmorSleeveCuff rect = fitRectangle(loop);
            if (rect != null) loops.add(rect);
        }
        return loops;
    }

    private static float raySideDistance(float[] triangles, float cx, float y, float cz, float dx, float dz) {
        float best = -1;
        for (int i = 0; i < triangles.length; i += 9) {
            float ay = triangles[i + 1], by = triangles[i + 4], ey = triangles[i + 7];
            if (y < Math.min(ay, Math.min(by, ey)) - 1.0E-5F || y > Math.max(ay, Math.max(by, ey)) + 1.0E-5F) continue;
            float ax = triangles[i], az = triangles[i + 2];
            float e1x = triangles[i + 3] - ax, e1y = by - ay, e1z = triangles[i + 5] - az;
            float e2x = triangles[i + 6] - ax, e2y = ey - ay, e2z = triangles[i + 8] - az;
            float px = -dz * e2y, py = dz * e2x - dx * e2z, pz = dx * e2y;
            float det = e1x * px + e1y * py + e1z * pz;
            if (Math.abs(det) < 1.0E-8F) continue;
            float inv = 1.0F / det;
            float tx = cx - ax, ty = y - ay, tz = cz - az;
            float u = (tx * px + ty * py + tz * pz) * inv;
            if (u < -1.0E-4F || u > 1.0F + 1.0E-4F) continue;
            float qx = ty * e1z - tz * e1y, qy = tz * e1x - tx * e1z, qz = tx * e1y - ty * e1x;
            float v = (dx * qx + dz * qz) * inv;
            if (v < -1.0E-4F || u + v > 1.0F + 1.0E-4F) continue;
            float t = (e2x * qx + e2y * qy + e2z * qz) * inv;
            if (t > 0.02F && t < GAP_RAY_MAX && (best < 0 || t < best)) best = t;
        }
        return best;
    }

    private static boolean hasEndCap(ArmorSleeveCuff opening, float[] triangles) {
        // A closed glove may have a separate end face inside a visible rim.
        // Trace along the arm through the opening's center to detect that cap.
        for (int i = 0; i < triangles.length; i += 9) {
            float y = triangles[i + 1], by = triangles[i + 4], cy = triangles[i + 7];
            if (Math.max(y, Math.max(by, cy)) < opening.skinStartY) continue;
            float x = triangles[i], z = triangles[i + 2];
            float bx = triangles[i + 3] - x, bz = triangles[i + 5] - z;
            float cx = triangles[i + 6] - x, cz = triangles[i + 8] - z;
            float area = bx * cz - bz * cx;
            if (Math.abs(area) < 1.0E-8F) continue;
            float dx = opening.centerX - x, dz = opening.centerZ - z;
            float u = (dx * cz - dz * cx) / area;
            float v = (bx * dz - bz * dx) / area;
            if (u >= -1.0E-5F && v >= -1.0E-5F && u + v <= 1.0F + 1.0E-5F
                    && y + u * (by - y) + v * (cy - y) >= opening.skinStartY) return true;
        }
        return false;
    }

    private static List<Point> takeLoop(Map<Point, List<Point>> boundary) {
        Point start = boundary.keySet().iterator().next();
        Point current = start;
        Point previous = null;
        List<Point> loop = new ArrayList<>();
        do {
            List<Point> neighbors = boundary.remove(current);
            if (neighbors == null || neighbors.size() != 2) return List.of();
            loop.add(current);
            Point next = neighbors.get(0).equals(previous) ? neighbors.get(1) : neighbors.get(0);
            previous = current;
            current = next;
        } while (!current.equals(start));
        return loop;
    }

    private static ArmorSleeveCuff fitRectangle(List<Point> loop) {
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        long signedArea = 0;
        for (int i = 0; i < loop.size(); i++) {
            Point a = loop.get(i);
            Point b = loop.get((i + 1) % loop.size());
            minX = Math.min(minX, a.x);
            minY = Math.min(minY, a.y);
            minZ = Math.min(minZ, a.z);
            maxX = Math.max(maxX, a.x);
            maxZ = Math.max(maxZ, a.z);
            signedArea += (long) a.x * b.z - (long) a.z * b.x;
        }
        float halfWidth = (maxX - minX) * .5F;
        float halfDepth = (maxZ - minZ) * .5F;
        // A seam or a slit in a sleeve is too narrow to receive a hand.
        if (Math.min(halfWidth, halfDepth) < WELD_UNITS_PER_PIXEL || signedArea == 0) return null;
        float centerX = minX + halfWidth;
        float centerZ = minZ + halfDepth;
        float winding = Math.signum(signedArea);
        float scale = 1.0F;
        // Fit a rectangular hand inside the rim, including its beveled corners.
        for (int i = 0; i < loop.size(); i++) {
            Point a = loop.get(i);
            Point b = loop.get((i + 1) % loop.size());
            int dx = b.x - a.x;
            int dz = b.z - a.z;
            float reach = Math.abs(dx) * halfDepth + Math.abs(dz) * halfWidth;
            if (reach == 0) continue;
            float clearance = winding * (dx * (centerZ - a.z) - dz * (centerX - a.x));
            scale = Math.min(scale, clearance / reach);
        }
        if (scale <= 0) return null;
        // Start just inside the most recessed edge so an uneven cuff stays joined to the hand.
        return new ArmorSleeveCuff(
                (minY - WELD_UNITS_PER_PIXEL / 8.0F) / WELD_UNITS_PER_BLOCK,
                centerX / WELD_UNITS_PER_BLOCK, centerZ / WELD_UNITS_PER_BLOCK,
                halfWidth * scale / WELD_UNITS_PER_BLOCK, halfDepth * scale / WELD_UNITS_PER_BLOCK);
    }

    private static Point point(float[] points, int index) {
        return new Point(snap(points[index]), snap(points[index + 1]), snap(points[index + 2]));
    }

    private static int snap(float coordinate) {
        return Math.round(coordinate * WELD_UNITS_PER_BLOCK);
    }

    private record Point(int x, int y, int z) implements Comparable<Point> {
        @Override
        public int compareTo(Point other) {
            int byX = Integer.compare(x, other.x);
            if (byX != 0) return byX;
            int byY = Integer.compare(y, other.y);
            return byY != 0 ? byY : Integer.compare(z, other.z);
        }
    }

    private record Edge(Point a, Point b) {
        private Edge {
            if (a.compareTo(b) > 0) {
                Point swap = a;
                a = b;
                b = swap;
            }
        }
    }
}
