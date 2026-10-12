package com.example.examplemod.client;

/** Offline regression against the original boiling surface, including scratch-grid reuse and LOD. */
public final class AnomalyLiquidSurfaceTest {
    public static void main(String[] args) {
        AnomalyLiquidSurface grid = new AnomalyLiquidSurface();
        for (double time : new double[]{0, 57.25, 12345.5, 23999.9}) {
            grid.update(time, 0.75F, 40);
            for (int band = 0; band <= 12; band++) {
                for (int step = 0; step < 40; step++) {
                    double t = time * Math.PI / 120, a = step * Math.PI * 2 / 40, r = band / 12.0;
                    double edge = 0.87 + 0.04 * Math.sin(a * 5 + t) + 0.025 * Math.cos(a * 9 - t);
                    double y = 0.012 + (1 - r * r) * 0.055
                            + 0.010 * Math.sin(a * 7 + r * 16 - t * 3.1) * Math.sin(a * 3 - r * 9 + t * 2.2)
                            + 0.008 * Math.sin(a * 3 + r * 12 - t * 2);
                    double veins = 0.5 + 0.5 * Math.sin(a * 5 + Math.sin(r * 13 - t) * 2 + t);
                    double cores = 0.5 + 0.5 * Math.sin(a * 3 - r * 10 + t * 1.4) * Math.sin(a * 8 + r * 6 - t * 0.9);
                    int expected = clamp8((int) (110 + 110 * veins - 55 * cores)) << 24
                            | clamp8((int) (200 + 55 * veins - 40 * cores)) << 16
                            | clamp8((int) (22 + 30 * veins - 12 * cores)) << 8
                            | (int) (0.75F * Math.min(1, (1 - r) * 5) * 235);
                    int index = grid.index(band, step);
                    require(Math.abs(grid.x(index) - Math.cos(a) * r * edge) < 1e-6
                            && Math.abs(grid.y(index) - y) < 1e-6
                            && Math.abs(grid.z(index) - Math.sin(a) * r * edge) < 1e-6, "Near geometry changed");
                    require(grid.color(index) == expected, "Near palette/opacity changed");
                }
                require(grid.index(band, 40) == grid.index(band, 0), "Pool seam is not shared");
            }
        }
        grid.update(456, 1, 40);
        float[] undraped = new float[13 * 40];
        int[] palette = new int[13 * 40];
        for (int i = 0; i < undraped.length; i++) { undraped[i] = grid.y(i); palette[i] = grid.color(i); }
        grid.drape((x, z) -> x * .4 + z * .2 - .25);
        for (int i = 0; i < undraped.length; i++) {
            require(Math.abs(grid.y(i) - undraped[i] - (grid.x(i) * .4 + grid.z(i) * .2 - .25)) < 1e-6,
                    "Slope must deform every shared pool vertex");
            require(grid.color(i) == palette[i], "Terrain changed pool palette");
        }
        grid.update(456, 1, 40);
        for (int i = 0; i < undraped.length; i++) require(grid.y(i) == undraped[i], "Terrain offset accumulated between frames");
        int nearQuads = grid.steps() * grid.bands();
        grid.update(456, 1, AnomalyRenderBudget.surfaceSteps(70));
        require(grid.steps() * grid.bands() * 10 <= nearQuads, "Distant surface remains dense");
        require(AnomalyRenderBudget.volumeFade(32) == 1 && AnomalyRenderBudget.volumeFade(40) == 0.5F
                && AnomalyRenderBudget.volumeFade(48) == 0, "Volume fade is not continuous");
        for (int steps : new int[]{8, 16, 24, 40, 8, 40}) {
            grid.update(900, 0, steps);
            for (int band = 0; band <= grid.bands(); band++) {
                for (int step = 0; step < grid.steps(); step++) {
                    int index = grid.index(band, step);
                    require(Float.isFinite(grid.x(index)) && Float.isFinite(grid.y(index))
                            && Float.isFinite(grid.z(index)), "Invalid LOD coordinate");
                    require((grid.color(index) & 255) == 0, "Scratch reuse retained previous opacity");
                }
            }
        }
        System.out.println("Kissel surface: original near geometry, shared seam, distant LOD and scratch reuse passed.");
    }

    private static int clamp8(int value) { return Math.max(0, Math.min(255, value)); }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
