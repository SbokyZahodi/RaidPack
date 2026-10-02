package com.example.examplemod.medical;

/** Framework-free regression check for the medical balance numbers. */
public final class MedicalBalanceTest {
    private MedicalBalanceTest() {
    }

    public static void main(String[] args) {
        if (MedicalBalance.MEDKIT_HEAL <= 0.0F || MedicalBalance.BANDAGE_HEAL <= 0.0F) {
            throw new AssertionError("medical items must heal a positive amount");
        }
        if (MedicalBalance.MEDKIT_HEAL <= MedicalBalance.BANDAGE_HEAL) {
            throw new AssertionError("medkit must heal more than a bandage");
        }
        if (MedicalBalance.MEDKIT_USE_TICKS <= MedicalBalance.BANDAGE_USE_TICKS) {
            throw new AssertionError("medkit must channel longer than a bandage");
        }
        if (MedicalBalance.MEDKIT_USE_TICKS <= 0 || MedicalBalance.BANDAGE_USE_TICKS <= 0) {
            throw new AssertionError("channel durations must be positive");
        }
        if (MedicalBalance.STACK_SIZE < 1 || MedicalBalance.STACK_SIZE > 64) {
            throw new AssertionError("stack size must fit a vanilla slot");
        }
        if (MedicalBalance.MEDKIT_RADIATION_CURE != 20) {
            throw new AssertionError("medkit must flush 20 radiation per use");
        }
        // Medkit tiers must strictly increase in every stat: field < army < scientific.
        if (MedicalBalance.ARMY_MEDKIT_HEAL <= MedicalBalance.MEDKIT_HEAL
                || MedicalBalance.SCI_MEDKIT_HEAL <= MedicalBalance.ARMY_MEDKIT_HEAL) {
            throw new AssertionError("medkit tiers must strictly increase heal: field < army < scientific");
        }
        if (MedicalBalance.ARMY_MEDKIT_USE_TICKS <= MedicalBalance.MEDKIT_USE_TICKS
                || MedicalBalance.SCI_MEDKIT_USE_TICKS <= MedicalBalance.ARMY_MEDKIT_USE_TICKS) {
            throw new AssertionError("medkit tiers must strictly increase channel time: field < army < scientific");
        }
        if (MedicalBalance.ARMY_MEDKIT_RADIATION_CURE <= MedicalBalance.MEDKIT_RADIATION_CURE
                || MedicalBalance.SCI_MEDKIT_RADIATION_CURE <= MedicalBalance.ARMY_MEDKIT_RADIATION_CURE) {
            throw new AssertionError("medkit tiers must strictly increase radiation cure: field < army < scientific");
        }
        // Med cocktail: faster channel than the bandage, heal delivered as
        // a timed regeneration pulse with positive duration and amplifier.
        if (MedicalBalance.MED_COCKTAIL_USE_TICKS >= MedicalBalance.BANDAGE_USE_TICKS) {
            throw new AssertionError("med cocktail must channel faster than a bandage");
        }
        if (MedicalBalance.MED_COCKTAIL_REGEN_TICKS <= 0
                || MedicalBalance.MED_COCKTAIL_REGEN_AMPLIFIER < 0) {
            throw new AssertionError("med cocktail regeneration pulse must be a positive effect");
        }
    }
}
