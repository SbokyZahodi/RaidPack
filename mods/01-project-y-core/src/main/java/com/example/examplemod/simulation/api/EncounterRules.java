package com.example.examplemod.simulation.api;

/** The same hostility and predator/prey rules are used by virtual and physical actors. */
public final class EncounterRules {
    private EncounterRules() {}
    public static boolean mutant(String template) { return template.startsWith("mutant_"); }
    public static boolean predator(String template) {
        return switch (template) {
            case "mutant_dog", "mutant_pseudodog", "mutant_cat", "mutant_snork",
                    "mutant_krovosos", "mutant_chimera" -> true;
            default -> false;
        };
    }
    public static double strength(String template) {
        return switch (template) {
            case "mutant_tushkan" -> 8;
            case "mutant_flesh" -> 18;
            case "mutant_cat" -> 25;
            case "mutant_dog" -> 35;
            case "mutant_boar" -> 55;
            case "mutant_pseudodog" -> 65;
            case "mutant_snork" -> 85;
            case "mutant_krovosos" -> 120;
            case "mutant_chimera" -> 220;
            case "mutant_pseudogigant" -> 400;
            default -> 40;
        };
    }
    public static boolean hunts(String hunter, String prey, double preyHealthFraction) {
        if (!predator(hunter) || !mutant(prey) || hunter.equals(prey)) return false;
        if ((hunter.equals("mutant_dog") || hunter.equals("mutant_pseudodog"))
                && (prey.equals("mutant_dog") || prey.equals("mutant_pseudodog"))) return false;
        return strength(hunter) > strength(prey) * Math.max(.1, Math.min(1, preyHealthFraction));
    }
    public static boolean attacks(String first, Faction firstFaction, String second,
                                  Faction secondFaction, double secondHealthFraction) {
        boolean a = mutant(first), b = mutant(second);
        if (!a && !b) return firstFaction.hostileTo(secondFaction);
        if (!a) return b;
        if (!b) return !first.equals("mutant_flesh");
        return hunts(first, second, secondHealthFraction);
    }
}
