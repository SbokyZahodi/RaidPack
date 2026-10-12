package com.example.examplemod.anomalies;

/** Contact math shared by regression checks and live collision queries. */
public final class AnomalyContact {
    private AnomalyContact() { }

    public static boolean horizontal(double x, double z, double cx, double cz,
                                     double rx, double rz, double radius) {
        double dx = (x - cx) / Math.max(0.5, rx), dz = (z - cz) / Math.max(0.5, rz);
        return dx * dx + dz * dz <= radius * radius;
    }

    public static boolean vertical(double feet, double head, double ground, double height) {
        return head > ground - 0.08 && feet <= ground + height && feet >= ground - 0.6;
    }
}
