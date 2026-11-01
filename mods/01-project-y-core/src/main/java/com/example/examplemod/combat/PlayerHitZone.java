package com.example.examplemod.combat;

/** Server-owned location multipliers, relative to an ordinary torso hit. */
public enum PlayerHitZone {
    BODY(1.0F), ARM(0.6F), LEG(0.6F), HEAD(1.8F);

    private final float multiplier;
    PlayerHitZone(float multiplier) { this.multiplier = multiplier; }
    public float multiplier() { return multiplier; }

    /** Normalized contact height and lateral distance in units of body width. */
    public static PlayerHitZone classify(boolean headshot, boolean upright, double height, double lateral) {
        if (headshot) return HEAD;
        // TaCZ owns the head test, including lag compensation. Do not invent a head hit from height.
        if (!upright || !Double.isFinite(height) || !Double.isFinite(lateral)) return BODY;
        if (height < 0 || height > 1) return BODY;
        if (height < 0.48) return LEG;
        if (height < 0.82 && Math.abs(lateral) > 0.32) return ARM;
        return BODY;
    }

    public static PlayerHitZone fromOrdinal(int ordinal) {
        return ordinal >= 0 && ordinal < values().length ? values()[ordinal] : BODY;
    }
}
