package com.example.examplemod.medical;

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
    /** Every second pass eases bio, radiation and psi by this much, never thermal. */
    public static final int SCI_MEDKIT_CURE_PER_SECOND = 5;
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

    /** Быстрин: stimulant injector on the same quick jab channel as the med cocktail. */
    public static final int BYSTRIN_USE_TICKS = MED_COCKTAIL_USE_TICKS;
    /** Five minutes of Speed I (+20% movement speed). */
    public static final int BYSTRIN_SPEED_TICKS = 5 * 60 * 20;
    public static final int BYSTRIN_SPEED_AMPLIFIER = 0;

    /** Caffeine tablets: two-second use, two minutes of Speed I (+20%). */
    public static final int CAFFEINE_USE_TICKS = 40;
    public static final int CAFFEINE_SPEED_TICKS = 120 * 20;
    public static final int CAFFEINE_SPEED_AMPLIFIER = 0;

    /** Shared stack size for medical consumables. */
    public static final int STACK_SIZE = 16;

    private MedicalBalance() {
    }
}
