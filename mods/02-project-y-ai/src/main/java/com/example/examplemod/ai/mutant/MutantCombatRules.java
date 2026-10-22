package com.example.examplemod.ai.mutant;

/** Species balance and tactical decisions, independent of Minecraft world state. */
public final class MutantCombatRules {
    public static final double PURSUIT_RANGE = 192;
    public static final int THREAT_MEMORY_TICKS = 600;
    private MutantCombatRules() {}

    public static double baseSpeed(String kind) {
        return switch (kind) {
            case "boar" -> .32;
            case "flesh" -> .29;
            case "dog", "pseudodog" -> .38;
            case "snork" -> .34;
            case "krovosos" -> .36;
            case "chimera" -> .37;
            case "pseudogigant" -> .28;
            case "tushkan" -> .37;
            case "cat" -> .40;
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
}
