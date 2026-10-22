package com.example.examplemod.infection;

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
        checkExposureAndRecovery();
        checkFractionalDoses();
        System.out.println("Infection levels passed: dose carry, exposure, immediate recovery, fast cooling, damage and treatment.");
    }

    private static void checkDamageBoundaries() {
        int[] thresholds = {200, 400, 650, 850};
        float[] damage = {0.0F, 0.5F, 1.25F, 2.5F, 4.0F};
        for (int i = 0; i < thresholds.length; i++) {
            check(InfectionLevels.damageFor(thresholds[i] - 1) == damage[i]
                            && InfectionLevels.damageFor(thresholds[i]) == damage[i + 1],
                    "damage boundary changed at " + thresholds[i]);
        }
        check(new InfectionLevels(1000, 1000, 1000, 1000).damagePerPulse() == 6.0F,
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
        check(Math.abs(critical.damagePerTick(100.0F) * 20 - 30.0F) < 0.00001F,
                "combined loss must be capped at thirty percent max HP per second");
    }

    private static void checkExposureAndRecovery() {
        InfectionChannel channel = new InfectionChannel(500, 0);
        channel = channel.advance(InfectionType.RADIATION, 1, 1.0F, 4, 4);
        check(channel.level() == 504, "weak exposure must accumulate without concurrent clearance");
        channel = channel.advance(InfectionType.RADIATION, 0, 1.0F, 4, 8);
        check(channel.level() == 503, "radiation must recover on the first scan after leaving");
        channel = channel.advance(InfectionType.RADIATION, 1, 1.0F, 4, 12);
        check(channel.level() == 507, "re-entry must resume accumulation without clearance");
        channel = channel.advance(InfectionType.RADIATION, 0, 1.0F, 4, 16);
        check(channel.level() == 506, "leaving again must not introduce a recovery cooldown");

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
                case BIO, PSI -> 2;
                case RADIATION -> 1;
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
                case BIO, PSI -> 10;
                case RADIATION -> 5;
                case THERMAL -> 100;
            };
            check(InfectionLevels.clearanceFor(type, 20, 100) == expectedLoss,
                    "wrong per-second recovery for " + type);
            check(new InfectionChannel(10, 0)
                            .advance(type, 0, 1.0F, Integer.MAX_VALUE, 0).level() == 0,
                    "long recovery must floor at zero without overflow for " + type);
        }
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

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
