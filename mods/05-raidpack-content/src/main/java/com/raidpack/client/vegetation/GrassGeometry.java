package com.raidpack.client.vegetation;

/** Pure geometry shared by the animated renderer and distant chunk models. No game/GL dependencies. */
public final class GrassGeometry {
    private GrassGeometry() { }

    @FunctionalInterface
    public interface Sink {
        void vertex(float x, float y, float z, float t, float height,
                    float nx, float ny, float nz, float shade, float dryness);
    }

    @FunctionalInterface
    public interface DetailedSink {
        void vertex(float x, float y, float z, float t, float height,
                    float nx, float ny, float nz, float shade, float dryness, float halfWidth, int side);
    }

    public static void bladeDetailed(DetailedSink sink, long seed, float x, float y, float z, float height, int segments) {
        detailedClipped(sink, seed, x, y, z, height, segments, -Float.MAX_VALUE, Float.MAX_VALUE);
    }

    /** A curved, tapered leaf; each quad is a small part of one blade, never an image of a clump. */
    public static void blade(Sink sink, long seed, float x, float y, float z,
                             float height, int segments) {
        bladeClipped(sink, seed, x, y, z, height, segments, -Float.MAX_VALUE, Float.MAX_VALUE);
    }

    public static void bladeClipped(Sink sink, long seed, float x, float y, float z,
                                    float height, int segments, float minY, float maxY) {
        detailedClipped((px, py, pz, t, h, nx, ny, nz, shade, dry, halfWidth, side) ->
                sink.vertex(px, py, pz, t, h, nx, ny, nz, shade, dry), seed, x, y, z, height, segments, minY, maxY);
    }

    private static void detailedClipped(DetailedSink sink, long seed, float x, float y, float z,
                                        float height, int segments, float minY, float maxY) {
        float angle = random(seed, 1) * (float) (Math.PI * 2);
        float sx = (float) Math.cos(angle), sz = (float) Math.sin(angle);
        float bendAngle = random(seed, 2) * (float) (Math.PI * 2);
        float lean = height * (0.10f + random(seed, 3) * 0.36f);
        float bx = (float) Math.cos(bendAngle) * lean, bz = (float) Math.sin(bendAngle) * lean;
        float width = 0.012f + random(seed, 4) * 0.017f;
        float dry = random(seed, 5) > 0.87f ? 0.7f : random(seed, 6) * 0.16f;
        for (int segment = 0; segment < segments; segment++) {
            float t0 = (float) segment / segments, t1 = (float) (segment + 1) / segments;
            t0 = Math.max(t0, (minY - y) / height);
            t1 = Math.min(t1, (maxY - y) / height);
            if (t1 <= t0) continue;
            edge(sink, x, y, z, height, width, bx, bz, sx, sz, t0, -1, dry);
            edge(sink, x, y, z, height, width, bx, bz, sx, sz, t1, 1, dry);
        }
    }

    /** Both sides share taper and normal math; keep the original vertex/winding order. */
    private static void edge(DetailedSink sink, float x, float y, float z, float height, float width,
                             float bx, float bz, float sx, float sz, float t, int firstSide, float dry) {
        float halfWidth = width * (float) Math.pow(1 - t, 0.7) * 0.5f;
        float ny = -(sz * bx - sx * bz) * 2 * t / height;
        float inv = 1 / (float) Math.sqrt(1 + ny * ny);
        float centerX = x + bx * t * t, centerY = y + height * t, centerZ = z + bz * t * t;
        float nx = sz * inv, normalY = ny * inv, nz = -sx * inv, shade = 0.92f + t * 0.14f;
        sink.vertex(centerX + sx * halfWidth * firstSide, centerY, centerZ + sz * halfWidth * firstSide,
                t, height, nx, normalY, nz, shade, dry, halfWidth, firstSide);
        int side = -firstSide;
        sink.vertex(centerX + sx * halfWidth * side, centerY, centerZ + sz * halfWidth * side,
                t, height, nx, normalY, nz, shade, dry, halfWidth, side);
    }

    /** Stable random placement has no regular sub-grid and keeps the same blades at every LOD. */
    public static float random(long seed, int channel) {
        long n = seed + channel * 0x9e3779b97f4a7c15L;
        n = (n ^ (n >>> 30)) * 0xbf58476d1ce4e5b9L;
        n = (n ^ (n >>> 27)) * 0x94d049bb133111ebL;
        n ^= n >>> 31;
        return (n >>> 40) / 16777216.0f;
    }

    public static long seed(int x, int y, int z) {
        return x * 0x632be59bd9b4e019L ^ y * 0x9e3779b97f4a7c15L ^ z * 0x85157af5d66d123bL;
    }

    public static float height(long seed, int kind) {
        return switch (kind) {
            case 2 -> 1.10f + random(seed, 9) * 0.70f;
            case 1 -> 0.65f + random(seed, 9) * 0.33f;
            default -> 0.40f + random(seed, 9) * 0.45f;
        };
    }

    /** Patch-modulated height: low/sparse turf around bare ground, fuller dry tufts in warm islands. */
    public static float height(long seed, int kind, float cover, float dry) {
        float r = random(seed, 9);
        return switch (kind) {
            case 2 -> 1.05f + r * 0.65f;
            case 1 -> 0.55f + r * 0.35f;
            default -> {
                float base = 0.14f + 0.22f * GrassPatch.smoothstep(0.18f, 0.72f, cover) + 0.14f * dry;
                float span = 0.14f + 0.18f * Math.max(cover, dry);
                yield base + r * span;
            }
        };
    }

    /** Shift every vertex Y of a 4-vertex BakedQuad vertex buffer by dy (used to seat plants on sloped FramedBlocks). */
    public static int[] shiftQuadVerticesY(int[] sourceVertices, float dy) {
        int[] v = sourceVertices.clone();
        int stride = v.length / 4;
        for (int i = 0; i < 4; i++) {
            int yIndex = i * stride + 1;
            v[yIndex] = Float.floatToRawIntBits(Float.intBitsToFloat(v[yIndex]) + dy);
        }
        return v;
    }

    /** CPU reference for the GLSL wind, used only by non-game verification. */
    public static double wind(double x, double z, double seconds, double t, double height, double rain) {
        double gust = 0.55 + 0.45 * Math.sin(seconds * 0.73 - x * 0.13 - z * 0.07);
        double flow = Math.sin(seconds * 1.7 - x * 0.24 - z * 0.12)
                + 0.28 * Math.sin(seconds * 4.1 + x * 0.8 - z * 0.6);
        return t * t * height * (0.09 + 0.13 * gust + rain * 0.1) * flow;
    }
}
