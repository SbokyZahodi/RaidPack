package com.example.examplemod.ai.awareness;

/** Shared threat priorities for physical mutants and human operators; no world access. */
public final class ThreatSelectionRules {
    public static final double CLOSE_RANGE = 8;
    public enum Signal { SIGHT, GUNSHOT, ALLY_HIT, DIRECT_HIT }
    public record Contact(boolean valid, boolean visible, boolean combatant, double distanceSqr) {
        public static final Contact NONE = new Contact(false, false, false, Double.POSITIVE_INFINITY);
    }
    private ThreatSelectionRules() {}

    public static boolean replace(Contact current, Contact candidate, boolean same, Signal signal) {
        if (!candidate.valid()) return false;
        boolean knownAttacker = signal == Signal.ALLY_HIT || signal == Signal.DIRECT_HIT;
        if (!candidate.visible() && !knownAttacker) return false;
        if (!current.valid() || same || signal == Signal.DIRECT_HIT) return true;
        // A nearby hostile human takes precedence over hunting prey or an unseen enemy.
        if (candidate.visible() && candidate.combatant() && candidate.distanceSqr() <= CLOSE_RANGE * CLOSE_RANGE
                && (!current.combatant() || !current.visible())) return true;
        if (knownAttacker && (!current.visible() || !current.combatant() && candidate.combatant())) return true;
        if (!candidate.visible()) return false; // Keep an immediate visible fight over a distant alarm.
        return !current.visible() || candidate.distanceSqr() < current.distanceSqr() * .49;
    }
}
