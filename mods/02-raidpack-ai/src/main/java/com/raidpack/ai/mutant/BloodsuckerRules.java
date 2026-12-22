package com.raidpack.ai.mutant;

/**
 * Pure-Java bloodsucker hunting tactics, optical-camouflage state curves and
 * perception stealth math. Independent of Minecraft runtime types so offline
 * tests verify every transition, flanking geometry and shimmer curve directly.
 */
public final class BloodsuckerRules {
    /** Synced cloak presentation modes (packed in one byte). */
    public static final byte CLOAK_VISIBLE = 0;
    public static final byte CLOAK_STALKING = 1;
    public static final byte CLOAK_AMBUSH = 2;
    public static final byte CLOAK_DISRUPTED = 3;

    /** Maximum continuous stealth duration before optical fatigue forces a brief reveal. */
    public static final int MAX_CLOAK_TICKS = 320;
    /** Cooldown after optical fatigue reveal. */
    public static final int FATIGUE_COOLDOWN_TICKS = 35;
    /** Cooldown after an intentional ambush reveal before re-cloaking on breakaway. */
    public static final int AMBUSH_COOLDOWN_TICKS = 22;
    /** Cooldown after gunfire shatters active camouflage (rewards spotting/spraying). */
    public static final int DISRUPT_COOLDOWN_TICKS = 65;
    /** Minimum and maximum duration of a post-strike lateral breakaway. */
    public static final int DISENGAGE_MIN_TICKS = 14;
    public static final int DISENGAGE_MAX_TICKS = 32;
    /** Maximum ticks spent sprinting in an ambush reveal before resetting tactics. */
    public static final int AMBUSH_TIMEOUT_TICKS = 40;
    /** Burst damage taken in a short window while exposed that triggers immediate breakaway. */
    public static final float BURST_DISENGAGE_DAMAGE = 22.0F;
    public static final int BURST_WINDOW_TICKS = 32;

    /** Range thresholds (blocks). */
    public static final double RECLOAK_VISIBLE_DIST = 3.5D;
    public static final double RECLOAK_OCCLUDED_DIST = 2.5D;
    public static final double AMBUSH_REVEAL_DIST = 3.2D;
    public static final double AMBUSH_FRONT_REVEAL_DIST = 3.8D;
    public static final double STALK_BREATH_RANGE = 18.0D;
    public static final double FLANK_MIN_DIST = 3.4D;
    public static final double FLANK_MAX_DIST = 28.0D;
    public static final double DISENGAGE_DISTANCE = 11.5D;

    /** Movement speed multipliers for each hunting phase (paired with base 0.33 => ~8.5-9.7 b/s). */
    public static final double STALK_FLANK_SPEED = 1.78D;
    public static final double STALK_REAR_SPEED = 1.90D;
    public static final double AMBUSH_LUNGE_SPEED = 2.02D;
    public static final double DISENGAGE_SPEED = 1.95D;
    public static final double EXPOSED_RUSH_SPEED = 1.82D;

    /** Tactical hunting phases owned by {@link MutantCombatGoal}. */
    public enum Phase {
        STALK,
        AMBUSH,
        DISENGAGE,
        EXPOSED
    }

    /** 2D horizontal waypoint computed purely from coordinates and look vectors. */
    public record Point2D(double x, double z) {}

    private BloodsuckerRules() {}

    /**
     * True when the bloodsucker may activate optical camouflage: no cooldown left,
     * not mid-swing, and either far enough from the prey or out of direct sight.
     */
    public static boolean canEnterCloak(int cloakCooldown, boolean attacking, double distance,
                                        boolean targetVisible, boolean targetInHazard) {
        if (cloakCooldown > 0 || attacking || targetInHazard) return false;
        if (!targetVisible) return distance >= RECLOAK_OCCLUDED_DIST;
        return distance >= RECLOAK_VISIBLE_DIST;
    }

    /**
     * True when a cloaked bloodsucker has closed into predatory strike range and
     * should snap visible with a roar/lunge rather than hitting completely unseen.
     */
    public static boolean shouldAmbushReveal(double distance, boolean targetVisible, double frontDot) {
        if (!targetVisible) return false;
        double threshold = frontDot > 0.45D ? AMBUSH_FRONT_REVEAL_DIST : AMBUSH_REVEAL_DIST;
        return distance <= threshold;
    }

    /**
     * Cosine of the angle between the target's horizontal gaze and the vector from
     * target to bloodsucker (+1 = directly in front of the player's crosshair,
     * 0 = side flank, -1 = directly behind the player's back).
     */
    public static double targetFrontDot(double targetX, double targetZ, double targetLookX, double targetLookZ,
                                        double mobX, double mobZ) {
        double lookLen = Math.hypot(targetLookX, targetLookZ);
        double toMobX = mobX - targetX;
        double toMobZ = mobZ - targetZ;
        double mobLen = Math.hypot(toMobX, toMobZ);
        if (lookLen < 1.0E-5D || mobLen < 1.0E-5D) return 0.0D;
        return clamp((targetLookX * toMobX + targetLookZ * toMobZ) / (lookLen * mobLen), -1.0D, 1.0D);
    }

    /**
     * Curved flanking waypoint around the prey's blind spot.
     *
     * <p>When inside the prey's frontal cone, peels aggressively around {@code flankSide}
     * to slip out of the crosshair; once beside the prey, tightens around the rear flank;
     * once behind the prey (and not yielding to a brawling packmate), dives straight in.</p>
     */
    public static Point2D flankWaypoint(double mobX, double mobZ, double targetX, double targetZ,
                                        double targetLookX, double targetLookZ, int flankSide,
                                        boolean kinPressingClose) {
        double dx = mobX - targetX;
        double dz = mobZ - targetZ;
        double dist = Math.hypot(dx, dz);
        if (dist <= FLANK_MIN_DIST || dist > FLANK_MAX_DIST) {
            return new Point2D(targetX, targetZ);
        }
        double side = flankSide >= 0 ? 1.0D : -1.0D;
        double frontDot = targetFrontDot(targetX, targetZ, targetLookX, targetLookZ, mobX, mobZ);
        double baseAngle = Math.atan2(dz, dx);

        // Already behind the target's gaze: dive directly unless holding a pincer orbit for a kin.
        if (frontDot < -0.25D && !kinPressingClose) {
            return new Point2D(targetX, targetZ);
        }

        double stepRad;
        double radius;
        if (kinPressingClose) {
            stepRad = side * 0.85D;
            radius = clamp(dist * 0.80D, 5.0D, 9.0D);
        } else if (frontDot > 0.25D) {
            // Directly inside target's sight cone: cut sharply around the flank while closing fast.
            stepRad = side * (0.80D + 0.28D * clamp((frontDot - 0.25D) / 0.75D, 0.0D, 1.0D));
            radius = clamp(dist * 0.66D, 3.4D, 10.5D);
        } else {
            // Side flank: aggressive spiral behind the target's shoulder.
            stepRad = side * 0.48D;
            radius = clamp(dist * 0.54D, 2.4D, 7.5D);
        }
        double angle = baseAngle + stepRad;
        return new Point2D(targetX + Math.cos(angle) * radius, targetZ + Math.sin(angle) * radius);
    }

    /**
     * Diagonal lateral breakaway point after a strike or burst of gunfire.
     * Biases perpendicular and away from the prey's aim line so the bloodsucker
     * darts off-screen before re-engaging optical camouflage.
     */
    public static Point2D disengageWaypoint(double mobX, double mobZ, double targetX, double targetZ,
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
        double dirX = awayX * 0.68D + perpX * 0.73D;
        double dirZ = awayZ * 0.68D + perpZ * 0.73D;
        double dirLen = Math.hypot(dirX, dirZ);
        if (dirLen > 1.0E-5D) {
            dirX /= dirLen;
            dirZ /= dirLen;
        }
        return new Point2D(mobX + dirX * DISENGAGE_DISTANCE, mobZ + dirZ * DISENGAGE_DISTANCE);
    }

    /**
     * Evasive zig-zag weave used when optical cloak has been shattered by gunfire
     * at mid-range, preventing a sluggish straight-line jog into automatic fire.
     */
    public static Point2D evadeWeaveWaypoint(double mobX, double mobZ, double targetX, double targetZ,
                                             long gameTime, int entitySalt) {
        double toX = targetX - mobX;
        double toZ = targetZ - mobZ;
        double dist = Math.hypot(toX, toZ);
        if (dist <= 4.5D || dist > 22.0D) {
            return new Point2D(targetX, targetZ);
        }
        double dirX = toX / dist;
        double dirZ = toZ / dist;
        double perpX = -dirZ;
        double perpZ = dirX;
        double wave = Math.sin((gameTime + entitySalt * 7L) * 0.28D);
        double lateral = wave * Math.min(2.6D, (dist - 4.0D) * 0.35D);
        double forward = Math.min(dist, 6.0D);
        return new Point2D(mobX + dirX * forward + perpX * lateral,
                mobZ + dirZ * forward + perpZ * lateral);
    }

    /**
     * Decides whether a disrupted (exposed) bloodsucker should rush straight into a
     * close counter-strike instead of weaving evasively.
     */
    public static boolean shouldCounterRush(double distance, float healthFraction) {
        return distance <= 6.5D && healthFraction > 0.35F;
    }

    /** Advances client-side optical camouflage amount [0..1] smoothly per tick. */
    public static float stepCloak(float current, byte cloakState) {
        float target = cloakState == CLOAK_STALKING ? 1.0F : 0.0F;
        float rate = switch (cloakState) {
            case CLOAK_STALKING -> 0.135F;   // ~0.37s fast organic vanish wave
            case CLOAK_AMBUSH -> 0.24F;      // ~0.21s sudden predatory materialization
            case CLOAK_DISRUPTED -> 0.30F;   // ~0.17s gunfire shatter reveal
            default -> 0.16F;                // ~0.31s smooth idle/fatigue reveal
        };
        if (current < target) return Math.min(target, current + rate);
        if (current > target) return Math.max(target, current - rate);
        return current;
    }

    /** True once the cloak has fully closed and the bloodsucker must draw zero pixels. */
    public static boolean isFullyInvisible(float cloakAmount, float glitch) {
        return cloakAmount >= 0.985F && glitch <= 0.015F;
    }

    /** True only while dissolving into/out of stealth or glitching from gunfire. */
    public static boolean isTransitioning(float cloakAmount, float glitch) {
        return (cloakAmount > 0.005F && cloakAmount < 0.985F) || glitch > 0.015F;
    }

    /** Decays the optical disruption glitch spike [0..1] each client tick. */
    public static float stepGlitch(float current) {
        float next = current * 0.74F;
        return next < 0.015F ? 0.0F : next;
    }

    /** True while the entity is solid enough to cast an Oculus shadow-map silhouette. */
    public static boolean castsShadow(float cloakAmount) {
        return cloakAmount < 0.35F;
    }

    /** Ground blob shadow scale factor [0..1], fading smoothly to zero as cloak engages. */
    public static float shadowScale(float cloakAmount) {
        return (float) clamp(1.0D - cloakAmount * 1.85D, 0.0D, 1.0D);
    }

    /**
     * Deterministic opposite flank sides for a pair/pack so bloodsuckers pincer from
     * both flanks instead of randomly overlapping on the same side.
     */
    public static int packFlankSide(int slot, int packSize, int soloSide, int packParity) {
        if (packSize >= 2) {
            int parity = packParity >= 0 ? 1 : -1;
            return ((slot & 1) == 0 ? 1 : -1) * parity;
        }
        return soloSide >= 0 ? 1 : -1;
    }

    /**
     * True when a human NPC can maintain direct live visual lock/aim on a bloodsucker.
     * Fully cloaked bloodsuckers break live visual tracking at all distances.
     */
    public static boolean npcCanTrackVisually(float cloakAmount) {
        return cloakAmount < 0.65F;
    }

    /**
     * Visual detection multiplier [0..1] for human NPCs scanning a cloaked bloodsucker.
     * Fully cloaked bloodsuckers are invisible to human sight except right on top of them.
     */
    public static double npcVisibilityScale(float cloakAmount, double distance, boolean fastMoving) {
        if (cloakAmount <= 0.15F) return 1.0D;
        double maxCloakDetectDist = fastMoving ? 8.5D : 5.5D;
        if (cloakAmount >= 0.65F && distance > maxCloakDetectDist) return 0.0D;
        double stealthFloor = fastMoving ? 0.24D : 0.12D;
        double distFactor = clamp(1.0D - (distance / maxCloakDetectDist), 0.0D, 1.0D);
        double cloakedScale = stealthFloor * (0.30D + 0.70D * distFactor);
        double t = clamp((cloakAmount - 0.15D) / 0.70D, 0.0D, 1.0D);
        return 1.0D + (cloakedScale - 1.0D) * t;
    }

    private static double clamp(double value, double min, double max) {
        return value < min ? min : (value > max ? max : value);
    }
}
