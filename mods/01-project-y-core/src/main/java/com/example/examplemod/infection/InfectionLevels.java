package com.example.examplemod.infection;

/** Immutable 0-1000 snapshot of all player contamination channels. */
public record InfectionLevels(int bio, int thermal, int radiation, int psi) {
    public static final int MAX_VALUE = 1000;
    /** Passive clearance for bio/radiation/psi, measured in units per tick. */
    public static final int PASSIVE_DECAY_PER_TICK = 1;
    /** Thermal contamination burns off quickly once no thermal field is nearby. */
    public static final int THERMAL_DECAY_PER_TICK = 8;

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

    /** Clears contamination during an elapsed server interval. */
    public InfectionLevels passiveDecay(boolean thermalField, int elapsedTicks) {
        if (elapsedTicks <= 0) {
            return this;
        }
        int normal = PASSIVE_DECAY_PER_TICK * elapsedTicks;
        int thermalLoss = thermalField ? 0 : THERMAL_DECAY_PER_TICK * elapsedTicks;
        return new InfectionLevels(
                sub(bio, normal),
                sub(thermal, thermalLoss),
                sub(radiation, normal),
                sub(psi, normal));
    }

    /** Damage dealt by one contamination pulse; four steps keep it readable. */
    public static float damageFor(int value) {
        if (value < 250) {
            return 0.0F;
        }
        if (value < 500) {
            return 0.5F;
        }
        if (value < 750) {
            return 1.0F;
        }
        if (value < 900) {
            return 2.0F;
        }
        return 4.0F;
    }

    /** Combined damage per pulse, capped so four channels cannot one-shot a player. */
    public float damagePerPulse() {
        return Math.min(6.0F,
                damageFor(bio) + damageFor(thermal)
                        + damageFor(radiation) + damageFor(psi));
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
