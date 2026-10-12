package com.example.examplemod.client.vegetation;

/** Small, immutable canopy shells, baked once rather than rebuilt every frame. */
public final class FoliageGeometry {
    public static final int VARIANTS = 4;
    public static final int QUADS_PER_FACE = 6;
    // Minecraft Direction order: down, up, north, south, west, east.
    private static final float[][] NORMALS = {{0,-1,0}, {0,1,0}, {0,0,-1}, {0,0,1}, {-1,0,0}, {1,0,0}};

    public interface Sink {
        void vertex(float x, float y, float z, float u, float v, float nx, float ny, float nz, float shade);
    }

    private FoliageGeometry() { }

    public static void face(Sink sink, int face, int variant, boolean conifer) {
        float[] n = NORMALS[face];
        float[] a = Math.abs(n[1]) > 0.5f ? new float[]{1,0,0} : new float[]{n[2],0,-n[0]};
        float[] b = cross(n, a);
        long seed = GrassGeometry.seed(variant, face, conifer ? 71 : 39);
        // A broad irregular spray replaces the square cube surface. Two tilted
        // smaller sprays give it thickness and a silhouette from grazing angles.
        for (int card = 0; card < 3; card++) {
            float angle = (GrassGeometry.random(seed, card * 7) - 0.5f) * 1.2f;
            float c = (float) Math.cos(angle), s = (float) Math.sin(angle);
            float[] u = combine(a, c, b, s);
            float[] v = combine(a, -s, b, c);
            float offsetU = card == 0 ? 0 : (card == 1 ? -0.24f : 0.24f);
            float offsetV = card == 0 ? 0 : (GrassGeometry.random(seed, card * 7 + 1) - 0.5f) * 0.34f;
            float depth = card == 0 ? 0.39f : 0.47f;
            float width = card == 0 ? 1.20f : 0.66f;
            float height = card == 0 ? 1.16f : (conifer ? 0.78f : 0.68f);
            // Keep both tangents orthogonal, tilting only around the U axis.
            float tilt = card == 0 ? 0.08f : (card == 1 ? -0.72f : 0.72f);
            v = combine(v, (float) Math.cos(tilt), n, (float) Math.sin(tilt));
            float[] normal = cross(u, v);
            float[] center = {0.5f + n[0] * depth + a[0] * offsetU + b[0] * offsetV,
                    0.5f + n[1] * depth + a[1] * offsetU + b[1] * offsetV,
                    0.5f + n[2] * depth + a[2] * offsetU + b[2] * offsetV};
            float shade = 0.94f + GrassGeometry.random(seed, card * 7 + 2) * 0.06f;
            quad(sink, center, u, v, normal, width, height, shade, false);
            quad(sink, center, u, v, normal, width, height, shade, true);
        }
    }

    private static void quad(Sink sink, float[] p, float[] u, float[] v, float[] n,
                             float width, float height, float shade, boolean back) {
        float[][] corners = {{-1,-1}, {1,-1}, {1,1}, {-1,1}};
        for (int i = 0; i < 4; i++) {
            float[] corner = corners[back ? 3 - i : i];
            float du = corner[0] * width * 0.5f, dv = corner[1] * height * 0.5f;
            float sign = back ? -1 : 1;
            sink.vertex(p[0] + u[0] * du + v[0] * dv, p[1] + u[1] * du + v[1] * dv,
                    p[2] + u[2] * du + v[2] * dv, (corner[0] + 1) * 0.5f,
                    (1 - corner[1]) * 0.5f, n[0] * sign, n[1] * sign, n[2] * sign, shade);
        }
    }

    private static float[] combine(float[] a, float sa, float[] b, float sb) {
        return new float[]{a[0]*sa+b[0]*sb, a[1]*sa+b[1]*sb, a[2]*sa+b[2]*sb};
    }

    private static float[] cross(float[] a, float[] b) {
        return new float[]{a[1]*b[2]-a[2]*b[1], a[2]*b[0]-a[0]*b[2], a[0]*b[1]-a[1]*b[0]};
    }
}
