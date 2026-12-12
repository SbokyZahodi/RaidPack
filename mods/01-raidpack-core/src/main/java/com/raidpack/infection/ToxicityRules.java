package com.raidpack.infection;

import java.util.Locale;

/**
 * Pure-Java rules for drug-induced toxicity (0..1000): medicine effectiveness
 * and healing speed penalties, character debuff thresholds, and timed detox
 * courses. Drug toxicity impairs medicine and physical condition without
 * directly draining health or killing the player.
 */
public final class ToxicityRules {
    public static final int MAX_VALUE = 1000;
    /** Normal physiological blood pH in hundredths (7.40). */
    public static final int BLOOD_PH_NORMAL_HUNDREDTHS = 740;
    /** Severe acidosis blood pH at max toxicity in hundredths (6.80). */
    public static final int BLOOD_PH_MIN_HUNDREDTHS = 680;
    /** Total blood pH drop across the 0..1000 toxicity scale (0.60 pH). */
    public static final int BLOOD_PH_SPAN_HUNDREDTHS = BLOOD_PH_NORMAL_HUNDREDTHS - BLOOD_PH_MIN_HUNDREDTHS;
    /** Accumulation threshold where toxicity begins impairing medicine. */
    public static final int HEALING_PENALTY_THRESHOLD = 200;
    /** Toxicity value at which the healing slowdown reaches its full cap. */
    public static final int HEALING_PENALTY_MAX_AT = 800;
    /** Maximum slowdown applied to active healing speed (50% slower at 800+). */
    public static final float MAX_HEALING_PENALTY = 0.50F;
    /** Floor on medicine effectiveness at maximum toxicity (35% of base effect). */
    public static final float MIN_MEDICINE_EFFICIENCY = 0.35F;
    /** Severe acidosis threshold (pH 7.10): triggers weakness, distress sway and red watch readout. */
    public static final int DAMAGE_THRESHOLD = 500;
    /** Threshold where arm fatigue / sluggishness debuff kicks in (pH ~7.01). */
    public static final int FATIGUE_THRESHOLD = 650;
    /** Critical acidosis threshold (pH 6.95): escalates weakness and collapses sprint. */
    public static final int CRITICAL_THRESHOLD = 750;
    /** Passive clearance cadence: 1 unit every 5 ticks (4 units/sec). */
    public static final int CLEAR_PERIOD_TICKS = 5;
    private static final int CLEARANCE_PRECISION = 400;

    public record ClearanceStep(int cleared, int nextRemainder) {
    }

    private ToxicityRules() {
    }

    public static int clamp(int value) {
        return Math.max(0, Math.min(MAX_VALUE, value));
    }

    public static int add(int current, int amount) {
        if (amount <= 0) {
            return clamp(current);
        }
        return clamp((int) Math.min(MAX_VALUE, (long) clamp(current) + amount));
    }

    public static int reduce(int current, int amount) {
        if (amount <= 0) {
            return clamp(current);
        }
        return clamp(clamp(current) - amount);
    }

    /**
     * Scales incoming medicine toxicity using artefact detoxification quarters:
     * positive detoxification lowers gained toxicity (down to 40%), negative
     * increases it (up to 130%).
     */
    public static int scaleDose(int dose, int detoxificationQuarters) {
        if (dose <= 0) {
            return 0;
        }
        int clamped = Math.max(-120, Math.min(240, detoxificationQuarters));
        double factor = 1.0D - clamped / 400.0D;
        return Math.max(1, (int) Math.round(dose * factor));
    }

    /**
     * Multiplier in [0.50, 1.00] applied to active healing course speed from
     * current toxicity: untouched below 200, scaling linearly to 0.50 at 800+.
     */
    public static float healingSpeedMultiplier(int value) {
        int clamped = clamp(value);
        if (clamped < HEALING_PENALTY_THRESHOLD) {
            return 1.0F;
        }
        float progress = Math.min(1.0F,
                (clamped - HEALING_PENALTY_THRESHOLD)
                        / (float) (HEALING_PENALTY_MAX_AT - HEALING_PENALTY_THRESHOLD));
        return Math.max(1.0F - MAX_HEALING_PENALTY, 1.0F - progress * MAX_HEALING_PENALTY);
    }

    /**
     * Multiplier in [0.35, 1.00] applied to medicine potency (total HP restored,
     * stimulant durations, and infection detox amounts): untouched below 200,
     * falling linearly to 0.35 at 1000. Enterosorbent is exempt.
     */
    public static float medicineEfficiencyMultiplier(int value) {
        int clamped = clamp(value);
        if (clamped < HEALING_PENALTY_THRESHOLD) {
            return 1.0F;
        }
        float progress = Math.min(1.0F,
                (clamped - HEALING_PENALTY_THRESHOLD)
                        / (float) (MAX_VALUE - HEALING_PENALTY_THRESHOLD));
        return Math.max(MIN_MEDICINE_EFFICIENCY, 1.0F - progress * (1.0F - MIN_MEDICINE_EFFICIENCY));
    }

    /** Weakness amplifier driven by severe/critical toxicity (-1 = none, 0 = I, 1 = II). */
    public static int weaknessAmplifier(int value) {
        int clamped = clamp(value);
        if (clamped >= CRITICAL_THRESHOLD) {
            return 1;
        }
        if (clamped >= DAMAGE_THRESHOLD) {
            return 0;
        }
        return -1;
    }

    /** Whether high toxicity applies the arm-fatigue status effect. */
    public static boolean hasFatigue(int value) {
        return clamp(value) >= FATIGUE_THRESHOLD;
    }

    /** Converts a toxicity amount (0..1000) to the corresponding blood pH shift in hundredths. */
    public static int bloodPhDeltaHundredths(int toxicityUnits) {
        if (toxicityUnits <= 0) {
            return 0;
        }
        return Math.max(1, (int) Math.round((long) toxicityUnits * BLOOD_PH_SPAN_HUNDREDTHS / (double) MAX_VALUE));
    }

    /** Formats a toxicity dose or purge as a signed blood pH change (e.g. "−0.09" or "+0.21"). */
    public static String formatBloodPhDelta(int toxicityUnits, boolean restores) {
        int hundredths = bloodPhDeltaHundredths(toxicityUnits);
        return String.format(Locale.ROOT, "%s%d.%02d",
                restores ? "+" : "−", hundredths / 100, hundredths % 100);
    }

    /** Units cleared naturally during {@code elapsedTicks} ending at {@code endTick}. */
    public static int clearanceFor(int elapsedTicks, long endTick) {
        if (elapsedTicks <= 0) {
            return 0;
        }
        long units = Math.floorDiv(endTick, CLEAR_PERIOD_TICKS)
                - Math.floorDiv(endTick - elapsedTicks, CLEAR_PERIOD_TICKS);
        return (int) Math.min(MAX_VALUE, Math.max(0L, units));
    }

    /**
     * Scales natural clearance by artefact detoxification quarters (positive
     * detoxification accelerates natural pH recovery by 2.5x its percent value,
     * up to 2.5x speed at +60% cap) and optional Cryogen 2x multiplier,
     * preserving fractional remainder between ticks.
     */
    public static ClearanceStep scaleClearance(int baseUnits, int detoxificationQuarters,
                                               boolean doubleRate, int remainder) {
        if (baseUnits <= 0) {
            return new ClearanceStep(0, Math.max(0, Math.min(CLEARANCE_PRECISION - 1, remainder)));
        }
        int clamped = Math.max(-120, Math.min(240, detoxificationQuarters));
        long bonus = clamped > 0 ? (clamped * 5L) / 2L : clamped;
        long rate = (CLEARANCE_PRECISION + bonus) * (doubleRate ? 2L : 1L);
        long safeRem = Math.max(0, Math.min(CLEARANCE_PRECISION - 1, remainder));
        long total = (long) baseUnits * rate + safeRem;
        int cleared = (int) Math.min(MAX_VALUE, total / CLEARANCE_PRECISION);
        int nextRem = (int) (total % CLEARANCE_PRECISION);
        return new ClearanceStep(cleared, nextRem);
    }

    /** Drug toxicity impairs medicine and condition without directly draining health. */
    public static float damageFor(int value) {
        return 0.0F;
    }

    /** Vocal symptom cadence (ticks) when drug toxicity reaches uncomfortable levels. */
    public static int symptomIntervalTicks(int value) {
        int clamped = clamp(value);
        if (clamped < 400) return 0;
        if (clamped < 600) return 260;
        if (clamped < 800) return 170;
        return 105;
    }

    /** Drug toxicity never deals direct health damage. */
    public static float damagePerTick(int value, float maxHealth) {
        return 0.0F;
    }

    /**
     * Exact integer units cleared at tick {@code step} (1..durationTicks) of a linear
     * {@code totalUnits} detox spread across {@code durationTicks}, preserving total sum.
     */
    public static int detoxStepUnits(int step, int totalUnits, int durationTicks) {
        if (step < 1 || step > durationTicks || totalUnits <= 0 || durationTicks <= 0) {
            return 0;
        }
        int prev = (int) (((long) (step - 1) * totalUnits) / durationTicks);
        int curr = (int) (((long) step * totalUnits) / durationTicks);
        return Math.max(0, curr - prev);
    }
}
