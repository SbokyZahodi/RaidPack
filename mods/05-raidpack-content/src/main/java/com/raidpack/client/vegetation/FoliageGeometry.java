package com.raidpack.client.vegetation;

/**
 * Immutable volumetric canopy geometry, baked once on resource reload.
 * Combines wide overhanging sprays, drooping underside boughs, a shadowed
 * cross-core inside each visible leaf block, and per-variant color variation
 * so crowns break up voxel edges without per-frame CPU mesh rebuilds.
 */
public final class FoliageGeometry {
    public static final int VARIANTS = 8;
    public static final int SPRAY_COUNT = 3;
    public static final int QUADS_PER_FACE = 6;
    public static final int CORE_QUADS = 4;
    public static final float MAX_EXTENT = 0.78f;

    // Minecraft Direction order: down, up, north, south, west, east.
    private static final float[][] NORMALS = {
            {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}
    };

    // Subtle organic RGB variation per variant to break uniform monochrome canopies.
    private static final float[][] VARIANT_TINT = {
            {1.00f, 1.00f, 1.00f},
            {0.94f, 0.99f, 0.95f},
            {1.03f, 0.99f, 0.93f},
            {0.92f, 0.95f, 0.92f},
            {0.98f, 1.02f, 0.96f},
            {1.04f, 0.97f, 0.90f},
            {0.91f, 0.97f, 0.96f},
            {0.97f, 0.96f, 0.91f}
    };

    public interface Sink {
        void vertex(float x, float y, float z, float u, float v,
                    float nx, float ny, float nz,
                    float r, float g, float b, int sprayIndex);
    }

    private FoliageGeometry() { }

    /**
     * Emits a shadowed diagonal cross-core inside a visible leaf block so looking
     * up into thin canopies shows depth instead of hollow cube shells.
     */
    public static void core(Sink sink, int variant, boolean conifer, boolean topOccluded) {
        long seed = GrassGeometry.seed(variant, 97, conifer ? 131 : 83);
        float[] tint = VARIANT_TINT[Math.floorMod(variant, VARIANT_TINT.length)];
        float baseAngle = GrassGeometry.random(seed, 0) * (float) Math.PI;
        float occlusion = topOccluded ? 0.86f : 1.0f;

        for (int plane = 0; plane < 2; plane++) {
            float yaw = baseAngle + plane * (1.35f + GrassGeometry.random(seed, 10 + plane) * 0.42f);
            float cy = (float) Math.cos(yaw), sy = (float) Math.sin(yaw);
            float[] u = {cy, 0f, sy};
            float[] rawV = {0f, 1f, 0f};
            float[] rawN = {-sy, 0f, cy};
            float tilt = (GrassGeometry.random(seed, 20 + plane) - 0.5f) * 0.44f;
            float ct = (float) Math.cos(tilt), st = (float) Math.sin(tilt);
            float[] v = combine(rawV, ct, rawN, st);
            float[] normal = cross(u, v);

            float dx = (GrassGeometry.random(seed, 30 + plane) - 0.5f) * 0.12f;
            float dy = (GrassGeometry.random(seed, 35 + plane) - 0.5f) * 0.12f - (conifer ? 0.04f : 0.02f);
            float dz = (GrassGeometry.random(seed, 40 + plane) - 0.5f) * 0.12f;
            float[] center = {0.5f + dx, 0.5f + dy, 0.5f + dz};

            float width = (conifer ? 1.32f : 1.28f) + GrassGeometry.random(seed, 45 + plane) * 0.14f;
            float height = (conifer ? 1.24f : 1.22f) + GrassGeometry.random(seed, 50 + plane) * 0.14f;
            float shade = (0.55f + GrassGeometry.random(seed, 55 + plane) * 0.08f) * occlusion;
            int spray = plane == 0 ? 0 : 2;

            quad(sink, center, u, v, normal, width, height, shade, 0.05f, tint, spray, false);
            quad(sink, center, u, v, normal, width, height, shade, 0.05f, tint, spray, true);
        }
    }

    /**
     * Emits three double-sided sprays for one exposed face of a leaf block.
     * Side faces droop outward like natural boughs; underside faces hang at varied
     * angles to break flat canopy ceilings when viewed from below.
     */
    public static void face(Sink sink, int face, int variant, boolean conifer, boolean topOccluded) {
        float[] n = NORMALS[face];
        boolean isDown = face == 0;
        boolean isUp = face == 1;
        boolean isSide = face >= 2;
        float[] a = Math.abs(n[1]) > 0.5f ? new float[]{1, 0, 0} : new float[]{n[2], 0, -n[0]};
        float[] b = cross(n, a);
        long seed = GrassGeometry.seed(variant, face, conifer ? 71 : 39);
        float[] tint = VARIANT_TINT[Math.floorMod(variant, VARIANT_TINT.length)];

        float faceShadeBase = isDown ? 0.66f : (isUp ? 0.91f : 0.79f);
        float occlusion = topOccluded ? (isDown ? 0.88f : 0.85f) : 1.0f;

        for (int card = 0; card < 3; card++) {
            float angle;
            if (isSide) {
                // Keep side sprays roughly upright so natural droop tilts the bottom outward.
                angle = (GrassGeometry.random(seed, card * 11) - 0.5f) * (card == 0 ? 0.70f : 1.15f);
            } else {
                // Full 360-degree orientation on top and bottom breaks repeating grid axes.
                angle = GrassGeometry.random(seed, card * 11) * (float) (Math.PI * 2.0);
            }
            float c = (float) Math.cos(angle), s = (float) Math.sin(angle);
            float[] u = combine(a, c, b, s);
            float[] v = combine(a, -s, b, c);

            float offsetU;
            float offsetV;
            if (card == 0) {
                offsetU = (GrassGeometry.random(seed, 1) - 0.5f) * 0.20f;
                offsetV = (GrassGeometry.random(seed, 2) - 0.5f) * 0.18f;
            } else {
                float sideSign = card == 1 ? -1f : 1f;
                offsetU = sideSign * (0.22f + GrassGeometry.random(seed, card * 11 + 1) * 0.12f);
                offsetV = (GrassGeometry.random(seed, card * 11 + 2) - 0.5f) * 0.34f;
            }

            float depth = card == 0
                    ? (0.36f + GrassGeometry.random(seed, 3) * 0.09f)
                    : (0.42f + GrassGeometry.random(seed, card * 11 + 3) * 0.10f);

            float width;
            float height;
            if (card == 0) {
                width = (conifer ? 1.44f : 1.38f) + GrassGeometry.random(seed, 4) * 0.16f;
                height = (conifer ? 1.32f : 1.28f) + GrassGeometry.random(seed, 5) * 0.16f;
            } else {
                width = (conifer ? 0.96f : 0.94f) + GrassGeometry.random(seed, card * 11 + 4) * 0.18f;
                height = (conifer ? 0.98f : 0.92f) + GrassGeometry.random(seed, card * 11 + 5) * 0.18f;
            }

            float tilt;
            if (isSide) {
                // Negative tilt rotates top inward (-n) and bottom outward (+n) for a drooping bough profile.
                if (card == 0) {
                    tilt = -(conifer ? 0.28f : 0.20f) - GrassGeometry.random(seed, 6) * 0.18f;
                } else {
                    float dir = card == 1 ? -1f : 1f;
                    tilt = dir * (0.54f + GrassGeometry.random(seed, card * 11 + 6) * 0.26f) - (conifer ? 0.16f : 0.10f);
                }
            } else if (isDown) {
                // Hang underside boughs steeply downward instead of a flat horizontal lid.
                float dir = card == 2 ? -1f : 1f;
                tilt = dir * ((card == 0 ? 0.40f : 0.58f) + GrassGeometry.random(seed, card * 11 + 6) * 0.22f);
            } else {
                // Uneven crown top tufts.
                float dir = card == 1 ? -1f : 1f;
                tilt = dir * ((card == 0 ? 0.22f : 0.52f) + GrassGeometry.random(seed, card * 11 + 6) * 0.26f);
            }

            v = combine(v, (float) Math.cos(tilt), n, (float) Math.sin(tilt));
            float[] normal = cross(u, v);

            float droopY = 0f;
            if (isSide) {
                droopY = -(conifer ? 0.10f : 0.06f) - GrassGeometry.random(seed, card * 11 + 7) * (conifer ? 0.08f : 0.06f);
            } else if (isDown) {
                droopY = -0.04f - GrassGeometry.random(seed, card * 11 + 7) * 0.06f;
            }

            float[] center = {
                    0.5f + n[0] * depth + a[0] * offsetU + b[0] * offsetV,
                    0.5f + n[1] * depth + a[1] * offsetU + b[1] * offsetV + droopY,
                    0.5f + n[2] * depth + a[2] * offsetU + b[2] * offsetV
            };

            // Outer airy cards catch slightly more sky light than the inner backing card.
            float cardBoost = card == 0 ? 0.0f : 0.07f;
            float shade = (faceShadeBase + cardBoost + GrassGeometry.random(seed, card * 11 + 8) * 0.07f) * occlusion;
            float verticalGrad = isSide ? 0.06f : 0.03f;
            int sprayIndex = pickSpray(variant, face, card);

            quad(sink, center, u, v, normal, width, height, shade, verticalGrad, tint, sprayIndex, false);
            quad(sink, center, u, v, normal, width, height, shade, verticalGrad, tint, sprayIndex, true);
        }
    }

    private static int pickSpray(int variant, int face, int card) {
        if (card == 0) {
            // Alternate dense (0) and weathered/ragged (2) as the primary silhouette spray.
            return ((variant + face) & 1) == 0 ? 0 : 2;
        }
        // Favor airy (1) and weathered (2) on outer overhanging sprigs so edges stay feathery.
        return ((variant + face + card) % SPRAY_COUNT);
    }

    private static void quad(Sink sink, float[] p, float[] u, float[] v, float[] n,
                             float width, float height, float baseShade, float verticalGrad,
                             float[] tint, int sprayIndex, boolean back) {
        float[][] corners = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}};
        for (int i = 0; i < 4; i++) {
            float[] corner = corners[back ? 3 - i : i];
            float du = corner[0] * width * 0.5f;
            float dv = corner[1] * height * 0.5f;
            float sign = back ? -1f : 1f;
            float shade = clamp01(baseShade + corner[1] * verticalGrad);
            float r = clamp01(shade * tint[0]);
            float g = clamp01(shade * tint[1]);
            float b = clamp01(shade * tint[2]);
            sink.vertex(
                    p[0] + u[0] * du + v[0] * dv,
                    p[1] + u[1] * du + v[1] * dv,
                    p[2] + u[2] * du + v[2] * dv,
                    (corner[0] + 1f) * 0.5f,
                    (1f - corner[1]) * 0.5f,
                    n[0] * sign, n[1] * sign, n[2] * sign,
                    r, g, b, sprayIndex);
        }
    }

    private static float clamp01(float value) {
        return value < 0f ? 0f : (value > 1f ? 1f : value);
    }

    private static float[] combine(float[] a, float sa, float[] b, float sb) {
        return new float[]{a[0] * sa + b[0] * sb, a[1] * sa + b[1] * sb, a[2] * sa + b[2] * sb};
    }

    private static float[] cross(float[] a, float[] b) {
        return new float[]{
                a[1] * b[2] - a[2] * b[1],
                a[2] * b[0] - a[0] * b[2],
                a[0] * b[1] - a[1] * b[0]
        };
    }
}
