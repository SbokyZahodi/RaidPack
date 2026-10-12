package com.example.examplemod.client.vegetation;

/** Shared reference math for palette, transitions and analytic pixel coverage. No game/GL dependencies. */
public final class GrassAppearance {
    public static final float FADE_SECONDS = 0.75f;
    private GrassAppearance() { }
    public static float smooth(float start, float end, float value) {
        float t = Math.max(0, Math.min(1, (value - start) / (end - start)));
        return t * t * (3 - 2 * t);
    }
    public static float arrival(float age) { return smooth(0, FADE_SECONDS, age); }
    public static int detail(double squaredDistance, int previous) {
        if (previous == 0 && squaredDistance < 22 * 22) return 0;
        if (previous == 1 && squaredDistance > 18 * 18 && squaredDistance < 42 * 42) return 1;
        if (previous == 2 && squaredDistance > 38 * 38) return 2;
        return squaredDistance < 20 * 20 ? 0 : squaredDistance < 40 * 40 ? 1 : 2;
    }
    public static float coverage(float halfWidthPixels, float edgeDistancePixels) {
        return Math.min(Math.max(0, Math.min(1, halfWidthPixels + 0.5f - Math.abs(edgeDistancePixels))), 2 * halfWidthPixels);
    }
    public static int tint(int textureRgb, int biomeRgb) {
        int r = (textureRgb >> 16 & 255) * (biomeRgb >> 16 & 255) / 255;
        int g = (textureRgb >> 8 & 255) * (biomeRgb >> 8 & 255) / 255;
        int b = (textureRgb & 255) * (biomeRgb & 255) / 255;
        return r << 16 | g << 8 | b;
    }
}
