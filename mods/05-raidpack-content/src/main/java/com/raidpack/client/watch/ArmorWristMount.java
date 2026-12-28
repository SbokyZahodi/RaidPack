package com.raidpack.client.watch;

import com.raidpack.content.watch.WatchEffectLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * Wrist cross-section and contoured tapered strap profile in the same player-space coordinates
 * as the rendered armor mesh.
 */
public final class ArmorWristMount {
    public static final float WRIST_Y = 10F / 16F;
    /** Vertical span of the strap, centered on the elongated watch case rather than its top edge. */
    public static final float STRAP_BOTTOM = -.044F;
    public static final float STRAP_TOP = .016F;
    public static final float STRAP_THICKNESS = .014F;
    public static final float CLEARANCE = .004F;
    /** Kept as the overall wrist-band half-height covering the watch case footprint. */
    public static final float HALF_HEIGHT = .082F;
    public static final int SIDES = 12;

    /** Local X/Y footprint of the compact watch case (including side crown) in mount space. */
    public static final float CASE_LEFT = -.165F * WatchMount.CASE_SCALE - .002F;
    public static final float CASE_RIGHT = .152F * WatchMount.CASE_SCALE + .002F;
    public static final float CASE_BOTTOM = (WatchEffectLayout.DISPLAY_BOTTOM - .017F) * WatchMount.CASE_SCALE - .002F;
    public static final float CASE_TOP = .078F * WatchMount.CASE_SCALE + .002F;

    private static final float MAX_TAPER_SLOPE = .060F;
    private static final int FRONT_DIR = 3 * SIDES / 4; // (0, -1), back of left wrist facing the camera
    private static final float[] DIR_X = new float[SIDES];
    private static final float[] DIR_Z = new float[SIDES];
    private static final float TWO_COS_STEP = (float) (2.0D * Math.cos(2.0D * Math.PI / SIDES));

    static {
        for (int k = 0; k < SIDES; k++) {
            double angle = 2.0D * Math.PI * k / SIDES;
            DIR_X[k] = (float) Math.cos(angle);
            DIR_Z[k] = (float) Math.sin(angle);
        }
    }

    private final float x;
    private final float y;
    private final float z;
    private final float halfWidth;
    private final float halfDepth;
    private final float caseDepth;
    private final float strapFrontMin;
    private final float strapFrontMax;
    private final float[] botInDist;
    private final float[] topInDist;
    private final float[] botInX;
    private final float[] botInZ;
    private final float[] topInX;
    private final float[] topInZ;
    private final float[] botOutX;
    private final float[] botOutZ;
    private final float[] topOutX;
    private final float[] topOutZ;

    /** Box-shaped fallback mount (used for bare skin wrists and synthetic attachment tests). */
    public ArmorWristMount(float x, float y, float z, float halfWidth, float halfDepth) {
        this(x, y, z, halfWidth, halfDepth, halfDepth,
                boxSupports(Math.max(.01F, halfWidth - STRAP_THICKNESS), Math.max(.01F, halfDepth - STRAP_THICKNESS)),
                boxSupports(Math.max(.01F, halfWidth - STRAP_THICKNESS), Math.max(.01F, halfDepth - STRAP_THICKNESS)));
    }

    private ArmorWristMount(float x, float y, float z, float halfWidth, float halfDepth, float caseDepth,
                            float[] botInDist, float[] topInDist) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.halfWidth = halfWidth;
        this.halfDepth = halfDepth;
        this.caseDepth = caseDepth;
        this.botInDist = botInDist;
        this.topInDist = topInDist;

        float[] botOutDist = new float[SIDES];
        float[] topOutDist = new float[SIDES];
        for (int k = 0; k < SIDES; k++) {
            botOutDist[k] = botInDist[k] + STRAP_THICKNESS;
            topOutDist[k] = topInDist[k] + STRAP_THICKNESS;
        }
        this.strapFrontMin = Math.min(botOutDist[FRONT_DIR], topOutDist[FRONT_DIR]);
        this.strapFrontMax = Math.max(botOutDist[FRONT_DIR], topOutDist[FRONT_DIR]);

        this.botInX = new float[SIDES];
        this.botInZ = new float[SIDES];
        this.topInX = new float[SIDES];
        this.topInZ = new float[SIDES];
        this.botOutX = new float[SIDES];
        this.botOutZ = new float[SIDES];
        this.topOutX = new float[SIDES];
        this.topOutZ = new float[SIDES];
        computeRingVertices(botInDist, botInX, botInZ);
        computeRingVertices(topInDist, topInX, topInZ);
        computeRingVertices(botOutDist, botOutX, botOutZ);
        computeRingVertices(topOutDist, topOutX, topOutZ);
    }

    public float x() { return x; }
    public float y() { return y; }
    public float z() { return z; }
    public float halfWidth() { return halfWidth; }
    public float halfDepth() { return halfDepth; }
    /** Distance from mount Z to the watch-case front reference plane (-Z). */
    public float caseDepth() { return caseDepth; }
    /** Minimum outer distance of the front (-Z) strap face across its taper. */
    public float strapFrontMin() { return strapFrontMin; }
    /** Maximum outer distance of the front (-Z) strap face across its taper. */
    public float strapFrontMax() { return strapFrontMax; }

    public static float dirX(int side) { return DIR_X[side]; }
    public static float dirZ(int side) { return DIR_Z[side]; }

    public float botInX(int vertex) { return botInX[vertex]; }
    public float botInZ(int vertex) { return botInZ[vertex]; }
    public float topInX(int vertex) { return topInX[vertex]; }
    public float topInZ(int vertex) { return topInZ[vertex]; }
    public float botOutX(int vertex) { return botOutX[vertex]; }
    public float botOutZ(int vertex) { return botOutZ[vertex]; }
    public float topOutX(int vertex) { return topOutX[vertex]; }
    public float topOutZ(int vertex) { return topOutZ[vertex]; }

    /**
     * Signed clearance from a player-space point inside the strap Y-band to the inner strap wall.
     * Positive values mean the point is strictly inside the hollow strap opening.
     */
    public float innerClearance(float px, float py, float pz) {
        float t = Math.max(0F, Math.min(1F, (py - (y + STRAP_BOTTOM)) / (STRAP_TOP - STRAP_BOTTOM)));
        float dx = px - x;
        float dz = pz - z;
        float minGap = Float.POSITIVE_INFINITY;
        for (int k = 0; k < SIDES; k++) {
            float limit = botInDist[k] + (topInDist[k] - botInDist[k]) * t;
            float proj = dx * DIR_X[k] + dz * DIR_Z[k];
            minGap = Math.min(minGap, limit - proj);
        }
        return minGap;
    }

    /** Approximate area of the outer strap ring mid-section (for geometry/regression verification). */
    public float outerMidArea() {
        float botArea = polygonArea(botOutX, botOutZ);
        float topArea = polygonArea(topOutX, topOutZ);
        return (botArea + topArea) * .5F;
    }

    /**
     * Fits a contoured tapered strap around the sleeve cross-section at the strap band,
     * while clearing the full watch case footprint independently so wide lower bracers
     * do not inflate the strap or drag the watch off-center.
     */
    public static ArmorWristMount fit(float[] triangles) {
        if (triangles.length % 9 != 0) throw new IllegalArgumentException("Expected armor triangles");
        for (float value : triangles) if (!Float.isFinite(value)) throw new IllegalArgumentException("Non-finite armor vertex");

        float strapLow = WRIST_Y + STRAP_BOTTOM;
        float strapHigh = WRIST_Y + STRAP_TOP;
        List<float[]> strapPoints = new ArrayList<>();
        float minX = Float.POSITIVE_INFINITY, maxX = Float.NEGATIVE_INFINITY;
        float minZ = Float.POSITIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;

        float[][] polyA = new float[8][3];
        float[][] polyB = new float[8][3];
        for (int triangle = 0; triangle < triangles.length; triangle += 9) {
            int count = clipTriangleY(triangles, triangle, strapLow, strapHigh, polyA, polyB);
            for (int i = 0; i < count; i++) {
                float px = polyA[i][0], py = polyA[i][1], pz = polyA[i][2];
                strapPoints.add(new float[]{px, py, pz});
                if (px < minX) minX = px;
                if (px > maxX) maxX = px;
                if (pz < minZ) minZ = pz;
                if (pz > maxZ) maxZ = pz;
            }
        }
        if (!(maxX > minX && maxZ > minZ)) return null;

        float cx = (minX + maxX) * .5F;
        float cz = (minZ + maxZ) * .5F;
        float strapSpan = strapHigh - strapLow;

        float[] botRaw = new float[SIDES];
        float[] topRaw = new float[SIDES];
        float[] sampleT = new float[strapPoints.size()];
        float[] sampleP = new float[strapPoints.size()];
        for (int i = 0; i < strapPoints.size(); i++) {
            sampleT[i] = (strapPoints.get(i)[1] - strapLow) / strapSpan;
        }
        for (int k = 0; k < SIDES; k++) {
            float nx = DIR_X[k], nz = DIR_Z[k];
            for (int i = 0; i < strapPoints.size(); i++) {
                float[] pt = strapPoints.get(i);
                sampleP[i] = (pt[0] - cx) * nx + (pt[2] - cz) * nz;
            }
            fitLinearEnvelope(sampleT, sampleP, strapPoints.size(), k, botRaw, topRaw);
        }

        // Non-shrinking convex relaxation guarantees both a valid convex ring and zero sleeve clipping.
        enforceConvexNonShrinking(botRaw);
        enforceConvexNonShrinking(topRaw);

        float[] botIn = new float[SIDES];
        float[] topIn = new float[SIDES];
        for (int k = 0; k < SIDES; k++) {
            botIn[k] = Math.max(.01F, botRaw[k] + CLEARANCE);
            topIn[k] = Math.max(.01F, topRaw[k] + CLEARANCE);
        }

        // Clear the full watch case footprint (including the lower pH/effects readout) on the -Z face.
        float caseLow = WRIST_Y + CASE_BOTTOM;
        float caseHigh = WRIST_Y + CASE_TOP;
        float caseMinX = cx + CASE_LEFT;
        float caseMaxX = cx + CASE_RIGHT;
        float sleeveCaseMinZ = Float.POSITIVE_INFINITY;
        for (int triangle = 0; triangle < triangles.length; triangle += 9) {
            int count = clipTriangleY(triangles, triangle, caseLow, caseHigh, polyA, polyB);
            if (count == 0) continue;
            count = clipPolyAxis(polyA, count, 0, caseMinX, true, polyB);
            if (count == 0) continue;
            count = clipPolyAxis(polyB, count, 0, caseMaxX, false, polyA);
            for (int i = 0; i < count; i++) {
                if (polyA[i][2] < sleeveCaseMinZ) sleeveCaseMinZ = polyA[i][2];
            }
        }

        float strapFrontMax = Math.max(botIn[FRONT_DIR], topIn[FRONT_DIR]) + STRAP_THICKNESS;
        float neededCaseDepth = strapFrontMax;
        if (Float.isFinite(sleeveCaseMinZ)) {
            // Back of the case box sits at -caseDepth + .008F * CASE_SCALE in mount space.
            float caseBackOffset = .008F * WatchMount.CASE_SCALE;
            float minClearDepth = (cz - sleeveCaseMinZ) + CLEARANCE + caseBackOffset + .002F;
            if (minClearDepth > neededCaseDepth) neededCaseDepth = minClearDepth;
        }

        float padding = CLEARANCE + STRAP_THICKNESS;
        float halfWidth = (maxX - minX) * .5F + padding;
        float halfDepth = Math.max((maxZ - minZ) * .5F + padding, neededCaseDepth);
        return new ArmorWristMount(cx, WRIST_Y, cz, halfWidth, halfDepth, neededCaseDepth, botIn, topIn);
    }

    private static void fitLinearEnvelope(float[] t, float[] p, int count, int side,
                                          float[] outBot, float[] outTop) {
        float lo = -MAX_TAPER_SLOPE, hi = MAX_TAPER_SLOPE;
        for (int iter = 0; iter < 32; iter++) {
            float m1 = lo + (hi - lo) / 3F;
            float m2 = hi - (hi - lo) / 3F;
            if (maxOffset(t, p, count, m1) < maxOffset(t, p, count, m2)) {
                hi = m2;
            } else {
                lo = m1;
            }
        }
        float slope = (lo + hi) * .5F;
        float mid = maxOffset(t, p, count, slope);
        outBot[side] = mid - slope * .5F;
        outTop[side] = mid + slope * .5F;
    }

    private static float maxOffset(float[] t, float[] p, int count, float slope) {
        float best = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < count; i++) {
            float value = p[i] - slope * (t[i] - .5F);
            if (value > best) best = value;
        }
        return best;
    }

    private static void enforceConvexNonShrinking(float[] d) {
        for (int pass = 0; pass < SIDES * 6; pass++) {
            boolean changed = false;
            for (int k = 0; k < SIDES; k++) {
                int prev = (k + SIDES - 1) % SIDES;
                int next = (k + 1) % SIDES;
                float deficit = d[k] * TWO_COS_STEP - (d[prev] + d[next]);
                if (deficit > 1.0E-6F) {
                    float bump = deficit * .5F + 1.0E-6F;
                    d[prev] += bump;
                    d[next] += bump;
                    changed = true;
                }
            }
            if (!changed) break;
        }
    }

    private static float[] boxSupports(float innerHalfWidth, float innerHalfDepth) {
        float[] d = new float[SIDES];
        for (int k = 0; k < SIDES; k++) {
            d[k] = Math.abs(DIR_X[k]) * innerHalfWidth + Math.abs(DIR_Z[k]) * innerHalfDepth;
        }
        return d;
    }

    private static void computeRingVertices(float[] d, float[] outX, float[] outZ) {
        for (int k = 0; k < SIDES; k++) {
            int next = (k + 1) % SIDES;
            float n0x = DIR_X[k], n0z = DIR_Z[k];
            float n1x = DIR_X[next], n1z = DIR_Z[next];
            float det = n0x * n1z - n0z * n1x;
            outX[k] = (d[k] * n1z - n0z * d[next]) / det;
            outZ[k] = (n0x * d[next] - d[k] * n1x) / det;
        }
    }

    private static float polygonArea(float[] xs, float[] zs) {
        float sum = 0F;
        for (int i = 0; i < SIDES; i++) {
            int j = (i + 1) % SIDES;
            sum += xs[i] * zs[j] - xs[j] * zs[i];
        }
        return Math.abs(sum) * .5F;
    }

    private static int clipTriangleY(float[] triangles, int offset, float yLow, float yHigh,
                                     float[][] out, float[][] scratch) {
        for (int c = 0; c < 3; c++) {
            out[c][0] = triangles[offset + c * 3];
            out[c][1] = triangles[offset + c * 3 + 1];
            out[c][2] = triangles[offset + c * 3 + 2];
        }
        int count = clipPolyAxis(out, 3, 1, yLow, true, scratch);
        if (count == 0) return 0;
        return clipPolyAxis(scratch, count, 1, yHigh, false, out);
    }

    private static int clipPolyAxis(float[][] in, int count, int axis, float plane, boolean keepGe, float[][] out) {
        int outCount = 0;
        for (int i = 0; i < count; i++) {
            float[] a = in[i];
            float[] b = in[(i + 1) % count];
            float da = keepGe ? a[axis] - plane : plane - a[axis];
            float db = keepGe ? b[axis] - plane : plane - b[axis];
            if (da >= -1.0E-6F) {
                out[outCount][0] = a[0];
                out[outCount][1] = a[1];
                out[outCount][2] = a[2];
                outCount++;
            }
            if ((da < -1.0E-6F && db > 1.0E-6F) || (da > 1.0E-6F && db < -1.0E-6F)) {
                float t = (plane - a[axis]) / (b[axis] - a[axis]);
                out[outCount][0] = a[0] + (b[0] - a[0]) * t;
                out[outCount][1] = a[1] + (b[1] - a[1]) * t;
                out[outCount][2] = a[2] + (b[2] - a[2]) * t;
                outCount++;
            }
        }
        return outCount;
    }
}
