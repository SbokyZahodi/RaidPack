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

    /**
     * Small glyph drawn beside the health strip so the two scales stay
     * self-explanatory on the watch face.
     */
    public static final boolean[][] HEALTH_ICON = icon(
            ".##.##",
            "######",
            "######",
            ".####.",
            "..##..");
    /**
     * Fork glyph beside the hunger strip: the same reading as a food bar,
     * without stray text on the display.
     */
    public static final boolean[][] HUNGER_ICON = icon(
            "#.#.#",
            "#.#.#",
            "#####",
            "..#..",
            "..#..");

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

    private static boolean[][] icon(String... rows) {
        if (rows.length == 0 || rows[0].isEmpty()) {
            throw new IllegalArgumentException("Icon needs at least one cell.");
        }
        int columns = rows[0].length();
        boolean[][] cells = new boolean[rows.length][columns];
        for (int row = 0; row < rows.length; row++) {
            if (rows[row].length() != columns) {
                throw new IllegalArgumentException("Ragged icon row " + row + ".");
            }
            for (int column = 0; column < columns; column++) {
                cells[row][column] = rows[row].charAt(column) == '#';
            }
        }
        return cells;
    }
}
