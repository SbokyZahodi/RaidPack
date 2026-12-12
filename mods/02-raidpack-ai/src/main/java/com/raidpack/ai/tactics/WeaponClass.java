package com.raidpack.ai.tactics;

import java.util.Locale;

/**
 * Weapon combat archetypes used by NPC tactics to pick engagement distances,
 * push cadence and suppression rhythm. Pure Java.
 */
public enum WeaponClass {
    /** Shotguns, SMGs, pistols: push closer via short bounds, rapid snap-fire. */
    CLOSE(8.0, 13.0, 3.0, 15.0, 0.85, 0.75, true),
    /** Assault rifles, carbines, LMGs: mid-range cover fights and flanking. */
    ASSAULT(17.0, 24.0, 9.0, 29.0, 1.00, 1.00, false),
    /** Snipers and DMRs: hold long range, disengage if rushed, deliberate shots. */
    LONG(30.0, 38.0, 16.0, 52.0, 1.35, 0.85, false);

    private final double healthyRange;
    private final double woundedRange;
    private final double minComfortRange;
    private final double maxComfortRange;
    private final double burstPauseScale;
    private final double suppressionScale;
    private final boolean aggressivePush;

    WeaponClass(double healthyRange, double woundedRange, double minComfortRange, double maxComfortRange,
                double burstPauseScale, double suppressionScale, boolean aggressivePush) {
        this.healthyRange = healthyRange;
        this.woundedRange = woundedRange;
        this.minComfortRange = minComfortRange;
        this.maxComfortRange = maxComfortRange;
        this.burstPauseScale = burstPauseScale;
        this.suppressionScale = suppressionScale;
        this.aggressivePush = aggressivePush;
    }

    public double preferredRange(double healthRatio, int salt) {
        double base = healthRatio < 0.45 ? woundedRange : healthyRange;
        double spread = this == LONG ? 3.0 : this == ASSAULT ? 2.0 : 1.25;
        return base + Math.floorMod(salt, 4) * spread;
    }

    public double minComfortRange() { return minComfortRange; }
    public double maxComfortRange() { return maxComfortRange; }
    public double burstPauseScale() { return burstPauseScale; }
    public double suppressionScale() { return suppressionScale; }
    public boolean aggressivePush() { return aggressivePush; }

    /** Classifies a TaCZ gun type string and/or gun id into a tactical weapon archetype. */
    public static WeaponClass classify(String gunType, String gunId) {
        String type = gunType == null ? "" : gunType.trim().toLowerCase(Locale.ROOT);
        switch (type) {
            case "shotgun", "smg", "pistol" -> { return CLOSE; }
            case "sniper", "dmr" -> { return LONG; }
            case "mg", "lmg" -> { return ASSAULT; }
            default -> {}
        }
        String id = gunId == null ? "" : gunId.trim().toLowerCase(Locale.ROOT);
        if (id.contains("sniper") || id.contains("svd") || id.contains("vss") || id.contains("sv98")
                || id.contains("awp") || id.contains("m107") || id.contains("m700") || id.contains("sks")
                || id.contains("mk14") || id.contains("spr15") || id.contains("m14") || id.contains("dmr")) {
            return LONG;
        }
        if (id.contains("shotgun") || id.contains("m870") || id.contains("spas") || id.contains("saiga")
                || id.contains("aa12") || id.contains("db_") || id.contains("mp5") || id.contains("ump")
                || id.contains("uzi") || id.contains("p90") || id.contains("vector") || id.contains("bizon")
                || id.contains("ppsh") || id.contains("glock") || id.contains("makarov") || id.contains("pm_")
                || id.contains("deagle") || id.contains("m9") || id.contains("usp") || id.contains("tt33")) {
            return CLOSE;
        }
        return ASSAULT;
    }
}
