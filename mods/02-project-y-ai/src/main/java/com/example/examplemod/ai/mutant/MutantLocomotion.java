package com.example.examplemod.ai.mutant;

/** Heading and speed easing. Heavier species commit to a direction longer. */
public final class MutantLocomotion {
    public record Gait(float turnDegrees, float ease, float accelerate, float brake) {}

    private MutantLocomotion() {}

    public static Gait gait(String kind) {
        return switch (kind) {
            case "pseudogigant" -> new Gait(9F, .22F, .10F, .16F);
            case "chimera" -> new Gait(12F, .26F, .13F, .20F);
            case "boar" -> new Gait(14F, .28F, .15F, .22F);
            case "flesh" -> new Gait(16F, .30F, .17F, .24F);
            case "snork", "krovosos" -> new Gait(20F, .34F, .20F, .28F);
            case "dog", "pseudodog" -> new Gait(26F, .38F, .24F, .34F);
            case "cat", "tushkan" -> new Gait(34F, .45F, .30F, .40F);
            default -> new Gait(18F, .30F, .18F, .26F);
        };
    }

    /** Moves yaw toward a heading without exceeding the turn cap. */
    public static float steerYaw(float current, float target, float maxDegrees, float ease) {
        float delta = wrapDegrees(target - current);
        float step = delta * ease;
        if (step > maxDegrees) step = maxDegrees;
        else if (step < -maxDegrees) step = -maxDegrees;
        if (Math.abs(delta) <= Math.abs(step) + .05F) return target;
        return current + step;
    }

    public static void steerPlanar(double vx, double vz, double wishX, double wishZ,
                                   float accelerate, float brake, double[] out) {
        if (!Double.isFinite(vx) || !Double.isFinite(vz)) {
            out[0] = wishX;
            out[1] = wishZ;
            return;
        }
        double dx = wishX - vx;
        double dz = wishZ - vz;
        double gap = Math.hypot(dx, dz);
        if (gap < 1.0E-5) {
            out[0] = wishX;
            out[1] = wishZ;
            return;
        }
        double response = Math.hypot(wishX, wishZ) + 1.0E-3 >= Math.hypot(vx, vz) ? accelerate : brake;
        // A reversal must shed the old momentum before launching the other way.
        // Otherwise a slow-turning body slides past a path node and circles it.
        if (vx * wishX + vz * wishZ < 0) response = Math.max(response, .45);
        double step = gap * response;
        if (step > gap) step = gap;
        out[0] = vx + dx / gap * step;
        out[1] = vz + dz / gap * step;
    }

    /** Walk toward a node only after facing it; brake before overshooting close nodes. */
    public static float approachSpeed(float yaw, float targetYaw, double distance) {
        double alignment = Math.max(0, Math.cos(Math.toRadians(wrapDegrees(targetYaw - yaw))));
        return (float) (alignment * alignment * Math.min(1, Math.max(0, distance) / .8));
    }

    /** Same arrival radius as vanilla, measured from the point the path actually steers toward. */
    public static boolean waypointReached(double dx, double dy, double dz, float width) {
        double radius = width > .75F ? width / 2.0 : .75 - width / 2.0;
        return Math.abs(dx) <= radius && Math.abs(dz) <= radius && Math.abs(dy) < 1;
    }

    static float wrapDegrees(float value) {
        float wrapped = value % 360F;
        if (wrapped >= 180F) wrapped -= 360F;
        if (wrapped < -180F) wrapped += 360F;
        return wrapped;
    }
}
