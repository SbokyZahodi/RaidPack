package com.example.examplemod.medical;

/**
 * Pure-Java balance numbers for field medicine, deliberately free of
 * Minecraft types so they can be covered by framework-free tests.
 */
public final class MedicalBalance {
    /** Field medkit: strong heal, long channel (4 seconds). */
    public static final float MEDKIT_HEAL = 8.0F;
    public static final int MEDKIT_USE_TICKS = 80;
    /** Field medkit flushes this much accumulated radiation per use. */
    public static final int MEDKIT_RADIATION_CURE = 20;

    /** Army medkit: reinforced service case, longer channel (5 seconds). */
    public static final float ARMY_MEDKIT_HEAL = 12.0F;
    public static final int ARMY_MEDKIT_USE_TICKS = 100;
    public static final int ARMY_MEDKIT_RADIATION_CURE = 35;

    /** Scientific medkit: prototype case, strongest heal (6 seconds). */
    public static final float SCI_MEDKIT_HEAL = 16.0F;
    public static final int SCI_MEDKIT_USE_TICKS = 120;
    public static final int SCI_MEDKIT_RADIATION_CURE = 50;

    /** Bandage: weak heal, short channel (2.5 seconds). */
    public static final float BANDAGE_HEAL = 3.0F;
    public static final int BANDAGE_USE_TICKS = 50;

    /**
     * Med cocktail: fast stimulator injection (1.25 seconds channel). The
     * heal itself is not instant — the item grants a short strong
     * regeneration pulse that restores roughly one medkit worth of health
     * over the next five seconds.
     */
    public static final int MED_COCKTAIL_USE_TICKS = 25;
    public static final int MED_COCKTAIL_REGEN_TICKS = 100;
    public static final int MED_COCKTAIL_REGEN_AMPLIFIER = 2;

    /** Caffeine tablets: two-second use, two minutes of Speed I (+20%). */
    public static final int CAFFEINE_USE_TICKS = 40;
    public static final int CAFFEINE_SPEED_TICKS = 120 * 20;
    public static final int CAFFEINE_SPEED_AMPLIFIER = 0;

    /** Shared stack size for medical consumables. */
    public static final int STACK_SIZE = 16;

    private MedicalBalance() {
    }
}
