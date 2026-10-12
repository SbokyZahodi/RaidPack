package com.example.examplemod.ai.mutant;

/** Species balance and tactical decisions, independent of Minecraft world state. */
public final class MutantCombatRules {
    private MutantCombatRules() {}

    public static double baseSpeed(String kind) {
        return switch (kind) {
            case "boar" -> .32;
            case "flesh" -> .29;
            case "dog", "pseudodog" -> .38;
            case "snork" -> .34;
            case "krovosos" -> .36;
            case "chimera" -> .37;
            case "pseudogigant" -> .25;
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

    /** Support includes this flesh; losses and sustained wounds can break a small herd. */
    public static boolean fleshFlees(float healthFraction, int support, boolean underPressure) {
        return healthFraction < .35F || support < 2 && healthFraction < .75F
                || underPressure && (support < 2 || support < 3 && healthFraction < .65F);
    }

    /** Stable slots spread the pack over the full circle; strikes happen in staggered windows. */
    public static double flankAngle(int slot, int count) {
        return Math.PI * 2 * slot / Math.max(1, count);
    }

    public static boolean canineStrikes(int tick, int slot, int count) {
        return count <= 1 || Math.floorMod(tick - slot * 12, 80) < 32;
    }

    public static boolean canCharge(double distance, double heightDifference, boolean visible) {
        return visible && distance >= 4 && distance <= 16 && Math.abs(heightDifference) <= 2;
    }
}
