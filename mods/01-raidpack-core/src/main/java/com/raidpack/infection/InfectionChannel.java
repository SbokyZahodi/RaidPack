package com.raidpack.infection;

/**
 * One persistent channel, including fractional doses and the fractional
 * remainder of artefact-scaled passive clearance.
 */
public record InfectionChannel(int level, int doseRemainder, int clearanceRemainder) {
    private static final int DOSE_PRECISION = 1000;
    private static final int CLEARANCE_PRECISION = 400;

    public InfectionChannel {
        level = Math.max(0, Math.min(InfectionLevels.MAX_VALUE, level));
        doseRemainder = Math.max(0, Math.min(DOSE_PRECISION - 1, doseRemainder));
        clearanceRemainder = Math.max(0, Math.min(CLEARANCE_PRECISION - 1, clearanceRemainder));
    }

    /** Legacy two-field form: no scaled-clearance remainder carried yet. */
    public InfectionChannel(int level, int doseRemainder) {
        this(level, doseRemainder, 0);
    }

    public InfectionChannel expose(long amount, float multiplier) {
        if (amount <= 0) {
            return this;
        }
        double filtration = Float.isFinite(multiplier)
                ? Math.max(0.0, Math.min(4.0, multiplier)) : 1.0;
        long dose = doseRemainder + Math.round(
                Math.min(Integer.MAX_VALUE, amount) * filtration * DOSE_PRECISION);
        int accumulated = (int) Math.min(InfectionLevels.MAX_VALUE, level + dose / DOSE_PRECISION);
        return new InfectionChannel(accumulated, (int) (dose % DOSE_PRECISION), clearanceRemainder);
    }

    /** Exposure blocks clearance only in its own channel; other channels still recover. */
    public InfectionChannel advance(InfectionType type, int exposurePerTick, float multiplier,
                                    int elapsedTicks, long endTick) {
        return advanceWithClearance(type, exposurePerTick, multiplier, 0, elapsedTicks, endTick);
    }

    /** Passive clearance scaled by artefact quarter-percent value, carrying fractional remainder. */
    public InfectionChannel advanceWithClearance(InfectionType type, int exposurePerTick, float multiplier,
                                                 int clearanceQuarters, int elapsedTicks, long endTick) {
        if (elapsedTicks <= 0) {
            return this;
        }
        if (exposurePerTick > 0) {
            return expose((long) exposurePerTick * elapsedTicks, multiplier);
        }
        int quarters = Math.max(-100, Math.min(200, clearanceQuarters));
        int baseRecovered = InfectionLevels.clearanceFor(type, elapsedTicks, endTick);
        long total = (long) baseRecovered * (CLEARANCE_PRECISION + quarters) + clearanceRemainder;
        int recovered = (int) Math.min(Integer.MAX_VALUE, total / CLEARANCE_PRECISION);
        int remainder = (int) (total % CLEARANCE_PRECISION);
        int updated = Math.max(0, level - recovered);
        return new InfectionChannel(updated, updated == 0 ? 0 : doseRemainder,
                updated == 0 ? 0 : remainder);
    }
}
