package com.example.examplemod.client.vegetation;

/** Density preserves the first leaves, so changing quality does not reshuffle the field. */
public final class GrassDensity {
    public static final double DEFAULT = 3.0, MIN = 0.5, MAX = 3.0;
    private GrassDensity() { }
    public static int count(int lod, int kind, double density) {
        int base = (lod == 0 ? 44 : lod == 1 ? 24 : 12) + (kind > 0 ? 20 : 0);
        return (int) Math.round(base * Math.max(MIN, Math.min(MAX, density)));
    }
}
