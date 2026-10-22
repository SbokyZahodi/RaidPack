package com.example.examplemod.content;

/** Bounded geometry for the native weapon light; no world, renderer or external lighting API. */
public final class WeaponFlashlightBeam {
    public static final double RANGE = 18;
    public static final int UPDATE_TICKS = 4;
    public static final int LIFETIME_TICKS = 8;
    public static final int MAX_SOURCES_PER_PLAYER = 12;
    public static final int MAX_SOURCES_PER_LEVEL = 128;
    private static final double SPREAD = Math.tan(Math.toRadians(12));

    public record Direction(double x, double y, double z) {}

    private WeaponFlashlightBeam() {}

    /** Centre plus eight rays around a 24-degree cone; stable even when looking straight up/down. */
    public static Direction[] rays(double x, double y, double z) {
        double length = Math.sqrt(x * x + y * y + z * z);
        if (!(length > 0) || !Double.isFinite(length)) return new Direction[0];
        x /= length; y /= length; z /= length;
        double rx = -z, ry = 0, rz = x;
        double rightLength = Math.sqrt(rx * rx + rz * rz);
        if (rightLength < .00001) { rx = 1; rz = 0; rightLength = 1; }
        rx /= rightLength; rz /= rightLength;
        double ux = y * rz - z * ry, uy = z * rx - x * rz, uz = x * ry - y * rx;
        Direction[] rays = new Direction[9];
        rays[0] = new Direction(x, y, z);
        for (int i = 1; i < rays.length; i++) {
            double angle = (i - 1) * Math.PI / 4;
            double right = Math.cos(angle) * SPREAD, up = Math.sin(angle) * SPREAD;
            double dx = x + rx * right + ux * up, dy = y + ry * right + uy * up, dz = z + rz * right + uz * up;
            double norm = Math.sqrt(dx * dx + dy * dy + dz * dz);
            rays[i] = new Direction(dx / norm, dy / norm, dz / norm);
        }
        return rays;
    }

    public static int brightness(double distance) {
        return Math.max(8, Math.min(15, 15 - (int) (Math.max(0, distance) * .35)));
    }
}
