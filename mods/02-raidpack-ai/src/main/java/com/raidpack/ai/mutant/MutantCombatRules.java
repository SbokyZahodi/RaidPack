package com.raidpack.ai.mutant;

/** Species balance and tactical decisions, independent of Minecraft world state. */
public final class MutantCombatRules {
    public static final double PURSUIT_RANGE = 192;
    public static final int THREAT_MEMORY_TICKS = 600;
    /** A visible threat inside this radius makes prey break and run. */
    public static final double FEAR_RANGE = 20;
    /** Panic fades once the danger is far away, or out of sight and no longer close. */
    public static final double FEAR_BREAK_RANGE = 30;
    public static final int FEAR_TICKS = 80;
    /** Kin that can see a stampede break with it. */
    public static final double PANIC_RADIUS = 24;
    /** Active recoil duration after stepping into or being struck by an anomaly. */
    public static final int ANOMALY_ESCAPE_TICKS = 60;
    /** Maximum standoff at an anomaly border before breaking off pursuit of a sheltered target. */
    public static final int ANOMALY_STANDOFF_TICKS = 80;
    /** Cooldown before re-aggroing a target that stayed inside an anomaly hazard. */
    public static final int ANOMALY_DISENGAGE_TICKS = 120;
    /** Pseudogiant ground shockwave inner lethal radius and vertical clearance. */
    public static final double SLAM_RADIUS = PseudogiantRules.SLAM_INNER_RADIUS;
    public static final double SLAM_MAX_DY_UP = PseudogiantRules.SLAM_MAX_DY_UP;
    public static final double SLAM_MAX_DY_DOWN = PseudogiantRules.SLAM_MAX_DY_DOWN;
    /** Maximum radius for wild mutants reacting to gunshots/screams/deaths. */
    public static final double NOISE_HEAR_RADIUS = 64.0D;
    /** Maximum range at which a visible shooter triggers immediate gunshot aggro. */
    public static final double NOISE_VISIBLE_AGGRO_RADIUS = 48.0D;
    /** Per-mutant cooldown between noise evaluations (prevents burst raycast storms). */
    public static final int NOISE_THROTTLE_TICKS = 10;
    static final float ATTACK_ACCELERATION = .60F;
    static final float ATTACK_BRAKING = .65F;
    private static final double MELEE_ADVANCE_LIMIT = 3.6;
    private static final double MELEE_CONTACT_BUFFER = .4;
    /** Default ground slip (0.6 * 0.91) used to estimate steady run speed in blocks/tick. */
    private static final double DEFAULT_GROUND_SCALE = 1.0D / (1.0D - 0.546D);

    public record LungeImpulse(double horizontal, double vertical) {}

    public record Point2D(double x, double z) {}

    private MutantCombatRules() {}

    public static double baseSpeed(String kind) {
        return switch (kind) {
            case "boar" -> .30;
            case "flesh" -> .27;
            case "dog" -> .30;
            case "pseudodog" -> .31;
            case "snork" -> .30;
            case "krovosos" -> .33;
            case "chimera" -> .32;
            case "pseudogigant" -> .28;
            case "tushkan" -> .29;
            case "cat" -> .31;
            default -> throw new IllegalArgumentException("Unknown mutant: " + kind);
        };
    }

    public static boolean canine(String kind) {
        return "dog".equals(kind) || "pseudodog".equals(kind);
    }

    public static boolean related(String first, String second) {
        return first.equals(second) || canine(first) && canine(second);
    }

    /** Finished paths and tactical changes bypass refresh throttling, but failed searches back off. */
    public static boolean refreshPath(int refreshCooldown, int retryCooldown, boolean pathDone,
                                      boolean modeChanged, double targetShiftSqr, boolean collision) {
        return retryCooldown == 0 && (pathDone || modeChanged
                || refreshCooldown == 0 && (targetShiftSqr >= 1 || collision));
    }

    /** Prey species never open a fight: their whole answer to a threat is flight. */
    public static boolean prey(String kind) {
        return "flesh".equals(kind);
    }

    /**
     * A running herd calms down once the danger is far away, or once it got out of
     * sight and is no longer right on top of the herd. Losing sight at close range
     * does not stop a stampede: prey keeps running into the treeline.
     */
    public static boolean panicEnds(double distanceSqr, boolean visible) {
        if (distanceSqr > FEAR_BREAK_RANGE * FEAR_BREAK_RANGE) return true;
        return !visible && distanceSqr > FEAR_RANGE * FEAR_RANGE;
    }

    /**
     * Advances a prey mutant's panic timer smoothly without 4-second halts while the
     * danger remains inside the hysteresis band (20..30m). Returns 0 once panic ends.
     */
    public static int stepFearTicks(int currentTicks, boolean dangerValid, double distanceSqr, boolean visible) {
        if (!dangerValid || panicEnds(distanceSqr, visible)) return 0;
        int next = currentTicks - 1;
        return next > 0 ? next : FEAR_TICKS;
    }

    /**
     * Cylinder/AABB melee reach: separates horizontal reach from vertical body overlap
     * so tall mutants (bloodsucker, pseudogiant) can hit a player on a 1.4-block crate
     * and tiny tushkans can still bite across a 1-block step.
     */
    public static boolean withinMeleeReach(double horizontalDistSqr, double reach,
                                           double mobMinY, double mobMaxY,
                                           double targetMinY, double targetMaxY) {
        if (horizontalDistSqr > reach * reach) return false;
        return targetMinY <= mobMaxY + 0.55D && mobMinY <= targetMaxY + 0.55D;
    }

    /** Cylindrical shockwave check for pseudogiant slam (no diagonal box inflation or upper-floor hits). */
    public static boolean inSlamShockwave(double dx, double dy, double dz) {
        return dx * dx + dz * dz <= SLAM_RADIUS * SLAM_RADIUS
                && dy >= -SLAM_MAX_DY_DOWN && dy <= SLAM_MAX_DY_UP;
    }

    /**
     * Distance-scaled leap velocity for snork, chimera and cat so close lunges (3.5m)
     * land on the target instead of overshooting 6m past it, and low ceilings flatten the arc.
     */
    public static LungeImpulse lungeImpulse(String kind, double distance, double heightDiff, boolean lowCeiling) {
        double minDist;
        double maxDist;
        double baseVy;
        double minVx;
        double maxVx;
        double dragSum;
        switch (kind) {
            case "cat" -> {
                minDist = 3.0D; maxDist = 6.0D; baseVy = 0.35D;
                minVx = 0.42D; maxVx = 0.78D; dragSum = 6.36D;
            }
            case "chimera" -> {
                minDist = 3.5D; maxDist = 12.0D; baseVy = lowCeiling ? 0.34D : 0.48D;
                minVx = 0.52D; maxVx = 1.20D; dragSum = lowCeiling ? 6.20D : 7.65D;
            }
            case "snork" -> {
                minDist = 3.2D; maxDist = 10.0D; baseVy = lowCeiling ? 0.32D : 0.44D;
                minVx = 0.48D; maxVx = 0.96D; dragSum = lowCeiling ? 5.95D : 7.15D;
            }
            default -> {
                return null;
            }
        }
        if (distance < minDist || distance > maxDist || Math.abs(heightDiff) > 3.0D) return null;
        double vy = baseVy;
        if (!lowCeiling && heightDiff > 0.5D) {
            vy = Math.min(0.60D, vy + Math.min(0.12D, heightDiff * 0.08D));
        }
        double targetTravel = Math.max(2.4D, distance + 0.35D);
        double vx = Math.max(minVx, Math.min(maxVx, targetTravel / dragSum));
        return new LungeImpulse(vx, vy);
    }

    /**
     * Effective passive detection radius for a mutant based on species senses, facing angle,
     * target posture/sprinting, lighting/weather visibility and alert state.
     * Blind dogs rely on shorter proximity/sound cues rather than 40m eagle eyes.
     */
    public static double sightRange(String kind, double angleDegrees, boolean crouching, boolean prone,
                                    boolean sprinting, double envVisibility, boolean alert) {
        double base = switch (kind) {
            case "dog" -> 22.0D;
            case "tushkan" -> 24.0D;
            case "flesh" -> FEAR_RANGE;
            case "boar", "cat", "snork" -> 34.0D;
            default -> 40.0D;
        };
        double angle = Math.abs(angleDegrees);
        double frontHalf = alert ? 115.0D : 85.0D;
        double fovScale;
        if (angle <= frontHalf) {
            fovScale = 1.0D;
        } else if (angle <= 135.0D) {
            fovScale = alert ? 0.85D : 0.72D;
        } else {
            // Directly behind: still senses close presence and loud sprinting, but allows crouching stealth.
            fovScale = sprinting ? 0.55D : (alert ? 0.50D : 0.35D);
        }
        double postureScale;
        if (prone) {
            postureScale = 0.50D;
        } else if (crouching) {
            postureScale = 0.68D;
        } else if (sprinting) {
            // Sprinting loudly alerts even blind dogs from farther away.
            postureScale = "dog".equals(kind) ? 1.45D : 1.20D;
        } else {
            postureScale = 1.0D;
        }
        double clampedEnv = Math.max(0.42D, Math.min(1.0D, envVisibility));
        double envScale = 0.70D + 0.30D * clampedEnv;
        double alertScale = alert ? 1.15D : 1.0D;
        return Math.min(40.0D, Math.max(4.0D, base * fovScale * postureScale * envScale * alertScale));
    }

    /** Duration (ticks) a mutant spends moving to and checking an unseen gunshot/noise location. */
    public static int investigateTicks(double distance) {
        double clamped = Math.max(0.0D, Math.min(NOISE_HEAR_RADIUS, distance));
        return (int) Math.round(140.0D + clamped * 2.5D);
    }

    /** Support includes this flesh; losses and sustained wounds can break a small herd. */
    public static boolean fleshFlees(float healthFraction, int support, boolean underPressure) {
        return healthFraction < .35F || support < 2 && healthFraction < .75F
                || underPressure && (support < 2 || support < 3 && healthFraction < .65F);
    }

    public static double approachOffset(double distance) {
        return Math.min(3, Math.max(0, distance - 3) * .35);
    }

    public static boolean inPursuitRange(double distanceSqr) {
        return distanceSqr <= PURSUIT_RANGE * PURSUIT_RANGE;
    }

    public static int threatMemory(int remaining, boolean visible) {
        return visible ? THREAT_MEMORY_TICKS : Math.max(0, remaining - 1);
    }

    public static boolean canCharge(double distance, double heightDifference, boolean visible) {
        return visible && distance >= 4 && distance <= 16 && Math.abs(heightDifference) <= 2;
    }

    public static boolean canPackFlank(String kind) {
        return canine(kind) || "tushkan".equals(kind) || "snork".equals(kind) || "cat".equals(kind);
    }

    /** Steady planar pursuit speed (blocks/tick) on normal ground for intercept math. */
    public static double expectedRunSpeedPerTick(String kind, double speedMultiplier) {
        double base = baseSpeed(kind);
        return base * base * speedMultiplier * DEFAULT_GROUND_SCALE;
    }

    /** Base edge-to-edge melee reach bonus per species before running lead or impact forgiveness. */
    static double baseMeleeExtra(String kind) {
        return switch (kind) {
            case "tushkan" -> 0.55D;
            case "dog", "cat", "snork" -> 0.72D;
            case "boar", "flesh" -> 0.75D;
            case "pseudodog", "krovosos" -> 0.78D;
            case "chimera" -> 0.85D;
            case "pseudogigant" -> 1.05D;
            default -> 0.70D;
        };
    }

    /** Horizontal trigger reach; running predators initiate slightly earlier so contact lands on arrival. */
    public static double meleeTriggerReach(String kind, double mobWidth, double targetWidth, boolean closingFast) {
        return (mobWidth + targetWidth) * 0.5D + baseMeleeExtra(kind) + (closingFast ? 0.32D : 0.0D);
    }

    /** Horizontal contact reach at impact: forgiving enough to prevent 5cm strafe whiffs without ghost hits. */
    public static double meleeImpactReach(String kind, double mobWidth, double targetWidth) {
        return (mobWidth + targetWidth) * 0.5D + baseMeleeExtra(kind) + 0.42D;
    }

    /** Mid-air / landing contact radius for snork, chimera and cat pounces. */
    public static double pounceReach(double mobWidth, double targetWidth) {
        return (mobWidth + targetWidth) * 0.5D + 0.90D;
    }

    /** Maximum yaw tracking rate (degrees/tick) during early-to-mid attack windup. */
    public static float attackTrackTurnDegrees(String kind) {
        return switch (kind) {
            case "pseudogigant" -> 20.0F;
            case "boar", "flesh" -> 22.0F;
            case "chimera" -> 30.0F;
            case "snork", "dog", "pseudodog" -> 34.0F;
            case "krovosos", "cat", "tushkan" -> 40.0F;
            default -> 28.0F;
        };
    }

    /** Final ticks before impact where strike heading locks (physical commitment). */
    public static int attackCommitTicks(String kind, boolean runningAttack) {
        boolean heavy = "pseudogigant".equals(kind) || "boar".equals(kind) || "flesh".equals(kind);
        if (runningAttack) return heavy ? 2 : 1;
        return heavy ? 3 : 2;
    }

    /** A committed attack covers the 60-degree arc on either side of its initial heading. */
    static boolean inMeleeArc(double forward, double horizontalDistanceSqr) {
        return forward >= 0 && forward * forward >= horizontalDistanceSqr * .25;
    }

    /**
     * Species-aware strike arc with point-blank body-overlap grace: sweeping claw
     * attacks cover ±75 deg, biting/goring attacks cover ±65 deg, and torso-to-torso
     * overlap prevents grazing misses when entities pass shoulder-to-shoulder.
     */
    public static boolean inMeleeArc(String kind, double forward, double horizontalDistanceSqr, double pointBlankRadius) {
        if (horizontalDistanceSqr <= pointBlankRadius * pointBlankRadius) {
            return forward >= -0.20D * Math.sqrt(Math.max(0.0D, horizontalDistanceSqr));
        }
        if (forward < 0.0D) return false;
        double minCosSqr = switch (kind) {
            case "snork", "krovosos", "chimera", "cat", "pseudogigant" -> 0.067D; // cos^2(75 deg)
            default -> 0.1786D; // cos^2(65 deg)
        };
        return forward * forward >= horizontalDistanceSqr * minCosSqr;
    }

    /** The windup can carry a few steps forward, stopping short of overshooting the target. */
    static double meleeAdvance(double forwardGap, double travelled, double reach, double movementSpeed) {
        double room = Math.min(MELEE_ADVANCE_LIMIT - Math.max(0, travelled),
                forwardGap - (reach - MELEE_CONTACT_BUFFER));
        return Math.max(0, Math.min(room, Math.min(.38, movementSpeed * 1.15)));
    }

    /**
     * Forward drive during a running attack: matches a retreating/strafing prey's
     * forward velocity component while closing any remaining gap into strike range,
     * easing down only when the target is stationary right at torso contact.
     */
    public static double runningAttackAdvance(double forwardGap, double targetForwardVel,
                                              double impactReach, double runSpeedPerTick) {
        double desiredGap = Math.max(0.50D, impactReach - 0.95D);
        double room = forwardGap - desiredGap;
        double matchVel = Math.max(0.0D, targetForwardVel);
        double closeStep = room > 0.0D ? Math.max(0.08D, room * 0.75D) : 0.0D;
        double desired = matchVel + closeStep;
        if (desired <= 0.01D) return 0.0D;
        return Math.min(runSpeedPerTick * 1.08D, desired);
    }

    /**
     * Predictive 2D intercept point against a moving/strafing prey so predators cut
     * the inside chord instead of endlessly trailing behind a circling player.
     */
    public static Point2D interceptPoint(double mobX, double mobZ, double targetX, double targetZ,
                                         double targetVx, double targetVz, double mobSpeedPerTick,
                                         double maxLeadTicks, double leadScale) {
        double rx = targetX - mobX;
        double rz = targetZ - mobZ;
        double dist = Math.hypot(rx, rz);
        double targetSpeed = Math.hypot(targetVx, targetVz);
        if (dist < 0.25D || targetSpeed < 0.025D || maxLeadTicks <= 0.0D || leadScale <= 0.0D) {
            return new Point2D(targetX, targetZ);
        }
        double speed = Math.max(0.20D, mobSpeedPerTick);
        double a = targetVx * targetVx + targetVz * targetVz - speed * speed;
        double b = 2.0D * (rx * targetVx + rz * targetVz);
        double c = rx * rx + rz * rz;
        double t;
        if (Math.abs(a) < 1.0E-5D) {
            t = b < -1.0E-5D ? (-c / b) : (dist / speed);
        } else {
            double disc = b * b - 4.0D * a * c;
            if (disc >= 0.0D) {
                double root = Math.sqrt(disc);
                double t1 = (-b - root) / (2.0D * a);
                double t2 = (-b + root) / (2.0D * a);
                if (t1 > 0.0D && t2 > 0.0D) t = Math.min(t1, t2);
                else if (t1 > 0.0D) t = t1;
                else if (t2 > 0.0D) t = t2;
                else t = dist / speed;
            } else {
                t = dist / speed;
            }
        }
        // If prey is running directly toward the predator, shorten lead so we never aim behind ourselves.
        double closingDot = (rx * targetVx + rz * targetVz) / (dist * targetSpeed);
        if (closingDot < -0.5D) {
            t = Math.min(t, dist / (speed + targetSpeed));
        }
        double leadTicks = Math.max(0.0D, Math.min(maxLeadTicks, t)) * leadScale;
        double leadX = targetVx * leadTicks;
        double leadZ = targetVz * leadTicks;
        double leadLen = Math.hypot(leadX, leadZ);
        double maxOffset = Math.min(dist * 0.85D, 4.5D);
        if (leadLen > maxOffset && leadLen > 1.0E-5D) {
            double clampScale = maxOffset / leadLen;
            leadX *= clampScale;
            leadZ *= clampScale;
        }
        return new Point2D(targetX + leadX, targetZ + leadZ);
    }

    /** Exact Minecraft vertical flight ticks for a ballistic lunge impulse. */
    public static double lungeAirTicks(double vy, double heightDiff) {
        double y = 0.0D;
        double v = vy;
        for (int tick = 1; tick <= 24; tick++) {
            double prevY = y;
            y += v;
            v = (v - 0.08D) * 0.98D;
            if (v < 0.0D && y <= heightDiff) {
                double denom = Math.max(1.0E-4D, prevY - y);
                double frac = Math.max(0.0D, Math.min(1.0D, (prevY - heightDiff) / denom));
                return (tick - 1) + frac;
            }
        }
        return 10.0D;
    }

    /** Predicted landing aim point for snork, chimera and cat leaps. */
    public static Point2D lungeAimPoint(double mobX, double mobZ, double targetX, double targetZ,
                                        double targetVx, double targetVz, double airTicks, double leadScale) {
        double dist = Math.hypot(targetX - mobX, targetZ - mobZ);
        double targetSpeed = Math.hypot(targetVx, targetVz);
        if (dist < 0.5D || targetSpeed < 0.03D) return new Point2D(targetX, targetZ);
        double leadTicks = Math.max(0.0D, Math.min(14.0D, airTicks)) * leadScale;
        double leadX = targetVx * leadTicks;
        double leadZ = targetVz * leadTicks;
        double leadLen = Math.hypot(leadX, leadZ);
        double maxOffset = Math.min(dist * 0.85D, 3.8D);
        if (leadLen > maxOffset && leadLen > 1.0E-5D) {
            double clampScale = maxOffset / leadLen;
            leadX *= clampScale;
            leadZ *= clampScale;
        }
        return new Point2D(targetX + leadX, targetZ + leadZ);
    }

    /**
     * Velocity-aware pack pincer waypoint: slot 0 intercepts directly (returns null),
     * while wingmen cut off the prey's strafe direction from alternating flanks so
     * multiple predators surround instead of stacking into a single conga line.
     */
    public static Point2D packCutoffPoint(double mobX, double mobZ, double targetX, double targetZ,
                                          double targetVx, double targetVz, int slot, boolean swarm) {
        if (slot <= 0) return null;
        double dx = mobX - targetX;
        double dz = mobZ - targetZ;
        double dist = Math.hypot(dx, dz);
        double minClose = swarm ? 2.0D : 2.3D;
        if (dist <= minClose || dist < 1.0E-4D) return null;
        double offset = approachOffset(dist) * (swarm ? 0.65D : 1.0D);
        if (offset < 0.30D) return null;
        double side = (slot & 1) == 1 ? 1.0D : -1.0D;
        double targetSpeed = Math.hypot(targetVx, targetVz);
        if (targetSpeed >= 0.06D) {
            double ux = targetVx / targetSpeed;
            double uz = targetVz / targetSpeed;
            double px = -uz;
            double pz = ux;
            double ahead = Math.min(4.2D, targetSpeed * Math.min(14.0D, dist / 0.28D));
            double lateral = side * offset * 0.75D;
            return new Point2D(targetX + ux * ahead + px * lateral, targetZ + uz * ahead + pz * lateral);
        }
        double tx = -dz / dist;
        double tz = dx / dist;
        return new Point2D(targetX + tx * side * offset, targetZ + tz * side * offset);
    }

    /** Passive sight and distant noise do not pull wild fauna into anomaly zones. */
    public static boolean allowSightTarget(boolean targetInHazard) {
        return !targetInHazard;
    }

    /** Break off pursuit once prey stays sheltered inside an anomaly, faster if taking fire. */
    public static boolean shouldBreakHazardPursuit(int standoffTicks, boolean targetInHazard, boolean underPressure) {
        if (!targetInHazard) return false;
        return standoffTicks >= ANOMALY_STANDOFF_TICKS || (underPressure && standoffTicks >= 30);
    }

    /** Leaps and boar charges require both a clear lane and a target outside anomaly hazards. */
    public static boolean allowSpecialAdvance(boolean targetInHazard, boolean laneCrossesHazard) {
        return !targetInHazard && !laneCrossesHazard;
    }

    /** Melee windup step never carries a mutant over an anomaly threshold. */
    public static boolean allowMeleeStep(boolean stepInHazard) {
        return !stepInHazard;
    }
}
