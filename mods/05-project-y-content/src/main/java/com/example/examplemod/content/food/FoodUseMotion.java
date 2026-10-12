package com.example.examplemod.content.food;

/** Deterministic, tick-based choreography shared by both camera views. */
public final class FoodUseMotion {
    private FoodUseMotion() { }

    public static float smooth(float value) {
        float t = Math.max(0, Math.min(1, value));
        return t * t * (3 - 2 * t);
    }

    public static float window(float t, float start, float peak, float hold, float end) {
        return smooth((t - start) / (peak - start)) * (1 - smooth((t - hold) / (end - hold)));
    }

    public static float mouth(float t) {
        return window(t, .30F, .42F, .48F, .58F)
                + window(t, .60F, .70F, .76F, .86F);
    }

    public static float opening(float t) { return smooth((t - .14F) / .16F); }
    public static float finish(float t) { return smooth((t - .88F) / .12F); }

    public static int bites(float t) {
        return t >= .76F ? 2 : t >= .48F ? 1 : 0;
    }
}
