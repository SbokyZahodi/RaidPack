package com.raidpack.medical;

/** Framework-free regression check for the medical balance numbers. */
public final class MedicalBalanceTest {
    private MedicalBalanceTest() {
    }

    public static void main(String[] args) {
        if (MedicalBalance.MEDKIT_HEAL_FRACTION <= 0.0F) {
            throw new AssertionError("medical items must heal a positive amount");
        }
        if (MedicalBalance.MEDKIT_USE_TICKS <= 0 || MedicalBalance.MED_COCKTAIL_USE_TICKS <= 0) {
            throw new AssertionError("channel durations must be positive");
        }
        if (MedicalBalance.STACK_SIZE < 1 || MedicalBalance.STACK_SIZE > 64) {
            throw new AssertionError("stack size must fit a vanilla slot");
        }
        if (MedicalBalance.MEDKIT_RADIATION_CURE_PER_SECOND != 2
                || MedicalBalance.MEDKIT_RADIATION_CURE_PER_SECOND
                        >= MedicalBalance.SCI_MEDKIT_CURE_PER_SECOND) {
            throw new AssertionError("individual kit must clear a weaker radiation trickle than the scientific kit");
        }
        int individualRadiation = MedicalBalance.MEDKIT_RADIATION_CURE_PER_SECOND
                * (MedicalBalance.MEDKIT_HEAL_TICKS / MedicalBalance.TREATMENT_CURE_PERIOD_TICKS);
        int scientificRadiation = MedicalBalance.SCI_MEDKIT_CURE_PER_SECOND
                * (MedicalBalance.SCI_MEDKIT_HEAL_TICKS / MedicalBalance.TREATMENT_CURE_PERIOD_TICKS);
        if (individualRadiation >= scientificRadiation) {
            throw new AssertionError("individual radiation relief per course must stay below the scientific total");
        }
        if (MedicalBalance.treatmentRadiationPerSecond(1) != 0
                || MedicalBalance.treatmentRadiationPerSecond(2) != 0) {
            throw new AssertionError("army kit and med cocktail must not clear radiation");
        }
        if (MedicalBalance.MEDKIT_USE_TICKS < 48 || MedicalBalance.MEDKIT_USE_TICKS > 56
                || MedicalBalance.ARMY_MEDKIT_USE_TICKS != MedicalBalance.MEDKIT_USE_TICKS
                || MedicalBalance.SCI_MEDKIT_USE_TICKS != MedicalBalance.MEDKIT_USE_TICKS) {
            throw new AssertionError("all medkit tiers must complete one brisk 2.4-2.8 second tablet action");
        }
        if (MedicalBalance.SCI_MEDKIT_CURE_PER_SECOND != 10
                || MedicalBalance.TREATMENT_CURE_PERIOD_TICKS != 20
                || MedicalBalance.treatmentRadiationPerSecond(3) != MedicalBalance.SCI_MEDKIT_CURE_PER_SECOND
                || MedicalBalance.ARMY_MEDKIT_CAFFEINE_TICKS != 600) {
            throw new AssertionError("scientific detox must trickle 10 per second; army caffeine lasts 30 seconds");
        }
        // Med cocktail retains the short injection animation.
        if (MedicalBalance.MED_COCKTAIL_USE_TICKS >= MedicalBalance.MEDKIT_USE_TICKS) {
            throw new AssertionError("med cocktail must channel faster than a medkit");
        }
        // Adrenaline reuses the med cocktail injector choreography and grants a flat speed boost.
        if (MedicalBalance.ADRENALINE_USE_TICKS != MedicalBalance.MED_COCKTAIL_USE_TICKS) {
            throw new AssertionError("adrenaline must reuse the med cocktail injection channel");
        }
        if (MedicalBalance.ADRENALINE_SPEED_TICKS != 20 * 60 * 20 || MedicalBalance.ADRENALINE_SPEED_AMPLIFIER != 0) {
            throw new AssertionError("adrenaline must grant speed I for exactly twenty minutes");
        }
        // Morphine reuses the same injector channel and pays the stimulant hunger cost.
        if (MedicalBalance.MORPHINE_USE_TICKS != MedicalBalance.MED_COCKTAIL_USE_TICKS) {
            throw new AssertionError("morphine must reuse the med cocktail injection channel");
        }
        // Medicine burns food reserves by a share of the bar; every medical
        // consumable has a real cost and the full courses stay above stimulants.
        if (MedicalBalance.MEDKIT_HUNGER_PERCENT != 10
                || MedicalBalance.ARMY_MEDKIT_HUNGER_PERCENT != 10
                || MedicalBalance.SCI_MEDKIT_HUNGER_PERCENT != 15
                || MedicalBalance.MED_COCKTAIL_HUNGER_PERCENT != 15
                || MedicalBalance.ADRENALINE_HUNGER_PERCENT != 7
                || MedicalBalance.MORPHINE_HUNGER_PERCENT != 7
                || MedicalBalance.CAFFEINE_HUNGER_PERCENT != 7) {
            throw new AssertionError("medical hunger costs must stay at the tuned percentages");
        }
        if (MedicalBalance.CAFFEINE_HUNGER_PERCENT >= MedicalBalance.MEDKIT_HUNGER_PERCENT
                || MedicalBalance.ADRENALINE_HUNGER_PERCENT >= MedicalBalance.MEDKIT_HUNGER_PERCENT) {
            throw new AssertionError("a single stimulant dose must cost less hunger than a medkit");
        }
        if (MedicalBalance.MEDKIT_HEAL_TICKS != 400
                || MedicalBalance.ARMY_MEDKIT_HEAL_TICKS != 400
                || MedicalBalance.SCI_MEDKIT_HEAL_TICKS != 800
                || MedicalBalance.MED_COCKTAIL_REGEN_TICKS != 140) {
            throw new AssertionError("treatment durations: individual 20s, army 20s, scientific 40s, cocktail 7s");
        }
        checkCourse(20.0F, 0, MedicalBalance.MEDKIT_HEAL_TICKS, 14.0F);
        checkCourse(40.0F, 0, MedicalBalance.MEDKIT_HEAL_TICKS, 28.0F);
        checkCourse(20.0F, 1, MedicalBalance.MED_COCKTAIL_REGEN_TICKS, 10.0F);
        checkCourse(40.0F, 1, MedicalBalance.MED_COCKTAIL_REGEN_TICKS, 20.0F);
        checkCourse(20.0F, 2, MedicalBalance.ARMY_MEDKIT_HEAL_TICKS, 20.0F);
        checkCourse(40.0F, 2, MedicalBalance.ARMY_MEDKIT_HEAL_TICKS, 40.0F);
        checkCourse(20.0F, 3, MedicalBalance.SCI_MEDKIT_HEAL_TICKS, 20.0F);
        checkCourse(40.0F, 3, MedicalBalance.SCI_MEDKIT_HEAL_TICKS, 40.0F);
        if (MedicalBalance.DETOX_DURATION_TICKS != 300 || MedicalBalance.DETOX_CURE_AMOUNT != 300
                || MedicalBalance.DETOX_TOXICITY_DOSE != 450) {
            throw new AssertionError("detox tablets must clear 300 units over 15s and add 450 toxicity");
        }
        if (MedicalBalance.ANTIRAD_WEAKNESS_TICKS <= 0
                || MedicalBalance.ANTIRAD_HUNGER_PERCENT <= MedicalBalance.CAFFEINE_HUNGER_PERCENT) {
            throw new AssertionError("antirad tablets must apply weakness and higher hunger cost than caffeine");
        }
        if (MedicalBalance.BIO_SORBENT_SLOWNESS_TICKS <= 0
                || MedicalBalance.BIO_SORBENT_HUNGER_PERCENT <= MedicalBalance.CAFFEINE_HUNGER_PERCENT) {
            throw new AssertionError("bio sorbent must apply slowness and clear hunger cost");
        }
        if (MedicalBalance.PSI_BLOCKER_WEAKNESS_TICKS <= 0
                || MedicalBalance.PSI_BLOCKER_NAUSEA_TICKS <= 0
                || MedicalBalance.PSI_BLOCKER_HUNGER_PERCENT <= MedicalBalance.CAFFEINE_HUNGER_PERCENT) {
            throw new AssertionError("psi blocker must apply weakness, brief nausea and hunger cost");
        }
        // Ordinary medicine toxicity doses and Enterosorbent active purge.
        if (MedicalBalance.MEDKIT_TOXICITY != 150
                || MedicalBalance.ARMY_MEDKIT_TOXICITY != 225
                || MedicalBalance.SCI_MEDKIT_TOXICITY != 550
                || MedicalBalance.SCI_MEDKIT_TOXICITY <= MedicalBalance.DETOX_TOXICITY_DOSE
                || MedicalBalance.MED_COCKTAIL_TOXICITY != 375
                || MedicalBalance.MORPHINE_TOXICITY != 450
                || MedicalBalance.CAFFEINE_TOXICITY != 100
                || MedicalBalance.ADRENALINE_TOXICITY != 200) {
            throw new AssertionError("ordinary medicine toxicity doses changed unexpectedly");
        }
        if (MedicalBalance.ENTEROSORBENT_CURE_AMOUNT != 600
                || MedicalBalance.ENTEROSORBENT_DURATION_TICKS != 600
                || MedicalBalance.ENTEROSORBENT_HUNGER_PERCENT != 5) {
            throw new AssertionError("enterosorbent must purge 600 toxicity over 30s with 5% hunger cost");
        }
        // Toxicity slows treatment speed from 200 to 800 (down to 50%); artefacts accelerate/slow it.
        if (Math.abs(MedicalBalance.treatmentSpeedMultiplier(0, 0) - 1.0F) > 0.001F
                || Math.abs(MedicalBalance.treatmentSpeedMultiplier(0, 199) - 1.0F) > 0.001F
                || Math.abs(MedicalBalance.treatmentSpeedMultiplier(0, 500) - 0.75F) > 0.001F
                || Math.abs(MedicalBalance.treatmentSpeedMultiplier(0, 800) - 0.50F) > 0.001F
                || Math.abs(MedicalBalance.treatmentSpeedMultiplier(200, 0) - 1.50F) > 0.001F) {
            throw new AssertionError("treatment speed scaling with toxicity and artefacts failed");
        }
        int fastTicks = MedicalBalance.scaledTreatmentTicks(400, 1.50F);
        if (fastTicks < 266 || fastTicks > 268) {
            throw new AssertionError("1.5x healing speed should shorten 400-tick course to ~267 ticks: " + fastTicks);
        }
        if (Math.abs(com.raidpack.infection.ToxicityRules.medicineEfficiencyMultiplier(0) - 1.0F) > 0.001F
                || Math.abs(com.raidpack.infection.ToxicityRules.medicineEfficiencyMultiplier(200) - 1.0F) > 0.001F
                || com.raidpack.infection.ToxicityRules.medicineEfficiencyMultiplier(600) >= 0.70F
                || Math.abs(com.raidpack.infection.ToxicityRules.medicineEfficiencyMultiplier(1000) - 0.35F) > 0.001F) {
            throw new AssertionError("medicine efficiency must drop smoothly with toxicity down to 35%");
        }
    }

    private static void checkCourse(float maxHealth, int mode, int ticks, float expectedHeal) {
        float healed = 0.0F;
        for (int tick = 0; tick < ticks; tick++) {
            healed += MedicalBalance.treatmentHealPerTick(maxHealth, mode);
        }
        if (Math.abs(healed - expectedHeal) > 0.001F) {
            throw new AssertionError("wrong treatment total for max health " + maxHealth + ": " + healed);
        }
    }
}
