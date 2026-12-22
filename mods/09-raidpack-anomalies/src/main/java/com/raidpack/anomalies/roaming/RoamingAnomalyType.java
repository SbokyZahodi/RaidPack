package com.raidpack.anomalies.roaming;

import net.minecraft.network.chat.Component;

import java.util.Locale;

/**
 * Catalogue of roaming predator anomalies. Unlike static anomaly fields,
 * predators move through the world, telegraph their approach, and force
 * specific player counterplay (dodge/ricochet, outrun, freeze/hard cover,
 * or break line-of-sight).
 */
public enum RoamingAnomalyType {
    KATUN("katun", "g6.anomaly.predator.katun",
            12.0F, 1.35F,
            "predator_katun_loop", null,
            "predator_katun_telegraph", "predator_katun_strike", "predator_katun_bounce"),
    BALL_LIGHTNING("ball_lightning", "g6.anomaly.predator.ball_lightning",
            11.0F, 0.95F,
            "predator_ball_lightning_loop", "predator_ball_lightning_crackle",
            "predator_ball_lightning_telegraph", "predator_ball_lightning_strike", "predator_ball_lightning_crackle"),
    MOLE("mole", "g6.anomaly.predator.mole",
            12.0F, 1.45F,
            "predator_mole_loop", "predator_mole_churn",
            "predator_mole_telegraph", "predator_mole_erupt", "predator_mole_subside"),
    VORTEX("vortex", "g6.anomaly.predator.vortex",
            10.0F, 1.65F,
            "predator_vortex_loop", "predator_vortex_pull",
            "predator_vortex_spin", "predator_vortex_throw", "predator_vortex_spin");

    private final String id;
    private final String titleKey;
    private final float baseDamage;
    private final float defaultRadius;
    private final String primaryLoopSoundId;
    private final String secondaryLoopSoundId;
    private final String telegraphSoundId;
    private final String strikeSoundId;
    private final String specialSoundId;

    RoamingAnomalyType(String id, String titleKey, float baseDamage, float defaultRadius,
                       String primaryLoopSoundId, String secondaryLoopSoundId,
                       String telegraphSoundId, String strikeSoundId, String specialSoundId) {
        this.id = id;
        this.titleKey = titleKey;
        this.baseDamage = baseDamage;
        this.defaultRadius = defaultRadius;
        this.primaryLoopSoundId = primaryLoopSoundId;
        this.secondaryLoopSoundId = secondaryLoopSoundId;
        this.telegraphSoundId = telegraphSoundId;
        this.strikeSoundId = strikeSoundId;
        this.specialSoundId = specialSoundId;
    }

    public String id() {
        return id;
    }

    public String titleKey() {
        return titleKey;
    }

    public Component titleComponent() {
        return Component.translatable(titleKey);
    }

    public float baseDamage() {
        return baseDamage;
    }

    public float defaultRadius() {
        return defaultRadius;
    }

    public String primaryLoopSoundId() {
        return primaryLoopSoundId;
    }

    public String secondaryLoopSoundId() {
        return secondaryLoopSoundId;
    }

    public String telegraphSoundId() {
        return telegraphSoundId;
    }

    public String strikeSoundId() {
        return strikeSoundId;
    }

    public String specialSoundId() {
        return specialSoundId;
    }

    public static RoamingAnomalyType fromOrdinal(int ordinal) {
        RoamingAnomalyType[] values = values();
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : null;
    }

    public static RoamingAnomalyType fromId(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (s.startsWith("roaming_")) {
            s = s.substring("roaming_".length());
        } else if (s.startsWith("predator_")) {
            s = s.substring("predator_".length());
        }
        return switch (s) {
            case "katun", "катун", "bubble", "roller" -> KATUN;
            case "ball_lightning", "balllightning", "lightning", "шаровая", "молния" -> BALL_LIGHTNING;
            case "mole", "крот", "krot" -> MOLE;
            case "vortex", "воронка", "voronka", "funnel" -> VORTEX;
            default -> null;
        };
    }

    /** Resolves an authored ZoneRegion type marker like {@code roaming_katun} or {@code predator_mole}. */
    public static RoamingAnomalyType resolveRegionType(String regionType) {
        if (regionType == null) {
            return null;
        }
        String normalized = regionType.trim().toLowerCase(Locale.ROOT);
        if (normalized.startsWith("roaming_") || normalized.startsWith("predator_")) {
            return fromId(normalized);
        }
        return null;
    }
}
