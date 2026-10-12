package com.example.examplemod.client;

/** Reusable render-thread scratch grid: each shared pool vertex is evaluated once per field. */
final class AnomalyLiquidSurface {
    private final float[] positions = new float[13 * 40 * 3];
    private final int[] colors = new int[13 * 40];
    private int steps;
    private int bands;

    void update(double time, float fade, int requestedSteps) {
        steps = Math.max(8, Math.min(40, requestedSteps));
        bands = AnomalyRenderBudget.liquidBands(steps);
        double t = time * Math.PI / 120;
        for (int band = 0; band <= bands; band++) {
            double r = band / (double) bands;
            for (int step = 0; step < steps; step++) {
                double a = step * Math.PI * 2 / steps;
                double edge = 0.87 + 0.04 * Math.sin(a * 5 + t) + 0.025 * Math.cos(a * 9 - t);
                double dome = (1 - r * r) * 0.055;
                double bubbles = 0.010 * Math.sin(a * 7 + r * 16 - t * 3.1)
                        * Math.sin(a * 3 - r * 9 + t * 2.2);
                double y = 0.012 + dome + bubbles + 0.008 * Math.sin(a * 3 + r * 12 - t * 2);
                double veins = 0.5 + 0.5 * Math.sin(a * 5 + Math.sin(r * 13 - t) * 2 + t);
                double cores = 0.5 + 0.5 * Math.sin(a * 3 - r * 10 + t * 1.4)
                        * Math.sin(a * 8 + r * 6 - t * 0.9);
                int alpha = clamp8((int) (fade * Math.min(1.0, (1.0 - r) * 5.0) * 235));
                int red = clamp8((int) (110 + 110 * veins - 55 * cores));
                int green = clamp8((int) (200 + 55 * veins - 40 * cores));
                int blue = clamp8((int) (22 + 30 * veins - 12 * cores));
                int index = band * steps + step;
                positions[index * 3] = (float) (Math.cos(a) * r * edge);
                positions[index * 3 + 1] = (float) y;
                positions[index * 3 + 2] = (float) (Math.sin(a) * r * edge);
                colors[index] = red << 24 | green << 16 | blue << 8 | alpha;
            }
        }
    }

    int steps() { return steps; }
    void drape(java.util.function.DoubleBinaryOperator offset) {
        for (int index = 0; index < (bands + 1) * steps; index++) {
            positions[index * 3 + 1] += (float) offset.applyAsDouble(x(index), z(index));
        }
    }
    int bands() { return bands; }
    int index(int band, int step) { return band * steps + step % steps; }
    float x(int index) { return positions[index * 3]; }
    float y(int index) { return positions[index * 3 + 1]; }
    float z(int index) { return positions[index * 3 + 2]; }
    int color(int index) { return colors[index]; }

    private static int clamp8(int value) { return Math.max(0, Math.min(255, value)); }
}
