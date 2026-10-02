package com.example.examplemod.compat.tacz;

/** Geometry used to fit the visible gun silhouette into GUI slots. */
public final class GunIconGeometry {
    private GunIconGeometry() {
    }

    public static boolean hasProjectedArea(float[] quad) {
        for (float coordinate : quad) {
            if (!Float.isFinite(coordinate)) {
                return false;
            }
        }
        // Match the two triangles of a rendered quad. Missing TaCZ faces are
        // four identical vertices at an arbitrary bone origin; edge-on faces
        // likewise contribute no pixels to the GUI silhouette.
        return triangleArea(quad, 3, 6) > 1.0e-12
                || triangleArea(quad, 6, 9) > 1.0e-12;
    }

    private static double triangleArea(float[] quad, int b, int c) {
        return Math.abs(((double) quad[b] - quad[0]) * ((double) quad[c + 1] - quad[1])
                - ((double) quad[b + 1] - quad[1]) * ((double) quad[c] - quad[0]));
    }
}
