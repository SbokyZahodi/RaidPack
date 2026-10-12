package com.example.examplemod.client.vegetation;

/** Scan window and mesh origin, retained across small vertical camera movements. */
record GrassVerticalRange(int minY, int maxY) {
    static GrassVerticalRange select(double cameraY, GrassVerticalRange previous) {
        // One section of hysteresis on each side of the camera's original section.
        // The scan still extends at least 32 blocks above and below the camera.
        if (previous != null && cameraY >= previous.minY + 32 && cameraY < previous.maxY - 32) return previous;
        int base = Math.floorDiv((int) Math.floor(cameraY), 16) * 16;
        return new GrassVerticalRange(base - 48, base + 64);
    }

    boolean covers(int plantY) { return plantY >= minY && plantY <= maxY + 1; }

    GrassVerticalRange union(GrassVerticalRange other) {
        return new GrassVerticalRange(Math.min(minY, other.minY), Math.max(maxY, other.maxY));
    }
}
