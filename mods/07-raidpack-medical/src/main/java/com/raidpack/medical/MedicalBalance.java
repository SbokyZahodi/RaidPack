package com.raidpack.medical;

import com.raidpack.infection.ToxicityRules;

/**
 * Pure-Java balance numbers for field medicine, deliberately free of
 * Minecraft types so they can be covered by framework-free tests.
 */
public final class MedicalBalance {
    /** Field medkit: open, take a tablet, swallow and close in 2.6 seconds. */
    public static final float MEDKIT_HEAL_FRACTION = 0.70F;
    public static final int MEDKIT_HEAL_TICKS = 20 * 20;
    public static final int MEDKIT_USE_TICKS = 52;
    /** Individual medkit eases radiation slowly while its 20 s course runs. */
    public static final int MEDKIT_RADIATION_CURE_PER_SECOND = 2;

    /** Army medkit: stronger treatment with the same case/tablet choreography, no radiation relief. */
    public static final float ARMY_MEDKIT_HEAL_FRACTION = 1.0F;
    public static final int ARMY_MEDKIT_HEAL_TICKS = 20 * 20;
    public static final int ARMY_MEDKIT_CAFFEINE_TICKS = 30 * 20;
    public static final int ARMY_MEDKIT_USE_TICKS = MEDKIT_USE_TICKS;

    /** Scientific medkit: strongest treatment with the same case/tablet choreography. */
    public static final float SCI_MEDKIT_HEAL_FRACTION = 1.0F;
    public static final int SCI_MEDKIT_HEAL_TICKS = 40 * 20;
    /** Every second pass eases bio and radiation by this much, never psi or thermal. */
    public static final int SCI_MEDKIT_CURE_PER_SECOND = 10;
    public static final int SCI_MEDKIT_USE_TICKS = MEDKIT_USE_TICKS;

    /** Server ticks between the passive detox pulses of a treatment course. */
    public static final int TREATMENT_CURE_PERIOD_TICKS = 20;

    /**
     * Med cocktail: fast stimulator injection (1.25 seconds channel). The
     * heal itself is not instant — the item grants a short strong
     * treatment that restores 50% of maximum health over seven seconds.
     */
    public static final int MED_COCKTAIL_USE_TICKS = 25;
    public static final int MED_COCKTAIL_REGEN_TICKS = 7 * 20;
    public static final float MED_COCKTAIL_HEAL_FRACTION = 0.50F;

    /** Treatment modes share one effect; a new dose replaces the current course. */
    public static float treatmentHealPerTick(float maxHealth, int mode) {
        return maxHealth * switch (mode) {
            case 1 -> MED_COCKTAIL_HEAL_FRACTION / MED_COCKTAIL_REGEN_TICKS;
            case 2 -> ARMY_MEDKIT_HEAL_FRACTION / ARMY_MEDKIT_HEAL_TICKS;
            case 3 -> SCI_MEDKIT_HEAL_FRACTION / SCI_MEDKIT_HEAL_TICKS;
            default -> MEDKIT_HEAL_FRACTION / MEDKIT_HEAL_TICKS;
        };
    }

    /**
     * Effective treatment course speed multiplier combining artefact healing speed
     * and current toxicity slowdown. Clamped so courses stay bounded.
     */
    public static float treatmentSpeedMultiplier(int artefactHealingSpeedQuarters, int toxicity) {
        double artefactFactor = Math.max(0.50D, Math.min(2.00D, 1.0D + artefactHealingSpeedQuarters / 400.0D));
        float toxicityFactor = ToxicityRules.healingSpeedMultiplier(toxicity);
        return Math.max(0.35F, Math.min(2.00F, (float) (artefactFactor * toxicityFactor)));
    }

    /** Course duration adjusted inversely by treatment speed so total restored HP stays constant. */
    public static int scaledTreatmentTicks(int baseTicks, float speedMultiplier) {
        if (baseTicks <= 0) {
            return 0;
        }
        float safe = Math.max(0.35F, Math.min(2.00F, speedMultiplier));
        return Math.max(20, Math.round(baseTicks / safe));
    }

    /**
     * Radiation units removed per second by a treatment course. The
     * individual kit clears a thin trickle, the scientific kit a strong one;
     * the army kit and the med cocktail clear none at all.
     */
    public static int treatmentRadiationPerSecond(int mode) {
        return switch (mode) {
            case 0 -> MEDKIT_RADIATION_CURE_PER_SECOND;
            case 3 -> SCI_MEDKIT_CURE_PER_SECOND;
            default -> 0;
        };
    }

    /** Адреналин: stimulant injector on the same quick jab channel as the med cocktail. */
    public static final int ADRENALINE_USE_TICKS = MED_COCKTAIL_USE_TICKS;
    /** Twenty minutes of Speed I (+20% movement speed). */
    public static final int ADRENALINE_SPEED_TICKS = 20 * 60 * 20;
    public static final int ADRENALINE_SPEED_AMPLIFIER = 0;

    /** Morphine: the same quick jab channel as the other injectors. */
    public static final int MORPHINE_USE_TICKS = MED_COCKTAIL_USE_TICKS;

    /** Caffeine tablets: two-second use, two minutes of Speed I (+20%). */
    public static final int CAFFEINE_USE_TICKS = 40;
    public static final int CAFFEINE_SPEED_TICKS = 120 * 20;
    public static final int CAFFEINE_SPEED_AMPLIFIER = 0;

    /**
     * Hunger cost as a percentage of the vanilla 0..20 food bar. Accelerated
     * healing and stimulants burn through the body's reserves, so full courses
     * and the cocktail are more expensive than a single stimulant dose.
     */
    public static final int MEDKIT_HUNGER_PERCENT = 10;
    public static final int ARMY_MEDKIT_HUNGER_PERCENT = 10;
    public static final int SCI_MEDKIT_HUNGER_PERCENT = 15;
    public static final int MED_COCKTAIL_HUNGER_PERCENT = 15;
    public static final int ADRENALINE_HUNGER_PERCENT = 7;
    public static final int MORPHINE_HUNGER_PERCENT = 7;
    public static final int CAFFEINE_HUNGER_PERCENT = 7;

    /** Toxicity added by ordinary field medicine and stimulants. */
    public static final int MEDKIT_TOXICITY = 150;
    public static final int ARMY_MEDKIT_TOXICITY = 225;
    /** Scientific medkit clears bio and radiation over 40s while healing 100%, so it carries heavy toxicity. */
    public static final int SCI_MEDKIT_TOXICITY = 550;
    public static final int MED_COCKTAIL_TOXICITY = 375;
    public static final int MORPHINE_TOXICITY = 450;
    public static final int CAFFEINE_TOXICITY = 100;
    public static final int ADRENALINE_TOXICITY = 200;

    /** Specialized 15-second detox tablets: clear 300 contamination over 300 ticks while adding toxicity. */
    public static final int INFECTION_TABLET_USE_TICKS = CAFFEINE_USE_TICKS;
    public static final int DETOX_DURATION_TICKS = 15 * 20;
    public static final int DETOX_CURE_AMOUNT = 300;
    public static final int DETOX_TOXICITY_DOSE = 450;

    /** Enterosorbent: actively clears 600 toxicity (+0.36 pH) over 30 seconds with mild hunger cost and no toxicity. */
    public static final int ENTEROSORBENT_USE_TICKS = CAFFEINE_USE_TICKS;
    public static final int ENTEROSORBENT_CURE_AMOUNT = 600;
    public static final int ENTEROSORBENT_DURATION_TICKS = 30 * 20;
    public static final int ENTEROSORBENT_HUNGER_PERCENT = 5;

    public static final int ANTIRAD_HUNGER_PERCENT = 12;
    public static final int ANTIRAD_WEAKNESS_TICKS = 15 * 20;

    public static final int BIO_SORBENT_HUNGER_PERCENT = 12;
    public static final int BIO_SORBENT_SLOWNESS_TICKS = 15 * 20;

    public static final int PSI_BLOCKER_HUNGER_PERCENT = 10;
    public static final int PSI_BLOCKER_WEAKNESS_TICKS = 15 * 20;
    public static final int PSI_BLOCKER_NAUSEA_TICKS = 5 * 20;

    /** Shared stack size for medical consumables. */
    public static final int STACK_SIZE = 16;

    private MedicalBalance() {
    }
}
