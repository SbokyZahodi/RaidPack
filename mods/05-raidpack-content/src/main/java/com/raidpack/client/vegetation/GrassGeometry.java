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

    /** Continuous wind-phase speed multiplier: calm 1.0x, rain ~1.5x, blowout strike ~1.95x. */
    public static double windSpeed(double rain, double blowout) {
        double rainStrength = Math.max(0.0, Math.min(1.0, rain / 0.85));
        double blowoutStrength = Math.max(0.0, Math.min(1.0, blowout));
        double storm = Math.max(rainStrength * 0.75, blowoutStrength);
        return 1.0 + 0.70 * storm + 0.25 * blowoutStrength * blowoutStrength;
    }

    /** CPU reference for the GLSL wind displacement (dx, dy, dz), used only by non-game verification. */
    public static double[] windOffset(double x, double z, double windTime, double t, double height,
                                      double rain, double blowout) {
        double windDirX = 0.87, windDirZ = 0.49;
        double crossDirX = -0.49, crossDirZ = 0.87;
        double along = x * windDirX + z * windDirZ;
        double across = x * crossDirX + z * crossDirZ;

        double rainStrength = Math.max(0.0, Math.min(1.0, rain / 0.85));
        double blowoutStrength = Math.max(0.0, Math.min(1.0, blowout));
        double storm = Math.max(rainStrength * 0.75, blowoutStrength);
        double squall = Math.max(rainStrength * 0.88, blowoutStrength);

        double calmGust = 0.55 + 0.45 * Math.sin(windTime * 0.73 - x * 0.13 - z * 0.07);
        double calmFlow = Math.sin(windTime * 1.7 - x * 0.24 - z * 0.12)
                + 0.28 * Math.sin(windTime * 4.1 + x * 0.8 - z * 0.6);
        double calmAngle = (0.09 + 0.13 * calmGust) * calmFlow;

        double frontA = 0.5 + 0.5 * Math.sin(windTime * 1.15 - along * 0.22 + across * 0.06);
        double frontB = 0.5 + 0.5 * Math.sin(windTime * 0.68 - along * 0.14 - across * 0.11 + 1.7);
        double gustWave = 0.60 * frontA + 0.40 * frontB;
        double gustSurge = gustWave * gustWave;

        double ripple = Math.sin(windTime * 2.5 - along * 0.55 + across * 0.18);
        double whip = Math.sin(windTime * 4.8 - along * 1.15 + across * 0.95)
                + 0.42 * Math.sin(windTime * 7.1 + x * 1.7 - z * 1.3);

        double clumpFlex = 0.88 + 0.24 * grassNoise(x * 0.55 + 11.3, z * 0.55 - 7.4);
        double stormAlong = (0.34 * storm + 0.24 * blowoutStrength
                + (0.81 * squall + 0.35 * blowoutStrength) * gustSurge
                + (0.24 * storm + 0.22 * squall * gustSurge) * ripple
                + (0.09 * storm + 0.18 * squall * gustSurge) * whip) * clumpFlex;

        double crossWave = Math.sin(windTime * 2.15 - along * 0.34 + across * 0.48)
                + 0.45 * Math.sin(windTime * 4.6 + x * 1.2 + z * 0.85);
        double stormCross = (0.14 * storm + 0.26 * (squall * 0.75 + blowoutStrength * 0.45) * (0.35 + 0.65 * gustSurge))
                * crossWave * clumpFlex;

        double thetaAlong = calmAngle * (1.0 - 0.35 * storm) + stormAlong;
        double thetaX = windDirX * thetaAlong + crossDirX * stormCross;
        double thetaZ = windDirZ * thetaAlong + crossDirZ * stormCross;
        double angleMag = Math.hypot(thetaX, thetaZ);
        double clampedAngle = angleMag / Math.sqrt(1.0 + (angleMag / 1.32) * (angleMag / 1.32));
        double bendDirX = angleMag > 0.0001 ? thetaX / angleMag : 0.0;
        double bendDirZ = angleMag > 0.0001 ? thetaZ / angleMag : 0.0;
        double localAngle = clampedAngle * t;

        double horiz = height * t * Math.sin(localAngle);
        double drop = height * t * (1.0 - Math.cos(localAngle));
        return new double[]{bendDirX * horiz, -drop, bendDirZ * horiz};
    }

    /** Signed along-wind horizontal displacement for compatibility checks. */
    public static double wind(double x, double z, double seconds, double t, double height, double rain) {
        double[] offset = windOffset(x, z, seconds, t, height, rain, 0.0);
        return offset[0] * 0.87 + offset[2] * 0.49;
    }

    private static double grassHash2(double px, double pz) {
        double qx = mod(px, 289.0);
        double qz = mod(pz, 289.0);
        double h = mod((qx * 34.0 + 1.0) * qx + qz, 289.0);
        h = mod((h * 34.0 + 1.0) * h, 289.0);
        return h * (1.0 / 289.0);
    }

    private static double grassNoise(double px, double pz) {
        double ix = Math.floor(px), iz = Math.floor(pz);
        double fx = px - ix, fz = pz - iz;
        double ux = fx * fx * (3.0 - 2.0 * fx);
        double uz = fz * fz * (3.0 - 2.0 * fz);
        double a = grassHash2(ix, iz);
        double b = grassHash2(ix + 1.0, iz);
        double c = grassHash2(ix, iz + 1.0);
        double d = grassHash2(ix + 1.0, iz + 1.0);
        double ab = a + (b - a) * ux;
        double cd = c + (d - c) * ux;
        return ab + (cd - ab) * uz;
    }

    private static double mod(double x, double y) {
        return x - y * Math.floor(x / y);
    }
}
