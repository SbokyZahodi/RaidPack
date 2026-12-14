package com.raidpack.infection;

/** Immutable 0-1000 snapshot of all player contamination channels. */
public record InfectionLevels(int bio, int thermal, int radiation, int psi) {
    public static final int MAX_VALUE = 1000;
    public static final int DAMAGE_THRESHOLD = 200;
    public static final int CRITICAL_THRESHOLD = 650;

    public InfectionLevels {
        bio = clamp(bio);
        thermal = clamp(thermal);
        radiation = clamp(radiation);
        psi = clamp(psi);
    }

    public static InfectionLevels zero() {
        return new InfectionLevels(0, 0, 0, 0);
    }

    public int get(InfectionType type) {
        return switch (type) {
            case BIO -> bio;
            case THERMAL -> thermal;
            case RADIATION -> radiation;
            case PSI -> psi;
        };
    }

    public InfectionLevels add(InfectionType type, int amount) {
        if (type == null || amount <= 0) {
            return this;
        }
        return switch (type) {
            case BIO -> new InfectionLevels(add(bio, amount), thermal, radiation, psi);
            case THERMAL -> new InfectionLevels(bio, add(thermal, amount), radiation, psi);
            case RADIATION -> new InfectionLevels(bio, thermal, add(radiation, amount), psi);
            case PSI -> new InfectionLevels(bio, thermal, radiation, add(psi, amount));
        };
    }

    /** Lowers one channel, floored at zero (medical treatment). */
    public InfectionLevels reduce(InfectionType type, int amount) {
        if (type == null || amount <= 0) {
            return this;
        }
        return switch (type) {
            case BIO -> new InfectionLevels(sub(bio, amount), thermal, radiation, psi);
            case THERMAL -> new InfectionLevels(bio, sub(thermal, amount), radiation, psi);
            case RADIATION -> new InfectionLevels(bio, thermal, sub(radiation, amount), psi);
            case PSI -> new InfectionLevels(bio, thermal, radiation, sub(psi, amount));
        };
    }

    /** Replaces one channel without touching the others. */
    public InfectionLevels with(InfectionType type, int value) {
        return switch (type) {
            case BIO -> new InfectionLevels(value, thermal, radiation, psi);
            case THERMAL -> new InfectionLevels(bio, value, radiation, psi);
            case RADIATION -> new InfectionLevels(bio, thermal, value, psi);
            case PSI -> new InfectionLevels(bio, thermal, radiation, value);
        };
    }

    /** Natural passive clearance rate outside hazard zones, in units per second. */
    public static int baseClearancePerSecond(InfectionType type) {
        return switch (type) {
            case BIO, PSI, RADIATION -> 10;
            case THERMAL -> 100;
        };
    }

    /**
     * Units cleared during an unexposed interval ending at the given server tick.
     * Counting crossed tick boundaries preserves recovery across short scans:
     * bio/psi/radiation lose 10/s, thermal 100/s, regardless of scan size.
     */
    public static int clearanceFor(InfectionType type, int elapsedTicks, long endTick) {
        if (elapsedTicks <= 0) {
            return 0;
        }
        int period = switch (type) {
            case BIO, PSI, RADIATION -> 2;
            case THERMAL -> 1;
        };
        long units = Math.floorDiv(endTick, period)
                - Math.floorDiv(endTick - elapsedTicks, period);
        return (int) Math.min(MAX_VALUE, type == InfectionType.THERMAL ? units * 5L : units);
    }

    /** Damage rate at the reference maximum of 20 HP, after the dose is inside the body. */
    public static float damageFor(int value) {
        if (value < DAMAGE_THRESHOLD) {
            return 0.0F;
        }
        if (value < 400) {
            return 0.30F;
        }
        if (value < CRITICAL_THRESHOLD) {
            return 0.75F;
        }
        if (value < 850) {
            return 1.50F;
        }
        return 2.50F;
    }

    /** Combined reference damage per second, capped at 20% max HP per second. */
    public float damagePerPulse() {
        return Math.min(4.0F,
                damageFor(bio) + damageFor(thermal)
                        + damageFor(radiation) + damageFor(psi));
    }

    /** Fractional health loss at 20 TPS; independent of the anomaly scan cadence. */
    public float damagePerTick(float maxHealth) {
        return Math.max(0.0F, maxHealth) * damagePerPulse() / 400.0F;
    }

    public int symptomSeverity() {
        return Math.max(Math.max(bio, thermal), Math.max(radiation, psi));
    }

    /** Randomised by the caller; even critical illness leaves room between vocals. */
    public int symptomIntervalTicks() {
        int severity = symptomSeverity();
        if (severity < DAMAGE_THRESHOLD) return 0;
        if (severity < 400) return 280;
        if (severity < CRITICAL_THRESHOLD) return 180;
        if (severity < 850) return 120;
        return 80;
    }

    private static int sub(int current, int amount) {
        return (int) Math.max(0L, (long) current - amount);
    }

    private static int add(int current, int amount) {
        return (int) Math.min(MAX_VALUE, (long) current + amount);
    }

    private static int clamp(int value) {
        return Math.max(0, Math.min(MAX_VALUE, value));
    }
}
