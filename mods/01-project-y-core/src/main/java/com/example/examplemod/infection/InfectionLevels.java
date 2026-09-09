package com.example.examplemod.infection;

/** Immutable 0-100 snapshot of all player contamination channels. */
public record InfectionLevels(int bio, int thermal, int radiation, int psi) {
    public static final int MAX_VALUE = 100;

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
