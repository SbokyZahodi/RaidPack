package com.raidpack.infection;

/** Small framework-free regression check for the contamination arithmetic. */
public final class InfectionLevelsTest {
    private InfectionLevelsTest() {
    }

    public static void main(String[] args) {
        InfectionLevels levels = InfectionLevels.zero()
                .add(InfectionType.RADIATION, 12)
                .add(InfectionType.RADIATION, 200)
                .add(InfectionType.BIO, -1);
        if (levels.radiation() != 212 || levels.bio() != 0
                || levels.add(InfectionType.RADIATION, Integer.MAX_VALUE).radiation() != 1000) {
            throw new AssertionError("infection arithmetic did not add, clamp or route correctly");
        }
        InfectionLevels cured = InfectionLevels.zero()
                .add(InfectionType.RADIATION, 50)
                .reduce(InfectionType.RADIATION, 20);
        if (cured.radiation() != 30) {
            throw new AssertionError("radiation reduce did not subtract correctly");
        }
        InfectionLevels floored = InfectionLevels.zero()
                .add(InfectionType.RADIATION, 10)
                .reduce(InfectionType.RADIATION, 20);
        if (floored.radiation() != 0) {
            throw new AssertionError("radiation reduce did not floor at zero");
        }
        InfectionLevels untouched = InfectionLevels.zero()
                .add(InfectionType.BIO, 40)
                .reduce(InfectionType.RADIATION, 20);
        if (untouched.bio() != 40 || untouched.radiation() != 0) {
            throw new AssertionError("reduce leaked into another channel");
        }
        checkDamageBoundaries();
        checkGradualDamageAndSymptoms();
        checkPhysicalConsequences();
        checkExposureAndRecovery();
        checkFractionalDoses();
        checkPostLevelTickExternalSources();
        System.out.println("Infection levels passed: dose carry, exposure, immediate recovery, fast cooling, damage, physical debuffs and treatment.");
    }

    private static void checkDamageBoundaries() {
        int[] thresholds = {200, 400, 650, 850};
        float[] damage = {0.0F, 0.30F, 0.75F, 1.50F, 2.50F};
        for (int i = 0; i < thresholds.length; i++) {
            check(InfectionLevels.damageFor(thresholds[i] - 1) == damage[i]
                            && InfectionLevels.damageFor(thresholds[i]) == damage[i + 1],
                    "damage boundary changed at " + thresholds[i]);
        }
        check(new InfectionLevels(1000, 1000, 1000, 1000).damagePerPulse() == 4.0F,
                "combined contamination must stay below a lethal single pulse");
        check(InfectionLevels.zero().with(InfectionType.PSI, 800).bio() == 0,
                "replacement changed an unrelated channel");
    }

    private static void checkGradualDamageAndSymptoms() {
        int[] doses = {0, 199, 200, 399, 400, 649, 650, 849, 850, 1000};
        int previousInterval = Integer.MAX_VALUE;
        for (int dose : doses) {
            InfectionLevels levels = new InfectionLevels(dose, 0, 0, 0);
            float total = 0.0F;
            for (int tick = 0; tick < 20; tick++) total += levels.damagePerTick(20.0F);
            check(Math.abs(total - InfectionLevels.damageFor(dose)) < 0.00001F,
                    "smooth damage must preserve the reference one-second health budget");
            check(Math.abs(levels.damagePerTick(40.0F) - 2.0F * levels.damagePerTick(20.0F)) < 0.00001F,
                    "infection loss must scale with maximum health");
            int interval = levels.symptomIntervalTicks();
            if (dose < 200) {
                check(interval == 0, "trace contamination must not play illness vocals");
            } else {
                check(interval >= 80 && interval <= previousInterval,
                        "worsening contamination must shorten symptom gaps, with a safe floor");
                previousInterval = interval;
            }
            for (InfectionType type : InfectionType.values()) {
                check(InfectionLevels.zero().with(type, dose).symptomSeverity() == dose,
                        "all contamination channels must cause symptoms");
            }
        }
        InfectionLevels critical = new InfectionLevels(1000, 1000, 1000, 1000);
        check(Math.abs(critical.damagePerTick(100.0F) * 20 - 20.0F) < 0.00001F,
                "combined loss must be capped at twenty percent max HP per second");
    }

    private static void checkPhysicalConsequences() {
        InfectionLevels clean = InfectionLevels.zero();
        check(ContaminationConsequencesRules.speedPenalty(clean, 0) == 0.0F
                        && ContaminationConsequencesRules.attackSpeedPenalty(clean, 0) == 0.0F
                        && ContaminationConsequencesRules.foodExhaustionPerTick(clean, 0) == 0.0F
                        && !ContaminationConsequencesRules.blocksSprint(clean, 0),
                "clean player must have zero contamination physical penalties");
        InfectionLevels trace = new InfectionLevels(199, 199, 199, 199);
        check(ContaminationConsequencesRules.speedPenalty(trace, 249) == 0.0F
                        && ContaminationConsequencesRules.foodExhaustionPerTick(trace, 249) == 0.0F,
                "trace contamination and mild toxicity must not slow or exhaust the player");
        check(ContaminationConsequencesRules.speedPenalty(clean, 500) > 0.05F
                        && ContaminationConsequencesRules.attackSpeedPenalty(clean, 500) > 0.03F
                        && ContaminationConsequencesRules.foodExhaustionPerTick(clean, 500) > 0.0F,
                "elevated drug toxicity must slow movement/arms and increase exhaustion");
        InfectionLevels moderateBio = new InfectionLevels(500, 0, 0, 0);
        check(ContaminationConsequencesRules.speedPenalty(moderateBio, 0) > 0.04F
                        && ContaminationConsequencesRules.attackSpeedPenalty(moderateBio, 0) > 0.02F
                        && ContaminationConsequencesRules.foodExhaustionPerTick(moderateBio, 0) > 0.0F
                        && !ContaminationConsequencesRules.blocksSprint(moderateBio, 0),
                "moderate contamination must slow movement/arms and drain stamina without blocking sprint yet");
        check(ContaminationConsequencesRules.blocksSprint(new InfectionLevels(750, 0, 0, 0), 0)
                        && !ContaminationConsequencesRules.blocksSprint(new InfectionLevels(749, 0, 0, 0), 0),
                "critical contamination must block sprint starting at 750");
        check(ContaminationConsequencesRules.blocksSprint(clean, 750)
                        && !ContaminationConsequencesRules.blocksSprint(clean, 749),
                "critical toxicity must block sprint starting at 750");
        check(ToxicityRules.weaknessAmplifier(499) == -1
                        && ToxicityRules.weaknessAmplifier(500) == 0
                        && ToxicityRules.weaknessAmplifier(749) == 0
                        && ToxicityRules.weaknessAmplifier(750) == 1
                        && !ToxicityRules.hasFatigue(649)
                        && ToxicityRules.hasFatigue(650),
                "high toxicity must apply weakness and fatigue effects at defined thresholds");
        InfectionLevels maxAll = new InfectionLevels(1000, 1000, 1000, 1000);
        check(ContaminationConsequencesRules.speedPenalty(maxAll, 1000)
                        <= ContaminationConsequencesRules.MAX_SPEED_PENALTY + 0.0001F
                        && ContaminationConsequencesRules.attackSpeedPenalty(maxAll, 1000)
                        <= ContaminationConsequencesRules.MAX_ATTACK_SPEED_PENALTY + 0.0001F
                        && ContaminationConsequencesRules.foodExhaustionPerTick(maxAll, 1000) * 20.0F
                        <= ContaminationConsequencesRules.MAX_EXHAUSTION_PER_SECOND + 0.0001F,
                "combined physical penalties must stay within defined caps");
        check(ToxicityRules.symptomIntervalTicks(399) == 0
                        && ToxicityRules.symptomIntervalTicks(400) > ToxicityRules.symptomIntervalTicks(850)
                        && ToxicityRules.symptomIntervalTicks(850) > 0,
                "high toxicity must trigger vocal symptoms faster as it worsens");
    }

    private static void checkExposureAndRecovery() {
        InfectionChannel channel = new InfectionChannel(500, 0);
        channel = channel.advance(InfectionType.RADIATION, 1, 1.0F, 4, 4);
        check(channel.level() == 504, "weak exposure must accumulate without concurrent clearance");
        channel = channel.advance(InfectionType.RADIATION, 0, 1.0F, 4, 8);
        check(channel.level() == 502, "radiation must recover on the first scan after leaving");
        channel = channel.advance(InfectionType.RADIATION, 1, 1.0F, 4, 12);
        check(channel.level() == 506, "re-entry must resume accumulation without clearance");
        channel = channel.advance(InfectionType.RADIATION, 0, 1.0F, 4, 16);
        check(channel.level() == 504, "leaving again must not introduce a recovery cooldown");

        InfectionChannel heated = new InfectionChannel(500, 0)
                .advance(InfectionType.THERMAL, 5, 1.0F, 4, 4);
        check(heated.level() == 520, "thermal accumulation must remain at five units per tick");
        check(heated.advance(InfectionType.THERMAL, 0, 1.0F, 4, 8).level() == 500,
                "thermal must cool immediately at five units per tick");
        check(new InfectionChannel(1000, 0)
                        .advance(InfectionType.THERMAL, 0, 1.0F, 199, 199).level() == 5,
                "full thermal contamination must last until ten seconds of cooling");
        check(new InfectionChannel(1000, 0)
                        .advance(InfectionType.THERMAL, 0, 1.0F, 200, 200).level() == 0,
                "full thermal contamination must clear in ten seconds");

        for (InfectionType type : InfectionType.values()) {
            InfectionChannel exposed = new InfectionChannel(500, 0)
                    .advance(type, 5, 0.5F, 4, 4);
            check(exposed.level() == 510, "exposure must block clearance in " + type);
            int firstScanLoss = switch (type) {
                case BIO, PSI, RADIATION -> 2;
                case THERMAL -> 20;
            };
            check(exposed.advance(type, 0, 1.0F, 4, 8).level() == 510 - firstScanLoss,
                    "first unexposed scan must recover immediately in " + type);
            InfectionChannel whole = new InfectionChannel(800, 0)
                    .advance(type, 0, 1.0F, 83, 86);
            InfectionChannel split = new InfectionChannel(800, 0);
            for (int tick = 4; tick <= 86; tick++) {
                split = split.advance(type, 0, 1.0F, 1, tick);
            }
            check(split.equals(whole), "recovery depends on scan size for " + type);
            int expectedLoss = switch (type) {
                case BIO, PSI, RADIATION -> 10;
                case THERMAL -> 100;
            };
            check(InfectionLevels.clearanceFor(type, 20, 100) == expectedLoss,
                    "wrong per-second recovery for " + type);
            check(new InfectionChannel(10, 0)
                            .advance(type, 0, 1.0F, Integer.MAX_VALUE, 0).level() == 0,
                    "long recovery must floor at zero without overflow for " + type);
        }
        // Outside hazards: bonus units/sec adds onto base recovery (bio/psi/rad 10/s, thermal 100/s).
        InfectionChannel sciBio = new InfectionChannel(500, 0)
                .advanceWithClearance(InfectionType.BIO, 0, 1.0F, 40, 20, 100);
        check(sciBio.level() == 480, "scientific +10/s clearance removes 20 bio/s instead of 10");
        InfectionChannel sciRad = new InfectionChannel(500, 0)
                .advanceWithClearance(InfectionType.RADIATION, 0, 1.0F, 40, 20, 100);
        check(sciRad.level() == 480, "scientific +10/s clearance removes 20 rad/s instead of 10");
        InfectionChannel stackedClear = new InfectionChannel(500, 0)
                .advanceWithClearance(InfectionType.BIO, 0, 1.0F, 140, 20, 100);
        check(stackedClear.level() == 455, "scientific +10/s stacks with +25/s artefact clearance to 45 bio/s");

        // Negative artefact clearance slows natural recovery without ever adding contamination.
        InfectionChannel negRad = new InfectionChannel(500, 0)
                .advanceWithClearance(InfectionType.RADIATION, 0, 1.0F, -12, 20, 100);
        check(negRad.level() == 493, "-3/s clearance reduces radiation recovery from 10/s to 7/s");
        InfectionChannel extremeNeg = new InfectionChannel(500, 0)
                .advanceWithClearance(InfectionType.RADIATION, 0, 1.0F, -40, 40, 100);
        check(extremeNeg.level() == 499, "clamped -10/s clearance floors passive recovery at 0.5/s");
        InfectionChannel negAtZero = new InfectionChannel(0, 0)
                .advanceWithClearance(InfectionType.RADIATION, 0, 1.0F, -40, 20, 100);
        check(negAtZero.level() == 0, "negative clearance must never add contamination");

        // Inside hazards: positive clearance actively counters exposure in ticks; negative does not amplify exposure.
        InfectionChannel partialOffset = new InfectionChannel(0, 0)
                .advanceWithClearance(InfectionType.RADIATION, 5, 0.15F, 40, 20, 100);
        check(partialOffset.level() == 5, "15/s intake minus +10/s clearance nets +5/s");
        InfectionChannel exactOffset = new InfectionChannel(100, 0)
                .advanceWithClearance(InfectionType.RADIATION, 5, 0.10F, 40, 20, 100);
        check(exactOffset.level() == 100, "10/s intake minus +10/s clearance holds level steady");
        InfectionChannel netClearInHazard = new InfectionChannel(100, 0)
                .advanceWithClearance(InfectionType.RADIATION, 5, 0.10F, 88, 20, 100);
        check(netClearInHazard.level() == 88, "10/s intake minus +22/s clearance clears 12/s inside hazard");
        InfectionChannel negInHazard = new InfectionChannel(100, 0)
                .advanceWithClearance(InfectionType.RADIATION, 5, 0.10F, -12, 20, 100);
        check(negInHazard.level() == 110, "negative clearance must not amplify incoming hazard exposure");

        // Tick-exact scan-size independence for fractional clearance both inside and outside hazards.
        InfectionChannel splitInGain = new InfectionChannel(0, 0);
        for (int t = 1; t <= 20; t++) {
            splitInGain = splitInGain.advanceWithClearance(InfectionType.RADIATION, 5, 0.15F, 5, 1, t);
        }
        InfectionChannel batchInGain = new InfectionChannel(0, 0)
                .advanceWithClearance(InfectionType.RADIATION, 5, 0.15F, 5, 20, 20);
        check(splitInGain.equals(batchInGain) && batchInGain.level() == 13,
                "fractional clearance during net intake must be scan-size independent");

        InfectionChannel splitInLoss = new InfectionChannel(100, 0);
        for (int t = 1; t <= 20; t++) {
            splitInLoss = splitInLoss.advanceWithClearance(InfectionType.RADIATION, 5, 0.10F, 49, 1, t);
        }
        InfectionChannel batchInLoss = new InfectionChannel(100, 0)
                .advanceWithClearance(InfectionType.RADIATION, 5, 0.10F, 49, 20, 20);
        check(splitInLoss.equals(batchInLoss) && batchInLoss.level() == 98,
                "fractional clearance during net loss inside hazard must be scan-size independent");

        // Continuous per-tick external source with active equipment clearance (zero flicker when cancelled).
        InfectionChannel extCancelled = new InfectionChannel(0, 0);
        for (int t = 0; t < 20; t++) {
            extCancelled = extCancelled.exposeWithClearance(10, 1.0F / 20.0F, 40, 1);
            check(extCancelled.level() == 0, "equal active clearance must cancel continuous external dose every tick");
        }
        InfectionChannel extPartial = new InfectionChannel(0, 0);
        for (int t = 0; t < 20; t++) {
            extPartial = extPartial.exposeWithClearance(15, 1.0F / 20.0F, 40, 1);
        }
        check(extPartial.level() == 5, "15/s external source minus +10/s clearance nets 5/s across 20 ticks");
    }

    private static void checkFractionalDoses() {
        InfectionChannel small = new InfectionChannel(0, 0);
        for (int i = 0; i < 20; i++) {
            small = small.expose(1, 0.05F);
        }
        check(small.level() == 1, "95% protection must leak repeated small doses");
        check(small.equals(new InfectionChannel(0, 0).expose(20, 0.05F)),
                "dose rounding depends on batch size");
        InfectionChannel blocked = new InfectionChannel(3, 500).expose(10, 0.0F);
        check(blocked.level() == 3 && blocked.doseRemainder() == 500,
                "a fully neutralized dose must not enter the channel");
        InfectionChannel persisted = new InfectionChannel(7, 500);
        InfectionChannel reconstructed = new InfectionChannel(persisted.level(), persisted.doseRemainder());
        reconstructed = reconstructed.advance(InfectionType.BIO, 0, 1.0F, 4, 4);
        check(reconstructed.equals(new InfectionChannel(5, 500)),
                "restoring persisted state must preserve fractional dose and recover immediately");
        check(reconstructed.advance(InfectionType.BIO, 0, 1.0F, 10, 14)
                        .equals(new InfectionChannel(0, 0)),
                "full recovery must also clear fractional dose");
        check(small.expose(Long.MAX_VALUE, 1.0F).level() == 1000,
                "oversized exposure must cap without overflow");
    }

    /**
     * Regression for PlayerTickEvent.END / ServerTickEvent.END continuous sources
     * (unstable container, raid boundary, blowout): on every 4-tick AnomalyManager
     * scan at LevelTickEvent.END, {@code lastExternalTick == now - 1} while all 4
     * ticks of the window were already exposed. Previously {@code now - lastExternal}
     * reported 1 unexposed tick per scan, wiping {@code doseRemainder} at level 0
     * and completely blocking buildup below 5 units/sec (e.g. T1 unstable case in
     * any 60%+ tier-2 radiation suit).
     */
    private static void checkPostLevelTickExternalSources() {
        check(InfectionChannel.unexposedTicksAfterExternal(4, 4, 7, 8) == 0,
                "PlayerTick/ServerTick source covering all 4 ticks (lastExternal == now - 1) must have 0 unexposed ticks");
        check(InfectionChannel.unexposedTicksAfterExternal(4, 4, 8, 8) == 0,
                "LevelTick source covering all 4 ticks (lastExternal == now) must have 0 unexposed ticks");
        check(InfectionChannel.unexposedTicksAfterExternal(4, 1, 4, 8) == 3,
                "dropping a post-level source after tick 4 must immediately recover 3 unexposed ticks at tick 8");
        check(InfectionChannel.unexposedTicksAfterExternal(4, 2, 6, 8) == 2,
                "leaving a level-tick source after tick 6 must immediately recover 2 unexposed ticks at tick 8");
        check(InfectionChannel.unexposedTicksAfterExternal(4, 0, 7, 8) == 4,
                "zero external ticks in the window must recover the full scan interval");
        check(InfectionChannel.unexposedTicksAfterExternal(4, 4, 3, 8) == 4,
                "stale external tick outside the scan window must not suppress recovery");

        // Simulate 60 seconds (1200 ticks) of carrying a T1 unstable container (10/s, TIER_4)
        // in 60% (4.0/s) and 75% (2.5/s) radiation suits with LevelTick passive scans every 4 ticks
        // executing BEFORE PlayerTick on the same tick.
        InfectionChannel suit60 = new InfectionChannel(0, 0);
        InfectionChannel suit75 = new InfectionChannel(0, 0);
        int extCount = 0;
        long lastExt = Long.MIN_VALUE;
        for (long tick = 0; tick < 1200; tick++) {
            if (tick > 0 && tick % 4 == 0) {
                int unexposed = InfectionChannel.unexposedTicksAfterExternal(4, extCount, lastExt, tick);
                extCount = 0;
                if (unexposed > 0) {
                    suit60 = suit60.advanceWithClearance(InfectionType.RADIATION, 0, 0.40F, 0, unexposed, unexposed, tick);
                    suit75 = suit75.advanceWithClearance(InfectionType.RADIATION, 0, 0.25F, 0, unexposed, unexposed, tick);
                }
            }
            // PlayerTickEvent.END runs after LevelTickEvent.END on the same server tick.
            suit60 = suit60.exposeWithClearance(10, 0.40F / 20.0F, 0, 1);
            suit75 = suit75.exposeWithClearance(10, 0.25F / 20.0F, 0, 1);
            extCount++;
            lastExt = tick;
        }
        check(suit60.level() == 240, "T1 unstable case in 60% suit must reach 240 rad in 60s, got " + suit60.level());
        check(suit75.level() == 150, "T1 unstable case in 75% suit must reach 150 rad in 60s, got " + suit75.level());
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
