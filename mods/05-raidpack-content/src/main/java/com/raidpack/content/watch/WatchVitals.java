package com.raidpack.content.watch;

import com.raidpack.infection.ToxicityRules;
import java.util.Locale;

/**
 * Vital readouts on the watch face: health above the digits, hunger and a blood
 * pH biosensor for drug toxicity below them.
 *
 * <p>The field HUD no longer draws these scales, so the watch is their only
 * readout; this record keeps the ratios, pH readout and threshold colours
 * independent of the renderer so they can be checked without starting a game.</p>
 */
public record WatchVitals(float health, float absorption, float hunger, float toxicity, int bloodPhHundredths,
                          int healthColor, int hungerColor, int toxicityColor,
                          int phLabelColor, int phValueColor) {
    /** Pale cold readout, matching the HUD text colour family. */
    public static final int HEALTH_COLOR = 0xEFEBDF;
    /** Warm red at or below a quarter of max health, matching the old HUD threshold. */
    public static final int HEALTH_CRITICAL_COLOR = 0xE1806E;
    /** Amber, the sprint resource. */
    public static final int HUNGER_COLOR = 0xE6B466;
    /** Pale shield tint above the health strip. */
    public static final int ABSORPTION_COLOR = 0xC6D2CB;
    /** Quiet muted slate-teal when no drug toxicity is present. */
    public static final int TOXICITY_EMPTY_COLOR = 0x4E645B;
    /** Subtle prefix tint for the "pH" label at normal blood acidity. */
    public static final int PH_LABEL_MUTED_COLOR = 0x5E756C;
    /** Calm pale readout for normal 7.40 blood pH. */
    public static final int PH_NORMAL_VALUE_COLOR = 0x8AA69C;
    /** Calm toxic green below the healing-slowdown threshold (7.39..7.29). */
    public static final int TOXICITY_SAFE_COLOR = 0x8ED162;
    /** Prefix tint while mild drug toxicity is present. */
    public static final int PH_LABEL_SAFE_COLOR = 0x769488;
    /** Bright yellow-lime while toxicity slows active healing courses (7.28..7.11). */
    public static final int TOXICITY_WARNING_COLOR = 0xC7DF4E;
    /** Prefix tint in the healing-slowdown zone. */
    public static final int PH_LABEL_WARNING_COLOR = 0x9AA86E;
    /** Critical coral-red once toxicity begins draining health (7.10..6.80). */
    public static final int TOXICITY_CRITICAL_COLOR = HEALTH_CRITICAL_COLOR;
    /** Prefix tint in the acidosis / health-drain zone. */
    public static final int PH_LABEL_CRITICAL_COLOR = 0xB87A70;
    /** Normal physiological blood pH in hundredths (7.40). */
    public static final int BLOOD_PH_NORMAL_HUNDREDTHS = ToxicityRules.BLOOD_PH_NORMAL_HUNDREDTHS;
    /** Severe acidosis blood pH at max toxicity in hundredths (6.80). */
    public static final int BLOOD_PH_MIN_HUNDREDTHS = ToxicityRules.BLOOD_PH_MIN_HUNDREDTHS;
    public static final float CRITICAL_HEALTH = .25F;
    public static final int MAX_FOOD = 20;

    public static WatchVitals of(float health, float maxHealth, float absorption, int foodLevel) {
        return of(health, maxHealth, absorption, foodLevel, 0);
    }

    public static WatchVitals of(float health, float maxHealth, float absorption, int foodLevel, int toxicityLevel) {
        float healthRatio = ratio(health, maxHealth);
        int clampedToxicity = ToxicityRules.clamp(toxicityLevel);
        float toxicityRatio = clamp(clampedToxicity / (float) ToxicityRules.MAX_VALUE);
        int phHundredths = bloodPhHundredthsFor(clampedToxicity);
        int toxColor = toxicityColorFor(clampedToxicity);
        return new WatchVitals(healthRatio, ratio(absorption, maxHealth), clamp(foodLevel / (float) MAX_FOOD),
                toxicityRatio, phHundredths,
                healthRatio <= CRITICAL_HEALTH ? HEALTH_CRITICAL_COLOR : HEALTH_COLOR,
                HUNGER_COLOR,
                toxColor,
                phLabelColorFor(clampedToxicity),
                clampedToxicity <= 0 ? PH_NORMAL_VALUE_COLOR : toxColor);
    }

    /**
     * Maps server toxicity (0..1000) to blood pH in hundredths (740..680, i.e. 7.40..6.80).
     * Ceiling division ensures values strictly below the 200 and 500 gameplay thresholds
     * never display 7.28 or 7.10 prematurely.
     */
    public static int bloodPhHundredthsFor(int toxicityLevel) {
        int clamped = ToxicityRules.clamp(toxicityLevel);
        long spanThousandths = (long) (BLOOD_PH_NORMAL_HUNDREDTHS - BLOOD_PH_MIN_HUNDREDTHS) * 100L;
        long numerator = (long) BLOOD_PH_NORMAL_HUNDREDTHS * 100L
                - (spanThousandths * clamped) / ToxicityRules.MAX_VALUE;
        int hundredths = (int) ((numerator + 99L) / 100L);
        return Math.max(BLOOD_PH_MIN_HUNDREDTHS, Math.min(BLOOD_PH_NORMAL_HUNDREDTHS, hundredths));
    }

    public String bloodPhText() {
        return String.format(Locale.ROOT, "%d.%02d", bloodPhHundredths / 100, bloodPhHundredths % 100);
    }

    private static int toxicityColorFor(int clampedToxicity) {
        if (clampedToxicity <= 0) {
            return TOXICITY_EMPTY_COLOR;
        }
        if (clampedToxicity >= ToxicityRules.DAMAGE_THRESHOLD) {
            return TOXICITY_CRITICAL_COLOR;
        }
        if (clampedToxicity >= ToxicityRules.HEALING_PENALTY_THRESHOLD) {
            return TOXICITY_WARNING_COLOR;
        }
        return TOXICITY_SAFE_COLOR;
    }

    private static int phLabelColorFor(int clampedToxicity) {
        if (clampedToxicity <= 0) {
            return PH_LABEL_MUTED_COLOR;
        }
        if (clampedToxicity >= ToxicityRules.DAMAGE_THRESHOLD) {
            return PH_LABEL_CRITICAL_COLOR;
        }
        if (clampedToxicity >= ToxicityRules.HEALING_PENALTY_THRESHOLD) {
            return PH_LABEL_WARNING_COLOR;
        }
        return PH_LABEL_SAFE_COLOR;
    }

    /** Clamps a ratio to the drawable 0..1 range. */
    public static float clamp(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }

    /** A degenerate maximum must read as an empty strip rather than a full one. */
    private static float ratio(float value, float max) {
        return max > 0.0F ? clamp(value / max) : 0.0F;
    }

}
