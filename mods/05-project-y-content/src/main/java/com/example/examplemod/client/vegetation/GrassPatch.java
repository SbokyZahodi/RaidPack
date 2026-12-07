package com.example.examplemod.client.vegetation;

/**
 * Deterministic world-space patch fields shared between CPU blade placement and GPU color variation.
 * Breaks uniform block-wide grass carpets into sparse mossy openings, low olive turf and taller dry tufts.
 */
public final class GrassPatch {
    private GrassPatch() { }

    /** Exact 24-bit integer polynomial hash matching {@code grass_wind.vsh}. */
    static float hash2(float ix, float iz) {
        float qx = floorMod(ix, 289.0f);
        float qz = floorMod(iz, 289.0f);
        float h = floorMod((qx * 34.0f + 1.0f) * qx + qz, 289.0f);
        h = floorMod((h * 34.0f + 1.0f) * h, 289.0f);
        return h * (1.0f / 289.0f);
    }

    static float valueNoise(float x, float z) {
        float ix = (float) Math.floor(x), iz = (float) Math.floor(z);
        float fx = x - ix, fz = z - iz;
        float ux = fx * fx * (3.0f - 2.0f * fx);
        float uz = fz * fz * (3.0f - 2.0f * fz);
        float a = hash2(ix, iz);
        float b = hash2(ix + 1.0f, iz);
        float c = hash2(ix, iz + 1.0f);
        float d = hash2(ix + 1.0f, iz + 1.0f);
        return (a + (b - a) * ux) + ((c + (d - c) * ux) - (a + (b - a) * ux)) * uz;
    }

    /** Continuous turf density/height field in [0, 1], combining meadow clearings and micro-tufts. */
    public static float cover(float wx, float wz) {
        float macro = valueNoise(wx * 0.13f + 11.3f, wz * 0.13f - 7.1f);
        float tuft = valueNoise(wx * 0.48f - 3.7f, wz * 0.48f + 19.4f);
        return 0.65f * macro + 0.35f * tuft;
    }

    /** Continuous dry-straw island field in [0, 1], matching {@code grass_wind.vsh}. */
    public static float dryness(float wx, float wz) {
        float macro = valueNoise(wx * 0.11f - 23.5f, wz * 0.11f + 41.2f);
        float tuft = valueNoise(wx * 0.37f + 5.9f, wz * 0.37f - 13.8f);
        return smoothstep(0.46f, 0.72f, 0.68f * macro + 0.32f * tuft);
    }

    /**
     * Decides whether a candidate blade should spawn at (wx, wz).
     * Explicitly placed grass/tall-grass plants ({@code kind > 0}) are always kept; open turf is thinned
     * in worn/sparse spots so ground texture and natural tufts read clearly. Independent of LOD.
     */
    public static boolean keep(float wx, float wz, long seed, int kind) {
        if (kind > 0) return true;
        float c = cover(wx, wz);
        float d = dryness(wx, wz);
        float chance = smoothstep(0.16f, 0.68f, c + 0.14f * d) * 0.88f + 0.08f;
        return GrassGeometry.random(seed, 10) < chance;
    }

    static float smoothstep(float edge0, float edge1, float value) {
        float t = Math.max(0.0f, Math.min(1.0f, (value - edge0) / (edge1 - edge0)));
        return t * t * (3.0f - 2.0f * t);
    }

    private static float floorMod(float a, float b) {
        return a - b * (float) Math.floor(a / b);
    }
}
