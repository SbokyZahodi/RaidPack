package com.example.examplemod.ai.tactics;

/** Rank aim error in the bullet's local frame, independent of Minecraft. */
public final class NpcAim {
    private NpcAim() {}

    /** Keeps speed and adds bounded Gaussian horizontal/vertical error to the existing trajectory. */
    public static double[] scatter(double x, double y, double z, double degrees,
                                   double horizontalSample, double verticalSample) {
        double speed = Math.sqrt(x * x + y * y + z * z);
        if (speed < 1.0e-8) return new double[]{x, y, z};
        double fx = x / speed, fy = y / speed, fz = z / speed;
        double flat = Math.sqrt(fx * fx + fz * fz);
        double rx = flat > 1.0e-8 ? fz / flat : 1;
        double rz = flat > 1.0e-8 ? -fx / flat : 0;
        // Forward cross right is the local up vector, including near-vertical shots.
        double ux = rz * fy, uy = rx * fz - rz * fx, uz = -rx * fy;
        double horizontal = Math.tan(Math.toRadians(degrees * clamp(horizontalSample)));
        double vertical = Math.tan(Math.toRadians(degrees * 0.6 * clamp(verticalSample)));
        double sx = fx + rx * horizontal + ux * vertical;
        double sy = fy + uy * vertical;
        double sz = fz + rz * horizontal + uz * vertical;
        double scale = speed / Math.sqrt(sx * sx + sy * sy + sz * sz);
        return new double[]{sx * scale, sy * scale, sz * scale};
    }

    private static double clamp(double sample) {
        return Math.max(-3, Math.min(3, sample));
    }
}
