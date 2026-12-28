package com.raidpack.infection;

/**
 * One persistent channel, including fractional doses and the fractional
 * remainder of tick-exact contamination clearance (in units per second).
 */
public record InfectionChannel(int level, int doseRemainder, int clearanceRemainder) {
    private static final int DOSE_PRECISION = 1000;
    private static final int CLEARANCE_PRECISION = 400;
    private static final int COMMON_PRECISION = 2000;
    private static final int QUARTER_PER_TICK_COMMON = 25;
    /** Four quarter-units equal one contamination unit per second. */
    public static final int CLEARANCE_UNIT_QUARTERS = 4;
    /** Bounds on combined artefact + armor clearance bonus (-10/s .. +50/s). */
    public static final int MIN_CLEARANCE_QUARTERS = -40;
    public static final int MAX_CLEARANCE_QUARTERS = 200;
    /** Floor on natural recovery outside hazards (0.5/s) so negative artefacts slow without freezing. */
    private static final int MIN_PASSIVE_CLEARANCE_QUARTERS = 2;

    public InfectionChannel {
        level = Math.max(0, Math.min(InfectionLevels.MAX_VALUE, level));
        doseRemainder = Math.max(0, Math.min(DOSE_PRECISION - 1, doseRemainder));
        clearanceRemainder = Math.max(0, Math.min(CLEARANCE_PRECISION - 1, clearanceRemainder));
    }

    /** Legacy two-field form: no clearance remainder carried yet. */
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

    /**
     * Applies continuous exposure together with active positive equipment
     * clearance (quarter-units/sec) over {@code elapsedTicks} ticks.
     * Negative clearance never adds contamination.
     */
    public InfectionChannel exposeWithClearance(long amount, float multiplier,
                                                int clearanceQuarters, int elapsedTicks) {
        int activeClearQuarters = Math.max(0, Math.min(MAX_CLEARANCE_QUARTERS, clearanceQuarters));
        if (activeClearQuarters == 0 || elapsedTicks <= 0) {
            return expose(amount, multiplier);
        }
        double filtration = Float.isFinite(multiplier)
                ? Math.max(0.0, Math.min(4.0, multiplier)) : 1.0;
        long exposureCommon = amount <= 0 ? 0L
                : Math.round(Math.min(Integer.MAX_VALUE, amount) * filtration * COMMON_PRECISION);
        long clearanceCommon = (long) activeClearQuarters * QUARTER_PER_TICK_COMMON * elapsedTicks;
        return applyCommonDelta(exposureCommon - clearanceCommon);
    }

    /** Exposure blocks natural clearance only in its own channel; other channels still recover. */
    public InfectionChannel advance(InfectionType type, int exposurePerTick, float multiplier,
                                    int elapsedTicks, long endTick) {
        return advanceWithClearance(type, exposurePerTick, multiplier, 0, elapsedTicks, elapsedTicks, endTick);
    }

    /**
     * Advances contamination and tick-exact clearance in quarter-units per second.
     * Outside hazards, equipment clearance adds to natural recovery (floored at 0.5/s).
     * Inside hazards, positive equipment clearance actively counters incoming buildup;
     * negative clearance never adds contamination.
     */
    public InfectionChannel advanceWithClearance(InfectionType type, int exposurePerTick, float multiplier,
                                                 int clearanceQuarters, int elapsedTicks, long endTick) {
        return advanceWithClearance(type, exposurePerTick, multiplier, clearanceQuarters,
                elapsedTicks, elapsedTicks, endTick);
    }

    /**
     * Same as {@link #advanceWithClearance(InfectionType, int, float, int, int, long)},
     * allowing callers to cap how many ticks still need active equipment clearance
     * when per-tick external sources already applied part of the interval.
     */
    public InfectionChannel advanceWithClearance(InfectionType type, int exposurePerTick, float multiplier,
                                                 int clearanceQuarters, int elapsedTicks,
                                                 int clearanceTicks, long endTick) {
        if (elapsedTicks <= 0) {
            return this;
        }
        int clampedBonus = Math.max(MIN_CLEARANCE_QUARTERS, Math.min(MAX_CLEARANCE_QUARTERS, clearanceQuarters));
        int activeClearTicks = Math.max(0, Math.min(elapsedTicks, clearanceTicks));
        if (exposurePerTick > 0) {
            int activeClearQuarters = Math.max(0, clampedBonus);
            long exposureAmount = (long) exposurePerTick * elapsedTicks;
            if (activeClearQuarters == 0 || activeClearTicks == 0) {
                return expose(exposureAmount, multiplier);
            }
            return exposeWithClearance(exposureAmount, multiplier, activeClearQuarters, activeClearTicks);
        }
        int baseQuarters = InfectionLevels.baseClearancePerSecond(type) * CLEARANCE_UNIT_QUARTERS;
        int effectiveQuarters = Math.max(MIN_PASSIVE_CLEARANCE_QUARTERS, baseQuarters + clampedBonus);
        long total = (long) effectiveQuarters * 5L * elapsedTicks + clearanceRemainder;
        int recovered = (int) Math.min(InfectionLevels.MAX_VALUE, total / CLEARANCE_PRECISION);
        int remainder = (int) (total % CLEARANCE_PRECISION);
        int updated = Math.max(0, level - recovered);
        return new InfectionChannel(updated, updated == 0 ? 0 : doseRemainder,
                updated == 0 ? 0 : remainder);
    }

    /**
     * Unexposed ticks remaining in one {@code elapsedTicks} passive scan window
     * after accounting for unique ticks already covered by continuous external
     * sources (whether they ran before or after {@code AnomalyManager} on the
     * current tick).
     */
    public static int unexposedTicksAfterExternal(int elapsedTicks, int externalTicksInWindow,
                                                  long lastExternalTick, long now) {
        if (elapsedTicks <= 0) {
            return 0;
        }
        int covered = Math.max(0, Math.min(elapsedTicks, externalTicksInWindow));
        if (covered <= 0 || lastExternalTick < now - elapsedTicks || lastExternalTick > now) {
            return elapsedTicks;
        }
        return Math.max(0, elapsedTicks - covered);
    }

    private InfectionChannel applyCommonDelta(long netCommon) {
        if (netCommon == 0L) {
            return this;
        }
        long currentCommon = (long) level * COMMON_PRECISION
                + 2L * doseRemainder - 5L * clearanceRemainder;
        long totalCommon = currentCommon + netCommon;
        if (totalCommon <= 0L) {
            return new InfectionChannel(0, 0, 0);
        }
        long maxCommon = (long) InfectionLevels.MAX_VALUE * COMMON_PRECISION;
        if (totalCommon >= maxCommon) {
            return new InfectionChannel(InfectionLevels.MAX_VALUE, 0, 0);
        }
        if (netCommon > 0L) {
            int nextLevel = (int) (totalCommon / COMMON_PRECISION);
            int rem = (int) (totalCommon % COMMON_PRECISION);
            if ((rem & 1) == 0) {
                return new InfectionChannel(nextLevel, rem / 2, 0);
            }
            if (rem + 5 < COMMON_PRECISION) {
                return new InfectionChannel(nextLevel, (rem + 5) / 2, 1);
            }
            return new InfectionChannel(nextLevel + 1, (rem - (COMMON_PRECISION - 5)) / 2, 1);
        }
        int nextLevel = (int) ((totalCommon + COMMON_PRECISION - 1L) / COMMON_PRECISION);
        int rem = (int) ((long) nextLevel * COMMON_PRECISION - totalCommon);
        int d = switch (rem % 5) {
            case 0 -> 0;
            case 1 -> 2;
            case 2 -> 4;
            case 3 -> 1;
            default -> 3;
        };
        int c = (rem + 2 * d) / 5;
        if (c < CLEARANCE_PRECISION) {
            return new InfectionChannel(nextLevel, d, c);
        }
        return new InfectionChannel(nextLevel - 1, d, c - CLEARANCE_PRECISION);
    }
}
