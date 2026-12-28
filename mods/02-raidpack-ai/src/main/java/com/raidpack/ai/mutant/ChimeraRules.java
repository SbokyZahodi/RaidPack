package com.raidpack.ai.mutant;

/**
 * Pure-Java predatory combat rules and smooth pose-timing curves for the chimera:
 * wide flanking arcs off the player's crosshair, telegraphed coil/crouch windup
 * (interruptible by accurate burst fire), distance-scaled ballistic leap, clean
 * forward-facing diagonal breakaway (never backpedaling), and seamless skeletal
 * pose mapping onto the authored {@code attack} and {@code attack_move} clips.
 */
public final class ChimeraRules {
    /** Synced skeletal pose override codes (packed in one byte). */
    public static final byte POSE_NONE = 0;
    public static final byte POSE_COIL = 1;
    public static final byte POSE_LEAP = 2;
    public static final byte POSE_LAND = 3;

    /** Tactical phases owned by {@link MutantCombatGoal}. */
    public enum Phase {
        ARC,
        COIL,
        LEAP,
        EVADE,
        BRAWL
    }

    /** 2D horizontal waypoint computed purely from coordinates and look vectors. */
    public record Point2D(double x, double z) {}

    /** Speed multipliers paired with base 0.32 => 7.31..7.76 b/s (fits chimera runStride cap 7.74 b/s). */
    public static final double ARC_SPEED = 1.66D;
    public static final double EVADE_SPEED = 1.72D;
    public static final double BRAWL_SPEED = 1.62D;
    public static final double COIL_SPEED = 0.25D;

    /** Predatory leap geometry and timings. */
    public static final double LEAP_MIN_DIST = 5.0D;
    public static final double LEAP_MAX_DIST = 16.0D;
    public static final double LEAP_MAX_DY = 3.5D;
    public static final int COIL_TICKS = 7;          // 0.35s readable feline crouch before takeoff
    public static final int LAND_POSE_TICKS = 5;     // 0.25s smooth impact settle into gallop
    public static final int LEAP_COOLDOWN_TICKS = 64;
    public static final int WOUNDED_LEAP_COOLDOWN_TICKS = 42;
    public static final int MISS_BONUS_COOLDOWN_TICKS = 34;
    public static final int EVADE_MIN_TICKS = 11;
    public static final int EVADE_MAX_TICKS = 20;
    public static final double EVADE_DISTANCE = 8.0D;
    public static final double LEAP_DAMAGE_MULTIPLIER = 1.40D;

    /** Counterplay thresholds: shooting a coiling chimera disrupts the pounce; close burst triggers evade. */
    public static final float WOUNDED_HEALTH_FRACTION = 0.55F;
    public static final float COIL_INTERRUPT_DAMAGE = 22.0F;
    public static final int COIL_STAGGER_TICKS = 12;
    public static final float CLOSE_BURST_EVADE_DAMAGE = 24.0F;
    public static final int CLOSE_BURST_WINDOW_TICKS = 28;

    /** Authored clip time windows (seconds) verified against chimera.pymt bone geometry (all horizontal, maxY <= 0.93). */
    public static final float COIL_START_SEC = 0.85F;  // attack f20.4: dropping low
    public static final float COIL_END_SEC = 0.99F;    // attack f23.8: deep panther crouch (maxY=0.64)
    public static final float LEAP_START_SEC = 0.16F;  // attack f03.8: horizontal launch stretch (spanZ=1.86)
    public static final float LEAP_STRIKE_SEC = 0.36F; // attack f08.6: full horizontal feline lunge (spanZ=2.27, maxY=0.92)
    public static final float LAND_END_SEC = 0.60F;    // attack f14.4: gathering paws onto ground (spanZ=1.76)

    /** Bounded body pitch/roll angles (degrees) for ballistic leaps and high-speed banking turns. */
    public static final float MAX_PITCH_UP_DEG = -10.0F;
    public static final float MAX_PITCH_DOWN_DEG = 10.0F;
    public static final float MAX_TURN_ROLL_DEG = 9.0F;

    private ChimeraRules() {}

    public static boolean isWounded(float healthFraction) {
        return healthFraction <= WOUNDED_HEALTH_FRACTION;
    }

    public static int leapCooldown(float healthFraction, boolean missed) {
        if (isWounded(healthFraction)) {
            return missed ? MISS_BONUS_COOLDOWN_TICKS : WOUNDED_LEAP_COOLDOWN_TICKS;
        }
        return missed ? Math.min(LEAP_COOLDOWN_TICKS, 48) : LEAP_COOLDOWN_TICKS;
    }

    /** True when the chimera is at a clean range and elevation to coil and launch a pounce. */
    public static boolean canStartCoil(double distance, double heightDiff, boolean visible,
                                       int leapCooldown, boolean targetInHazard) {
        if (leapCooldown > 0 || !visible || targetInHazard) return false;
        return distance >= LEAP_MIN_DIST && distance <= LEAP_MAX_DIST && Math.abs(heightDiff) <= LEAP_MAX_DY;
    }

    /**
     * Distance-scaled ballistic leap impulse for chimera pounces (5..16m).
     * Assumes {@code setOnGround(false)} at takeoff so Minecraft applies 0.91 air drag
     * from tick 1 instead of halving velocity with ground friction.
     */
    public static MutantCombatRules.LungeImpulse leapImpulse(double distance, double heightDiff, boolean lowCeiling) {
        if (distance < LEAP_MIN_DIST - 1.2D || distance > LEAP_MAX_DIST + 1.5D || Math.abs(heightDiff) > LEAP_MAX_DY) {
            return null;
        }
        double baseVy = lowCeiling ? 0.36D : (distance > 11.5D ? 0.52D : 0.46D);
        if (!lowCeiling && heightDiff > 0.5D) {
            baseVy = Math.min(0.62D, baseVy + Math.min(0.14D, heightDiff * 0.09D));
        }
        double dragSum = lowCeiling ? 6.10D : (distance > 11.5D ? 8.00D : 7.35D);
        double targetTravel = Math.max(4.0D, distance + 0.65D);
        double vx = clamp(targetTravel / dragSum, 0.65D, 1.95D);
        return new MutantCombatRules.LungeImpulse(vx, baseVy);
    }

    /**
     * Wide flanking arc waypoint that peels the chimera off the player's barrel and
     * sets up an angled 7..12m leap lane instead of jogging straight into gunfire.
     */
    public static Point2D arcWaypoint(double mobX, double mobZ, double targetX, double targetZ,
                                      double targetLookX, double targetLookZ, int flankSide,
                                      boolean leapReady) {
        double dx = mobX - targetX;
        double dz = mobZ - targetZ;
        double dist = Math.hypot(dx, dz);
        if (dist < 1.0E-4D) return new Point2D(targetX, targetZ);
        double side = flankSide >= 0 ? 1.0D : -1.0D;
        double frontDot = BloodsuckerRules.targetFrontDot(targetX, targetZ, targetLookX, targetLookZ, mobX, mobZ);
        double baseAngle = Math.atan2(dz, dx);

        // If far (> 18m), angle strongly inward while still carving off the centerline.
        if (dist > 18.0D) {
            double stepRad = side * (frontDot > 0.35D ? 0.46D : 0.24D);
            double radius = Math.max(10.0D, dist * 0.68D);
            double angle = baseAngle + stepRad;
            return new Point2D(targetX + Math.cos(angle) * radius, targetZ + Math.sin(angle) * radius);
        }

        // Inside leap band: when the player aims directly at the chimera, whip harder sideways.
        double desiredRadius = leapReady ? clamp(dist * 0.82D, 7.0D, 11.5D) : clamp(dist * 0.92D, 7.5D, 12.0D);
        double stepRad;
        if (frontDot > 0.45D) {
            stepRad = side * 0.85D;
        } else if (frontDot > -0.10D) {
            stepRad = side * 0.62D;
        } else {
            // Already outside the player's crosshair: tighten smoothly onto leap angle.
            stepRad = side * 0.35D;
            desiredRadius = leapReady ? clamp(dist * 0.72D, 6.2D, 10.0D) : desiredRadius;
        }
        double angle = baseAngle + stepRad;
        return new Point2D(targetX + Math.cos(angle) * desiredRadius, targetZ + Math.sin(angle) * desiredRadius);
    }

    /**
     * Forward-facing diagonal breakaway point after a pounce, melee strike or close
     * burst of gunfire. Moves laterally and away so the chimera turns smoothly and
     * gallops off the line of fire into its next leap setup.
     */
    public static Point2D evadeWaypoint(double mobX, double mobZ, double targetX, double targetZ,
                                        double targetLookX, double targetLookZ, int flankSide) {
        double awayX = mobX - targetX;
        double awayZ = mobZ - targetZ;
        double len = Math.hypot(awayX, awayZ);
        if (len < 1.0E-4D) {
            double lookLen = Math.hypot(targetLookX, targetLookZ);
            if (lookLen > 1.0E-4D) {
                awayX = -targetLookX / lookLen;
                awayZ = -targetLookZ / lookLen;
            } else {
                awayX = 1.0D;
                awayZ = 0.0D;
            }
        } else {
            awayX /= len;
            awayZ /= len;
        }
        double side = flankSide >= 0 ? 1.0D : -1.0D;
        double perpX = -awayZ * side;
        double perpZ = awayX * side;
        double dirX = awayX * 0.62D + perpX * 0.78D;
        double dirZ = awayZ * 0.62D + perpZ * 0.78D;
        double dirLen = Math.hypot(dirX, dirZ);
        if (dirLen > 1.0E-5D) {
            dirX /= dirLen;
            dirZ /= dirLen;
        }
        return new Point2D(mobX + dirX * EVADE_DISTANCE, mobZ + dirZ * EVADE_DISTANCE);
    }

    /**
     * Clip time (seconds) inside {@code attack} during the crouch/coil windup:
     * smoothly lowers the torso into the authored feline crouch (f20..f24).
     */
    public static float coilClipTime(float coilAgeTicks) {
        float t = clampF(coilAgeTicks / Math.max(1.0F, COIL_TICKS), 0.0F, 1.0F);
        float eased = t * t * (3.0F - 2.0F * t);
        return COIL_START_SEC + (COIL_END_SEC - COIL_START_SEC) * eased;
    }

    /**
     * Clip time (seconds) inside {@code attack_move} during mid-air leap:
     * smoothly tracks takeoff (tucked paws) -> apex (claws raised) -> dive (extended slash),
     * avoiding frantically cycling ground running legs while airborne.
     */
    public static float leapClipTime(float airTicks, double verticalVelocity) {
        float timeProgress = clampF(airTicks / 11.0F, 0.0F, 1.0F);
        // Combine flight time with vertical arc: vy > 0 biases toward takeoff/apex, vy < 0 drives the slash.
        float velProgress = clampF((float) ((0.45D - verticalVelocity) / 0.85D), 0.0F, 1.0F);
        float progress = clampF(timeProgress * 0.55F + velProgress * 0.45F, 0.0F, 1.0F);
        return LEAP_START_SEC + (LEAP_STRIKE_SEC - LEAP_START_SEC) * progress;
    }

    /**
     * Clip time (seconds) inside {@code attack_move} during landing recovery:
     * continues seamlessly from {@link #LEAP_STRIKE_SEC} onto all fours without any pop.
     */
    public static float landClipTime(float landAgeTicks) {
        float t = clampF(landAgeTicks / Math.max(1.0F, LAND_POSE_TICKS), 0.0F, 1.0F);
        return LEAP_STRIKE_SEC + (LAND_END_SEC - LEAP_STRIKE_SEC) * t;
    }

    /**
     * Ballistic body pitch (degrees around +X; negative = nose up on takeoff,
     * positive = nose down diving onto prey). Returns 0 on level ground.
     */
    public static float leapPitchDegrees(double verticalVelocity, boolean airborne) {
        if (!airborne) return 0.0F;
        float raw = (float) (-verticalVelocity * 22.0D);
        return clampF(raw, MAX_PITCH_UP_DEG, MAX_PITCH_DOWN_DEG);
    }

    /**
     * Subtle banking roll (degrees around +Z) when galloping around tight flanking arcs.
     * Fades cleanly to zero when slow or running straight.
     */
    public static float turnRollDegrees(float yawDeltaPerTick, float planarSpeed) {
        if (planarSpeed < 0.14F) return 0.0F;
        float speedFactor = clampF((planarSpeed - 0.14F) / 0.18F, 0.0F, 1.0F);
        return clampF(yawDeltaPerTick * 0.45F * speedFactor, -MAX_TURN_ROLL_DEG, MAX_TURN_ROLL_DEG);
    }

    private static double clamp(double value, double min, double max) {
        return value < min ? min : (value > max ? max : value);
    }

    private static float clampF(float value, float min, float max) {
        return value < min ? min : (value > max ? max : value);
    }
}
