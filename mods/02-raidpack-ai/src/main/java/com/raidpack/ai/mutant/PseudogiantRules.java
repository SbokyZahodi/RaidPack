package com.raidpack.ai.mutant;

/**
 * Pure-Java apex-predator combat rules for the pseudogiant: relentless momentum
 * pursuit, enrage thresholds, juggernaut bull-charge with wall-crash stagger,
 * two-ring seismic shockwave slam with jump counterplay, and seismic camera
 * feedback math. Independent of Minecraft runtime types for offline testing.
 */
public final class PseudogiantRules {
    /** Base knockback resistance (0..1) so rifle rounds cannot push a half-ton brute back. */
    public static final double KNOCKBACK_RESISTANCE = 0.85D;
    /** Base health: tough apex tank without turning into an endless bullet sponge. */
    public static final double BASE_HEALTH = 400.0D;

    /** Permanent wounded enrage threshold (below 55% HP). */
    public static final float ENRAGE_HEALTH_FRACTION = 0.55F;
    /** Short-window burst damage that triggers a temporary rage surge. */
    public static final float BURST_ENRAGE_DAMAGE = 45.0F;
    public static final int BURST_WINDOW_TICKS = 60;
    public static final int BURST_ENRAGE_TICKS = 140;

    /** Pursuit & charge speed multipliers (paired with base 0.28 => ~5.60 / 6.15 / 7.43 / 8.02 b/s). */
    public static final double PRESS_SPEED = 1.62D;
    public static final double ENRAGED_PRESS_SPEED = 1.78D;
    public static final double CHARGE_WINDUP_SPEED = 0.45D;
    public static final double CHARGE_SPEED = 2.15D;
    public static final double ENRAGED_CHARGE_SPEED = 2.32D;
    public static final double STAGGER_SPEED = 0.35D;

    /** Bull-charge distances, durations and cooldowns. */
    public static final double CHARGE_MIN_DIST = 6.5D;
    public static final double CHARGE_MAX_DIST = 26.0D;
    public static final double ENRAGED_CHARGE_MIN_DIST = 5.5D;
    public static final double ENRAGED_CHARGE_MAX_DIST = 30.0D;
    public static final double CHARGE_MAX_DY = 3.0D;
    public static final int CHARGE_WINDUP_TICKS = 10;
    public static final int CHARGE_MAX_TICKS = 40;
    public static final int CHARGE_MIN_CRASH_TICKS = 7;
    public static final int CHARGE_COOLDOWN_TICKS = 115;
    public static final int ENRAGED_CHARGE_COOLDOWN_TICKS = 80;
    public static final int CHARGE_RECOVERY_TICKS = 12;
    public static final int WALL_STAGGER_TICKS = 26;
    /** Heavy limited steering during bull-charge so sideways dodges and pillars reward timing. */
    public static final float CHARGE_TURN_DEGREES = 5.5F;
    /** Damage multiplier when the giant slams directly into a target mid-charge. */
    public static final double CHARGE_DAMAGE_MULTIPLIER = 1.25D;
    /** Bonus damage multiplier taken while stunned from crashing into a solid obstacle. */
    public static final float STAGGER_VULNERABILITY_MULTIPLIER = 1.40F;

    /** Two-ring seismic shockwave geometry (inner lethal zone + outer stagger ring). */
    public static final double SLAM_INNER_RADIUS = 7.5D;
    public static final double SLAM_OUTER_RADIUS = 15.0D;
    public static final double SLAM_DAMAGE_EDGE_RADIUS = 12.5D;
    public static final double SLAM_TRIGGER_RANGE = 10.5D;
    public static final double ENRAGED_SLAM_TRIGGER_RANGE = 12.5D;
    public static final double SLAM_ELEVATED_TRIGGER_RANGE = 11.5D;
    public static final double SLAM_MAX_DY_UP = 3.5D;
    public static final double SLAM_MAX_DY_DOWN = 2.5D;
    public static final int SLAM_COOLDOWN_TICKS = 110;
    public static final int ENRAGED_SLAM_COOLDOWN_TICKS = 75;
    /** Post-charge combo window: slamming immediately after closing distance. */
    public static final double POST_CHARGE_SLAM_RANGE = 10.0D;
    public static final int POST_CHARGE_SLAM_DELAY_TICKS = 8;

    /** Jump counterplay multipliers (STALKER-style jumping over the ground shockwave). */
    public static final double AIRBORNE_INNER_DAMAGE_SCALE = 0.35D;
    public static final double AIRBORNE_INNER_KNOCKBACK_SCALE = 0.40D;

    /** Client seismic shake attenuation radii (blocks). */
    public static final double SLAM_SHAKE_RANGE = 28.0D;
    public static final double CRASH_SHAKE_RANGE = 22.0D;
    public static final double ROAR_SHAKE_RANGE = 20.0D;
    public static final double STEP_SHAKE_RANGE = 22.0D;

    /** Tactical phases owned by {@link MutantCombatGoal}. */
    public enum Phase {
        PRESS,
        CHARGE_WINDUP,
        CHARGE,
        RECOVER,
        WALL_STAGGER
    }

    /** Computed per-victim impact of a pseudogiant seismic slam. */
    public record SlamEffect(
            boolean affected,
            double damage,
            double horizontalKnockback,
            double verticalKnockback,
            int slownessTicks,
            int slownessAmplifier,
            boolean breakSprint,
            float concussionTrauma) {
        public static final SlamEffect NONE = new SlamEffect(false, 0.0D, 0.0D, 0.0D, 0, 0, false, 0.0F);
    }

    private PseudogiantRules() {}

    /** True when either low health or recent burst fire puts the giant in enrage. */
    public static boolean isEnraged(float healthFraction, int burstEnrageTicks) {
        return healthFraction <= ENRAGE_HEALTH_FRACTION || burstEnrageTicks > 0;
    }

    /** Combat pursuit speed multiplier. */
    public static double pursuitSpeed(boolean enraged) {
        return enraged ? ENRAGED_PRESS_SPEED : PRESS_SPEED;
    }

    /** Bull-charge speed multiplier. */
    public static double chargeSpeed(boolean enraged) {
        return enraged ? ENRAGED_CHARGE_SPEED : CHARGE_SPEED;
    }

    public static int chargeCooldown(boolean enraged) {
        return enraged ? ENRAGED_CHARGE_COOLDOWN_TICKS : CHARGE_COOLDOWN_TICKS;
    }

    public static int slamCooldown(boolean enraged) {
        return enraged ? ENRAGED_SLAM_COOLDOWN_TICKS : SLAM_COOLDOWN_TICKS;
    }

    /** True when the target is at a good range and elevation to start a juggernaut bull-charge. */
    public static boolean canStartCharge(double distance, double heightDiff, boolean visible, boolean enraged) {
        if (!visible || Math.abs(heightDiff) > CHARGE_MAX_DY) return false;
        double min = enraged ? ENRAGED_CHARGE_MIN_DIST : CHARGE_MIN_DIST;
        double max = enraged ? ENRAGED_CHARGE_MAX_DIST : CHARGE_MAX_DIST;
        return distance >= min && distance <= max;
    }

    /**
     * True when the pseudogiant should initiate a seismic slam: covers both close/mid
     * grounded targets and players perched on crates/vehicles (anti-cheese).
     */
    public static boolean canStartSlam(double horizontalDist, double heightDiff, boolean visible, boolean enraged) {
        if (!visible) return false;
        if (heightDiff < -SLAM_MAX_DY_DOWN || heightDiff > SLAM_MAX_DY_UP) return false;
        if (heightDiff >= 1.1D && horizontalDist <= SLAM_ELEVATED_TRIGGER_RANGE) {
            return true;
        }
        double range = enraged ? ENRAGED_SLAM_TRIGGER_RANGE : SLAM_TRIGGER_RANGE;
        return horizontalDist <= range;
    }

    /** Cylindrical check against the inner high-damage slam zone. */
    public static boolean inInnerSlam(double dx, double dy, double dz) {
        return dx * dx + dz * dz <= SLAM_INNER_RADIUS * SLAM_INNER_RADIUS
                && dy >= -SLAM_MAX_DY_DOWN && dy <= SLAM_MAX_DY_UP;
    }

    /** Cylindrical check against the full outer seismic shockwave zone. */
    public static boolean inOuterSlam(double dx, double dy, double dz) {
        return dx * dx + dz * dz <= SLAM_OUTER_RADIUS * SLAM_OUTER_RADIUS
                && dy >= -SLAM_MAX_DY_DOWN && dy <= SLAM_MAX_DY_UP;
    }

    /**
     * Computes exact damage, knockback, slowness, sprint break and concussion trauma
     * for a victim caught in the pseudogiant's seismic shockwave.
     *
     * <p>Grounded victims inside 7.5m take heavy damage, knockback, Slowness II and
     * strong concussion; grounded victims in the outer 7.5..15m ring lose sprint,
     * stumble (Slowness I) and suffer camera concussion. Jumping at the moment of
     * impact drastically mitigates inner-ring damage and avoids outer-ring stagger.</p>
     */
    public static SlamEffect evaluateSlam(double dx, double dy, double dz,
                                          double baseAttackDamage, boolean grounded) {
        if (!inOuterSlam(dx, dy, dz)) return SlamEffect.NONE;
        double dist = Math.hypot(dx, dz);
        if (dist <= SLAM_INNER_RADIUS) {
            double t = clamp(dist / SLAM_INNER_RADIUS, 0.0D, 1.0D);
            double fullDamage = baseAttackDamage * (1.55D - 0.65D * t);
            double fullHoriz = 1.38D - 0.45D * t;
            double fullVert = 0.58D - 0.16D * t;
            if (!grounded) {
                return new SlamEffect(
                        true,
                        fullDamage * AIRBORNE_INNER_DAMAGE_SCALE,
                        fullHoriz * AIRBORNE_INNER_KNOCKBACK_SCALE,
                        0.18D,
                        0,
                        0,
                        false,
                        (float) (0.28D * (1.0D - 0.5D * t)));
            }
            return new SlamEffect(
                    true,
                    fullDamage,
                    fullHoriz,
                    fullVert,
                    50, // 2.5s Slowness II
                    1,
                    true,
                    (float) clamp(0.95D - 0.30D * t, 0.45D, 1.0D));
        }
        // Outer seismic ring (7.5..15m): jumping completely clears the ground wave.
        if (!grounded) {
            return SlamEffect.NONE;
        }
        double outerT = clamp((dist - SLAM_INNER_RADIUS) / (SLAM_OUTER_RADIUS - SLAM_INNER_RADIUS), 0.0D, 1.0D);
        double damage = 0.0D;
        if (dist <= SLAM_DAMAGE_EDGE_RADIUS) {
            double dmgT = clamp((dist - SLAM_INNER_RADIUS) / (SLAM_DAMAGE_EDGE_RADIUS - SLAM_INNER_RADIUS), 0.0D, 1.0D);
            damage = baseAttackDamage * 0.55D * (1.0D - dmgT);
        }
        double horiz = 0.62D * (1.0D - 0.55D * outerT);
        double vert = 0.28D * (1.0D - 0.50D * outerT);
        int slowTicks = (int) Math.round(38.0D - 16.0D * outerT);
        float trauma = (float) clamp(0.55D * (1.0D - 0.65D * outerT), 0.15D, 0.60D);
        return new SlamEffect(true, damage, horiz, vert, slowTicks, 0, true, trauma);
    }

    /** True when the giant collided solidly mid-charge after building real momentum. */
    public static boolean shouldWallCrash(int chargeElapsedTicks, boolean horizontalCollision) {
        return horizontalCollision && chargeElapsedTicks >= CHARGE_MIN_CRASH_TICKS;
    }

    /** Damage multiplier applied when the giant takes damage in the given phase. */
    public static float incomingDamageScale(boolean wallStaggered) {
        return wallStaggered ? STAGGER_VULNERABILITY_MULTIPLIER : 1.0F;
    }

    /** Horizontal contact radius during a bull-charge trample. */
    public static double chargeTrampleReach(double mobWidth, double targetWidth) {
        return (mobWidth + targetWidth) * 0.5D + 0.85D;
    }

    /** Smooth distance attenuation [0..1] for client-side seismic camera rumble. */
    public static float shakeIntensity(double distance, double maxRange, float baseStrength) {
        if (distance < 0.0D || maxRange <= 0.0D || distance >= maxRange || baseStrength <= 0.0F) {
            return 0.0F;
        }
        double falloff = 1.0D - (distance / maxRange);
        return (float) clamp(falloff * falloff * baseStrength, 0.0D, 1.5D);
    }

    private static double clamp(double value, double min, double max) {
        return value < min ? min : (value > max ? max : value);
    }
}
