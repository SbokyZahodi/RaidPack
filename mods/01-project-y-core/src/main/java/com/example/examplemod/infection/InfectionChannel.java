package com.example.examplemod.infection;

/** One persistent channel, including fractional doses. */
public record InfectionChannel(int level, int doseRemainder) {
    private static final int DOSE_PRECISION = 1000;

    public InfectionChannel {
        level = Math.max(0, Math.min(InfectionLevels.MAX_VALUE, level));
        doseRemainder = Math.max(0, Math.min(DOSE_PRECISION - 1, doseRemainder));
    }

    /**
     * Filtration keeps sub-unit doses, so sealed suits leak without rounding
     * immunity. The 4x ceiling leaves room for artefact contamination penalties
     * (the only source above 1x); suits never filter harder than 1x.
     */
    public InfectionChannel expose(long amount, float multiplier) {
        if (amount <= 0) {
            return this;
        }
        double filtration = Float.isFinite(multiplier)
                ? Math.max(0.0, Math.min(4.0, multiplier)) : 1.0;
        long dose = doseRemainder + Math.round(
                Math.min(Integer.MAX_VALUE, amount) * filtration * DOSE_PRECISION);
        int accumulated = (int) Math.min(InfectionLevels.MAX_VALUE, level + dose / DOSE_PRECISION);
        return new InfectionChannel(accumulated, (int) (dose % DOSE_PRECISION));
    }

    /** Exposure blocks clearance only in its own channel; other channels still recover. */
    public InfectionChannel advance(InfectionType type, int exposurePerTick, float multiplier,
                                    int elapsedTicks, long endTick) {
        if (elapsedTicks <= 0) {
            return this;
        }
        if (exposurePerTick > 0) {
            return expose((long) exposurePerTick * elapsedTicks, multiplier);
        }
        int recovered = InfectionLevels.clearanceFor(type, elapsedTicks, endTick);
        int updated = Math.max(0, level - recovered);
        return new InfectionChannel(updated, updated == 0 ? 0 : doseRemainder);
    }
}
