package com.example.examplemod.content.watch;

/**
 * Vital strips on the watch face: health above the digits, hunger below them.
 *
 * <p>The field HUD no longer draws these scales, so the watch is their only
 * readout; this record keeps the ratios and the threshold colours independent
 * of the renderer so they can be checked without starting a game.</p>
 */
public record WatchVitals(float health, float absorption, float hunger, int healthColor, int hungerColor) {
    /** Pale cold readout, matching the HUD text colour family. */
    public static final int HEALTH_COLOR = 0xEFEBDF;
    /** Warm red at or below a quarter of max health, matching the old HUD threshold. */
    public static final int HEALTH_CRITICAL_COLOR = 0xE1806E;
    /** Amber, the sprint resource. */
    public static final int HUNGER_COLOR = 0xE6B466;
    /** Pale shield tint above the health strip. */
    public static final int ABSORPTION_COLOR = 0xC6D2CB;
    public static final float CRITICAL_HEALTH = .25F;
    public static final int MAX_FOOD = 20;

    public static WatchVitals of(float health, float maxHealth, float absorption, int foodLevel) {
        float healthRatio = ratio(health, maxHealth);
        return new WatchVitals(healthRatio, ratio(absorption, maxHealth), clamp(foodLevel / (float) MAX_FOOD),
                healthRatio <= CRITICAL_HEALTH ? HEALTH_CRITICAL_COLOR : HEALTH_COLOR, HUNGER_COLOR);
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
