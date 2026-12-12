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
    static final float ATTACK_ACCELERATION = .55F;
    static final float ATTACK_BRAKING = .65F;
    private static final double MELEE_ADVANCE_LIMIT = 3.6;
    private static final double MELEE_CONTACT_BUFFER = .4;
    private MutantCombatRules() {}

    public static double baseSpeed(String kind) {
        return switch (kind) {
            case "boar" -> .30;
            case "flesh" -> .27;
            case "dog" -> .30;
            case "pseudodog" -> .31;
            case "snork" -> .30;
            case "krovosos" -> .31;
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

    /** A committed attack covers the 60-degree arc on either side of its initial heading. */
    static boolean inMeleeArc(double forward, double horizontalDistanceSqr) {
        return forward >= 0 && forward * forward >= horizontalDistanceSqr * .25;
    }

    /** The windup can carry a few steps forward, stopping short of overshooting the target. */
    static double meleeAdvance(double forwardGap, double travelled, double reach, double movementSpeed) {
        double room = Math.min(MELEE_ADVANCE_LIMIT - Math.max(0, travelled),
                forwardGap - (reach - MELEE_CONTACT_BUFFER));
        return Math.max(0, Math.min(room, Math.min(.38, movementSpeed * 1.15)));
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
