package com.raidpack.ai.mutant;

/** Heading and speed easing. Heavier species commit to a direction longer. */
public final class MutantLocomotion {
    public record Gait(float turnDegrees, float ease, float accelerate, float brake) {}

    private MutantLocomotion() {}

    public static Gait gait(String kind) {
        return switch (kind) {
            case "pseudogigant" -> new Gait(13F, .30F, .15F, .21F);
            case "boar" -> new Gait(17F, .34F, .20F, .28F);
            case "flesh" -> new Gait(19F, .36F, .22F, .30F);
            case "chimera" -> new Gait(26F, .44F, .28F, .38F);
            case "snork" -> new Gait(27F, .46F, .29F, .38F);
            case "dog", "pseudodog" -> new Gait(29F, .46F, .30F, .40F);
            case "krovosos" -> new Gait(35F, .54F, .36F, .45F);
            case "cat", "tushkan" -> new Gait(36F, .54F, .35F, .45F);
            case "human" -> new Gait(36F, .55F, .30F, .40F);
            default -> new Gait(20F, .34F, .20F, .28F);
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
        double curSpeed = Math.hypot(vx, vz);
        double wishSpeed = Math.hypot(wishX, wishZ);
        double response = wishSpeed + 1.0E-3 >= curSpeed ? accelerate : brake;
        double dot = vx * wishX + vz * wishZ;
        // A reversal must shed the old momentum before launching the other way,
        // and sharp lateral cuts plant harder instead of skating past a strafing prey.
        if (dot < 0) response = Math.max(response, .48);
        else if (curSpeed > 1.0E-4 && wishSpeed > 1.0E-4 && dot < curSpeed * wishSpeed * .25) {
            response = Math.max(response, brake);
        }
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

    /**
     * Smooth cruising across intermediate path nodes: never brakes for the distance
     * to a 1-block grid node along an ongoing route, and keeps momentum through
     * gentle corners while still shedding speed before sharp reversals.
     */
    public static float approachSpeed(float yaw, float targetYaw, double distance, boolean finalNode) {
        if (finalNode) return approachSpeed(yaw, targetYaw, distance);
        double cos = Math.cos(Math.toRadians(wrapDegrees(targetYaw - yaw)));
        if (cos <= 0) return 0F;
        return (float) Math.pow(cos, .75);
    }

    /**
     * Active combat pursuit throttle: keeps driving through sharp 70-110 deg cuts
     * against a strafing prey instead of dropping to zero speed on every sidestep,
     * while still pivoting cleanly on true reversals (>= 125 deg).
     */
    public static float combatApproachSpeed(float yaw, float targetYaw, double distance, boolean finalNode) {
        if (finalNode) return approachSpeed(yaw, targetYaw, distance);
        double angle = Math.abs(wrapDegrees(targetYaw - yaw));
        if (angle >= 125.0) return 0F;
        if (angle > 90.0) {
            return (float) (0.30 * (125.0 - angle) / 35.0);
        }
        double cos = Math.cos(Math.toRadians(angle));
        return Math.max(0.30F, (float) Math.pow(cos, .55));
    }

    /**
     * Smooth cruising for human NPCs (which use vanilla ground friction without planar
     * inertia carry-over): never drops to a dead standstill on normal A* corners while
     * still pausing briefly to pivot on true reversals (> 120 deg).
     */
    public static float humanApproachSpeed(float yaw, float targetYaw, double distance, boolean finalNode) {
        if (finalNode) return approachSpeed(yaw, targetYaw, distance);
        double angle = Math.abs(wrapDegrees(targetYaw - yaw));
        if (angle >= 120.0) return 0F;
        if (angle > 90.0) {
            return (float) (0.35 * (120.0 - angle) / 30.0);
        }
        double cos = Math.cos(Math.toRadians(angle));
        return Math.max(0.35F, (float) Math.sqrt(cos));
    }

    /**
     * Distance throttle for omnidirectional combat movement (strafing/backpedaling while facing
     * a threat). Intermediate path nodes stay at full speed; only the final waypoint eases down.
     */
    public static float combatThrottle(double distance, boolean finalNode) {
        if (!finalNode) return 1.0F;
        return (float) Math.min(1.0D, Math.max(0.0D, distance) / 0.8D);
    }

    /** Same arrival radius as vanilla, measured from the point the path actually steers toward. */
    public static boolean waypointReached(double dx, double dy, double dz, float width) {
        double radius = width > .75F ? width / 2.0 : .75 - width / 2.0;
        return Math.abs(dx) <= radius && Math.abs(dz) <= radius && Math.abs(dy) < 1;
    }

    /**
     * True when the entity already lies past {@code curr} along the horizontal segment
     * {@code curr -> next} without cutting around a distant corner. Prevents fresh
     * repaths from steering backwards into node 0 behind the body.
     */
    public static boolean nodePassed(double mobX, double mobZ, double currX, double currZ,
                                     double nextX, double nextZ, float width) {
        double segX = nextX - currX;
        double segZ = nextZ - currZ;
        double segLenSqr = segX * segX + segZ * segZ;
        if (segLenSqr < 1.0E-4) return true;
        double relX = mobX - currX;
        double relZ = mobZ - currZ;
        double dot = relX * segX + relZ * segZ;
        if (dot <= 0) return false;
        double segLen = Math.sqrt(segLenSqr);
        double lateral = Math.abs(relX * segZ - relZ * segX) / segLen;
        double maxLateral = Math.max(.75, width);
        if (lateral > maxLateral) return false;
        double distToNext = Math.hypot(nextX - mobX, nextZ - mobZ);
        return distToNext <= segLen + .25;
    }

    /**
     * Prevents vanilla {@code LivingEntity.tick()}'s 180-degree backward-walking body flip
     * from turning quadruped mutants tail-first during inertia turns or curb/wall slides.
     */
    public static float bodyTargetYaw(float vanillaBodyTarget, float serverYRot) {
        return Math.abs(wrapDegrees(vanillaBodyTarget - serverYRot)) > 95.0F ? serverYRot : vanillaBodyTarget;
    }

    /**
     * Smoothly aligns client presentation yaw to actual planar displacement without dead-zone
     * moonwalking (0.008..0.02 b/tick) and without snapping 180 degrees when bumped backwards
     * by a curb, wall, or narrow trench collision.
     */
    public static float nextMotionYaw(float current, float serverYRot, double dx, double dz, Gait gait) {
        float heading = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0F;
        if (Math.abs(wrapDegrees(heading - serverYRot)) > 115.0F) {
            return steerYaw(current, serverYRot, gait.turnDegrees(), 0.25F);
        }
        float maxTurn = Math.max(18.0F, gait.turnDegrees() * 1.15F);
        return steerYaw(current, heading, maxTurn, 0.36F);
    }

    /**
     * Adds gentle foot-stepping while a grounded mutant pivots sharply in place so tight
     * turnarounds step naturally instead of rotating like a frozen statue on a turntable.
     */
    public static float effectiveStrideSpeed(float motionSpeed, float yawDeltaDegrees,
                                             boolean onGround, boolean attacking) {
        if (!onGround || attacking) return motionSpeed;
        float absTurn = Math.abs(yawDeltaDegrees);
        if (absTurn <= 2.5F) return motionSpeed;
        float turnStep = Math.min(0.042F, (absTurn - 2.5F) * 0.0024F);
        return Math.max(motionSpeed, turnStep);
    }

    static float wrapDegrees(float value) {
        float wrapped = value % 360F;
        if (wrapped >= 180F) wrapped -= 360F;
        if (wrapped < -180F) wrapped += 360F;
        return wrapped;
    }
}
