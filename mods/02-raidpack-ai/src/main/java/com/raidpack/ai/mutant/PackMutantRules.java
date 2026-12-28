package com.raidpack.ai.mutant;

/**
 * Pure-Java pack psychology, species tactics and smooth pose curves for the
 * non-boss Zone fauna:
 * <ul>
 *   <li><b>Pseudodog (Alpha)</b>: psy-aim defense (triple vision + reticle drift when aimed at),
 *       pack rally howl, rear-flank leadership and low hamstring lunge.</li>
 *   <li><b>Blind Dogs</b>: front-distraction / backstab acceleration and dynamic pack morale
 *       (retreating when the alpha falls or the pack is mauled).</li>
 *   <li><b>Snorks</b>: staggered multi-snork pounces, post-miss lateral evade and seamless
 *       authored mid-air/landing clip curves on {@code attack_move}.</li>
 *   <li><b>Bayun Cats</b>: hit-and-dart diagonal escapes and pack drowsiness pressure.</li>
 *   <li><b>Boars</b>: staggered wave charges, long-range fan spread and short wall-crash recovery.</li>
 *   <li><b>Tushkans</b>: swarm ankle-biting (sprint break + brief slow) and scatter panic when
 *       multiple packmates die in quick succession.</li>
 *   <li><b>Flesh</b>: clumsy stampede knockback when a panicking herd barrels through someone.</li>
 * </ul>
 */
public final class PackMutantRules {
    public record Point2D(double x, double z) {}

    // --- Pseudodog (Alpha) & Psy Aim Defense ---
    public static final double PSEUDODOG_PSY_MAX_RANGE = 26.0D;
    /** Cosine of ~12.5 deg cone around crosshair where pseudodog psy defense engages. */
    public static final double PSEUDODOG_PSY_AIM_MIN_COS = 0.976D;
    public static final double PSEUDODOG_HOWL_PSY_RANGE = 18.0D;
    public static final int PSEUDODOG_RALLY_TICKS = 100;
    public static final int PSEUDODOG_ALPHA_DEATH_SHOCK_TICKS = 120;
    public static final double PSEUDODOG_LUNGE_MIN_DIST = 4.0D;
    public static final double PSEUDODOG_LUNGE_MAX_DIST = 7.5D;
    public static final int PSEUDODOG_LUNGE_COOLDOWN_TICKS = 75;
    public static final int PSEUDODOG_LUNGE_SLOW_TICKS = 24;

    // --- Blind Dog Pack Tactics & Morale ---
    public static final double DOG_BACKSTAB_SPEED = 1.88D;
    public static final double DOG_CAUTIOUS_FRONT_SPEED = 1.56D;
    public static final double DOG_RALLY_SPEED_BONUS = 1.06D;
    public static final int DOG_MORALE_RETREAT_TICKS = 70;

    // --- Snork Staggered Pounce & Seamless Flight Pose ---
    public static final int SNORK_PACK_LEAP_STAGGER_TICKS = 22;
    public static final int SNORK_MISS_EVADE_TICKS = 14;
    public static final int SNORK_LAND_POSE_TICKS = 5;
    public static final float SNORK_LEAP_START_SEC = 0.62F; // attack_move f15: horizontal mid-air stretch (spanZ=2.05)
    public static final float SNORK_LEAP_END_SEC = 0.79F;   // attack_move f19: extended forward dive (spanZ=2.22)
    public static final float SNORK_LAND_START_SEC = 1.04F; // attack_move f25: crouched touchdown on all fours (maxY=0.47)
    public static final float SNORK_LAND_END_SEC = 1.29F;   // attack_move f31: settling back into gallop
    public static final float SNORK_MAX_PITCH_UP_DEG = -12.0F;
    public static final float SNORK_MAX_PITCH_DOWN_DEG = 10.0F;

    // --- Bayun Cat Hit-and-Dart & Drowsiness ---
    public static final double CAT_BAYUN_RANGE = 14.0D;
    public static final int CAT_BAYUN_MIN_PACK = 2;
    public static final double CAT_DART_DISTANCE = 7.5D;
    public static final int CAT_DART_MIN_TICKS = 11;
    public static final int CAT_DART_MAX_TICKS = 20;
    public static final double CAT_DART_SPEED = 1.85D;

    // --- Boar Herd Wave Charge ---
    public static final int BOAR_PACK_CHARGE_STAGGER_TICKS = 20;
    public static final int BOAR_WALL_CRASH_MIN_TICKS = 6;
    public static final int BOAR_WALL_STAGGER_TICKS = 16;
    public static final double BOAR_FAN_MIN_DIST = 16.0D;

    // --- Tushkan Swarm & Scatter Panic ---
    public static final int TUSHKAN_SWARM_MIN_PACK = 3;
    public static final int TUSHKAN_ANKLE_SLOW_TICKS = 10;
    public static final int TUSHKAN_SCATTER_LOSS_THRESHOLD = 2;
    public static final int TUSHKAN_SCATTER_LOSS_WINDOW_TICKS = 45;
    public static final int TUSHKAN_SCATTER_TICKS = 50;
    public static final double TUSHKAN_SCATTER_DISTANCE = 10.0D;

    // --- Flesh Stampede Collision ---
    public static final double FLESH_STAMPEDE_MIN_SPEED = 0.17D;
    public static final double FLESH_STAMPEDE_REACH = 1.35D;
    public static final float FLESH_STAMPEDE_DAMAGE = 2.0F;
    public static final int FLESH_STAMPEDE_COOLDOWN_TICKS = 28;

    private PackMutantRules() {}

    /**
     * Target psy-defense strength [0..1] when a player aims near a visible living pseudodog.
     * Stronger when aiming directly at the beast and at close/mid combat ranges.
     */
    public static float pseudodogAimPsyTarget(double distance, double aimCos) {
        if (distance < 0.0D || distance > PSEUDODOG_PSY_MAX_RANGE || aimCos < PSEUDODOG_PSY_AIM_MIN_COS) {
            return 0.0F;
        }
        double aimFactor = clamp((aimCos - PSEUDODOG_PSY_AIM_MIN_COS) / (1.0D - PSEUDODOG_PSY_AIM_MIN_COS), 0.0D, 1.0D);
        // Smooth curve: quickly ramps once inside ~6 deg of crosshair.
        double focused = Math.pow(aimFactor, 0.55D);
        double distFactor = clamp(1.0D - Math.max(0.0D, distance - 5.0D) / (PSEUDODOG_PSY_MAX_RANGE - 5.0D), 0.25D, 1.0D);
        return (float) clamp(focused * distFactor, 0.0D, 1.0D);
    }

    /**
     * Smooth bounded reticle drift (degrees/tick for yaw & pitch) while pseudodog psy defense
     * is active. Disrupts effortless headshots without hijacking camera control.
     */
    public static float[] psyAimDrift(float psyStrength, float timeTicks, float[] outYawPitch) {
        if (psyStrength <= 0.18F) {
            outYawPitch[0] = 0.0F;
            outYawPitch[1] = 0.0F;
            return outYawPitch;
        }
        float power = (psyStrength - 0.18F) / 0.82F;
        float yawDrift = (float) ((Math.sin(timeTicks * 0.29D) * 0.65D + Math.cos(timeTicks * 0.47D) * 0.35D)
                * 0.58D * power);
        float pitchDrift = (float) ((Math.cos(timeTicks * 0.34D) * 0.60D + Math.sin(timeTicks * 0.53D) * 0.40D)
                * 0.42D * power);
        outYawPitch[0] = yawDrift;
        outYawPitch[1] = pitchDrift;
        return outYawPitch;
    }

    /** Low, fast hamstring lunge impulse for pseudodog (4..7.5m). */
    public static MutantCombatRules.LungeImpulse pseudodogLungeImpulse(double distance, double heightDiff) {
        if (distance < PSEUDODOG_LUNGE_MIN_DIST || distance > PSEUDODOG_LUNGE_MAX_DIST
                || Math.abs(heightDiff) > 2.2D) {
            return null;
        }
        double vx = clamp((distance + 0.3D) / 6.3D, 0.64D, 1.05D);
        double vy = heightDiff > 0.4D ? 0.34D : 0.28D;
        return new MutantCombatRules.LungeImpulse(vx, vy);
    }

    /**
     * Blind dog pursuit speed modifier: dogs behind/flanking the player's gaze burst in
     * aggressively while a lone dog directly in front of the barrel curves slightly wider.
     */
    public static double dogPursuitSpeed(double frontDot, int alivePack, boolean rallied) {
        double base = 1.70D;
        if (alivePack >= 2) {
            if (frontDot < 0.15D) {
                base = DOG_BACKSTAB_SPEED;
            } else if (frontDot > 0.60D) {
                base = DOG_CAUTIOUS_FRONT_SPEED;
            }
        }
        return rallied ? base * DOG_RALLY_SPEED_BONUS : base;
    }

    /**
     * Pack morale check for blind dogs: an alpha pseudodog or a healthy large pack holds firm;
     * wounded remnants without an alpha or dogs shaken by the alpha's death break off briefly.
     */
    public static boolean dogShouldRetreat(float healthFraction, int alivePack,
                                           boolean hasAlpha, boolean underPressure, int moraleShockTicks) {
        if (hasAlpha && healthFraction >= 0.22F) return false;
        if (moraleShockTicks > 0 && (healthFraction < 0.85F || alivePack <= 3)) return true;
        if (healthFraction < 0.40F && alivePack <= 2) return true;
        return underPressure && alivePack <= 1 && healthFraction < 0.65F;
    }

    /** True when a snork may leap without piling on top of a packmate's simultaneous jump. */
    public static boolean canSnorkLeapWithPack(long nowTick, long latestPackmateLeapTick) {
        return latestPackmateLeapTick == Long.MIN_VALUE
                || (nowTick - latestPackmateLeapTick) >= SNORK_PACK_LEAP_STAGGER_TICKS;
    }

    /** Seamless mid-air clip time (seconds) in snork's {@code attack_move} (f05..f21). */
    public static float snorkLeapClipTime(float airTicks, double verticalVelocity) {
        float timeP = clampF(airTicks / 11.0F, 0.0F, 1.0F);
        float velP = clampF((float) ((0.42D - verticalVelocity) / 0.82D), 0.0F, 1.0F);
        float p = clampF(timeP * 0.55F + velP * 0.45F, 0.0F, 1.0F);
        return SNORK_LEAP_START_SEC + (SNORK_LEAP_END_SEC - SNORK_LEAP_START_SEC) * p;
    }

    /** Landing recovery clip time (seconds) in snork's {@code attack_move} (f25..f31, low all-fours). */
    public static float snorkLandClipTime(float landAgeTicks) {
        float t = clampF(landAgeTicks / Math.max(1.0F, SNORK_LAND_POSE_TICKS), 0.0F, 1.0F);
        return SNORK_LAND_START_SEC + (SNORK_LAND_END_SEC - SNORK_LAND_START_SEC) * t;
    }

    /** Ballistic body pitch for snork leaps (degrees around +X). */
    public static float snorkLeapPitchDegrees(double verticalVelocity, boolean airborne) {
        if (!airborne) return 0.0F;
        return clampF((float) (-verticalVelocity * 24.0D), SNORK_MAX_PITCH_UP_DEG, SNORK_MAX_PITCH_DOWN_DEG);
    }

    /**
     * Bayun cat drowsiness target [0..1]: engages only when 2+ hostile cats circle
     * within 14m, ramping smoothly with pack size and proximity.
     */
    public static float bayunDrowsyTarget(int nearbyCats, double nearestDist) {
        if (nearbyCats < CAT_BAYUN_MIN_PACK || nearestDist < 0.0D || nearestDist > CAT_BAYUN_RANGE) {
            return 0.0F;
        }
        double distFactor = clamp(1.0D - (nearestDist / CAT_BAYUN_RANGE), 0.15D, 1.0D);
        double packFactor = clamp(0.55D + 0.22D * (nearbyCats - CAT_BAYUN_MIN_PACK), 0.55D, 1.0D);
        return (float) clamp(distFactor * packFactor, 0.0D, 0.90D);
    }

    /** Forward-facing diagonal dart waypoint for Bayun cats and post-miss snork evades. */
    public static Point2D diagonalDartWaypoint(double mobX, double mobZ, double targetX, double targetZ,
                                               int side, double distance) {
        double awayX = mobX - targetX;
        double awayZ = mobZ - targetZ;
        double len = Math.hypot(awayX, awayZ);
        if (len < 1.0E-4D) {
            awayX = 1.0D;
            awayZ = 0.0D;
        } else {
            awayX /= len;
            awayZ /= len;
        }
        double s = side >= 0 ? 1.0D : -1.0D;
        double perpX = -awayZ * s;
        double perpZ = awayX * s;
        double dirX = awayX * 0.50D + perpX * 0.86D;
        double dirZ = awayZ * 0.50D + perpZ * 0.86D;
        double dLen = Math.hypot(dirX, dirZ);
        if (dLen > 1.0E-5D) {
            dirX /= dLen;
            dirZ /= dLen;
        }
        return new Point2D(mobX + dirX * distance, mobZ + dirZ * distance);
    }

    /** Long-range fan spread waypoint for boar herds so they don't single-file into gunfire. */
    public static Point2D boarFanWaypoint(double mobX, double mobZ, double targetX, double targetZ, int slot) {
        if (slot <= 0) return null;
        double toX = targetX - mobX;
        double toZ = targetZ - mobZ;
        double dist = Math.hypot(toX, toZ);
        if (dist < BOAR_FAN_MIN_DIST) return null;
        double ux = toX / dist;
        double uz = toZ / dist;
        double perpX = -uz;
        double perpZ = ux;
        double side = (slot & 1) == 1 ? 1.0D : -1.0D;
        double laneOffset = side * Math.min(4.5D, 2.2D + ((slot - 1) / 2) * 1.4D);
        double forward = Math.min(dist * 0.65D, 12.0D);
        return new Point2D(mobX + ux * forward + perpX * laneOffset,
                mobZ + uz * forward + perpZ * laneOffset);
    }

    /** True when a boar herd member may start charging without overlapping another boar's charge. */
    public static boolean canBoarChargeWithPack(long nowTick, long latestPackmateChargeTick, boolean anyChargingNow) {
        if (anyChargingNow) return false;
        return latestPackmateChargeTick == Long.MIN_VALUE
                || (nowTick - latestPackmateChargeTick) >= BOAR_PACK_CHARGE_STAGGER_TICKS;
    }

    /** Radial scatter destination for panicked tushkans ("cockroaches from light"). */
    public static Point2D tushkanScatterWaypoint(double mobX, double mobZ, double dangerX, double dangerZ,
                                                 long entitySalt) {
        double awayX = mobX - dangerX;
        double awayZ = mobZ - dangerZ;
        double baseAngle = (awayX * awayX + awayZ * awayZ) > 1.0E-4D
                ? Math.atan2(awayZ, awayX) : 0.0D;
        double spreadNorm = ((((entitySalt ^ (entitySalt >>> 17)) & 0xFFL) / 255.0D) * 2.0D) - 1.0D;
        double angle = baseAngle + spreadNorm * 1.15D; // +/- ~66 deg radial fan
        return new Point2D(mobX + Math.cos(angle) * TUSHKAN_SCATTER_DISTANCE,
                mobZ + Math.sin(angle) * TUSHKAN_SCATTER_DISTANCE);
    }

    private static double clamp(double value, double min, double max) {
        return value < min ? min : (value > max ? max : value);
    }

    private static float clampF(float value, float min, float max) {
        return value < min ? min : (value > max ? max : value);
    }
}
