package com.raidpack.infection;

/**
 * Pure-Java physical debuff rules for internal contamination and drug toxicity:
 * movement slowdown, arm sluggishness, stamina/hunger exhaustion and critical
 * sprint collapse. Never touches client state.
 */
public final class ContaminationConsequencesRules {
    public static final int INFECTION_ONSET = InfectionLevels.DAMAGE_THRESHOLD;
    public static final int TOXICITY_ONSET = 250;
    public static final int INFECTION_SPRINT_BLOCK = 750;
    public static final int TOXICITY_SPRINT_BLOCK = ToxicityRules.CRITICAL_THRESHOLD;
    public static final float MAX_SPEED_PENALTY = 0.28F;
    public static final float MAX_ATTACK_SPEED_PENALTY = 0.22F;
    public static final float MAX_EXHAUSTION_PER_SECOND = 0.22F;

    private ContaminationConsequencesRules() {
    }

    /** Movement slowdown fraction in [0, MAX_SPEED_PENALTY]. */
    public static float speedPenalty(InfectionLevels levels, int toxicity) {
        if (levels == null) {
            levels = InfectionLevels.zero();
        }
        float bio = ramp(levels.bio(), INFECTION_ONSET, InfectionLevels.MAX_VALUE) * 0.18F;
        float rad = ramp(levels.radiation(), INFECTION_ONSET, InfectionLevels.MAX_VALUE) * 0.16F;
        float therm = ramp(levels.thermal(), INFECTION_ONSET, InfectionLevels.MAX_VALUE) * 0.14F;
        float psi = ramp(levels.psi(), INFECTION_ONSET, InfectionLevels.MAX_VALUE) * 0.12F;
        float tox = ramp(ToxicityRules.clamp(toxicity), TOXICITY_ONSET, ToxicityRules.MAX_VALUE) * 0.24F;

        float strongest = Math.max(Math.max(bio, rad), Math.max(Math.max(therm, psi), tox));
        float rest = (bio + rad + therm + psi + tox) - strongest;
        return Math.min(MAX_SPEED_PENALTY, strongest + rest * 0.35F);
    }

    /** Attack/handling speed slowdown fraction in [0, MAX_ATTACK_SPEED_PENALTY]. */
    public static float attackSpeedPenalty(InfectionLevels levels, int toxicity) {
        if (levels == null) {
            levels = InfectionLevels.zero();
        }
        float bio = ramp(levels.bio(), 350, InfectionLevels.MAX_VALUE) * 0.16F;
        float rad = ramp(levels.radiation(), 350, InfectionLevels.MAX_VALUE) * 0.15F;
        float therm = ramp(levels.thermal(), 350, InfectionLevels.MAX_VALUE) * 0.14F;
        float psi = ramp(levels.psi(), 350, InfectionLevels.MAX_VALUE) * 0.17F;
        float tox = ramp(ToxicityRules.clamp(toxicity), 350, ToxicityRules.MAX_VALUE) * 0.20F;

        float strongest = Math.max(Math.max(bio, rad), Math.max(Math.max(therm, psi), tox));
        float rest = (bio + rad + therm + psi + tox) - strongest;
        return Math.min(MAX_ATTACK_SPEED_PENALTY, strongest + rest * 0.30F);
    }

    /** Critical exhaustion prevents maintaining a full sprint until treated. */
    public static boolean blocksSprint(InfectionLevels levels, int toxicity) {
        if (levels != null && levels.symptomSeverity() >= INFECTION_SPRINT_BLOCK) {
            return true;
        }
        return ToxicityRules.clamp(toxicity) >= TOXICITY_SPRINT_BLOCK;
    }

    /** Vanilla food exhaustion added per server tick (20 TPS) from bodily strain. */
    public static float foodExhaustionPerTick(InfectionLevels levels, int toxicity) {
        if (levels == null) {
            levels = InfectionLevels.zero();
        }
        float therm = ramp(levels.thermal(), INFECTION_ONSET, InfectionLevels.MAX_VALUE) * 0.14F;
        float bio = ramp(levels.bio(), INFECTION_ONSET, InfectionLevels.MAX_VALUE) * 0.09F;
        float rad = ramp(levels.radiation(), INFECTION_ONSET, InfectionLevels.MAX_VALUE) * 0.07F;
        float psi = ramp(levels.psi(), INFECTION_ONSET, InfectionLevels.MAX_VALUE) * 0.04F;
        float tox = ramp(ToxicityRules.clamp(toxicity), TOXICITY_ONSET, ToxicityRules.MAX_VALUE) * 0.14F;
        float perSecond = Math.min(MAX_EXHAUSTION_PER_SECOND, therm + bio + rad + psi + tox);
        return perSecond / 20.0F;
    }

    private static float ramp(int value, int start, int end) {
        if (value <= start || end <= start) {
            return 0.0F;
        }
        return Math.min(1.0F, (value - start) / (float) (end - start));
    }
}
