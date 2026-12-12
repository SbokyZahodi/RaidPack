package com.raidpack.anomalies;

import com.raidpack.infection.InfectionType;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/**
 * Anomaly catalogue for Project Y. Contact damage and physical effects are
 * tuned per hazard; zone contamination accumulates separately.
 * Textures use the reference client; sounds use Audio Expansion recordings.
 *
 * <p>Traps discharge on contact and then cool down; auras (kissel, steam)
 * apply continuous pressure and discharge periodically. Lighter follows the
 * S.T.A.L.K.E.R. Burner: almost invisible heat shimmer at rest, then a sudden
 * flame pillar.</p>
 *
 * <p>Regions authored with the type {@code anomaly_<id>} select the anomaly
 * explicitly; a plain {@code anomaly} region gets a stable per-region type
 * derived from the region id so imported maps vary without extra tooling.</p>
 *
 * <p>Players inside an authored {@code anomaly_zone_<id>} receive
 * {@code infectionPerTick} units through {@code infectionType} before suit
 * filtration. Chemical, thermal and psy fields use their own channel; the
 * remaining zones carry the Zone background radiation. Individual anomaly
 * fields and their discharges do not accumulate contamination.</p>
 */
public enum AnomalyType {
    ELECTRA("electra", "g6.anomaly.type.electra", 14.0F,
            "anomaly_electra", "anomaly_electra_hit", 90, RenderKind.VERTICAL,
            0, 40, 0.0D, 0.0D, false,
            InfectionType.RADIATION, 5),
    KISSEL("kissel", "g6.anomaly.type.kissel", 4.0F,
            "anomaly_kissel", "anomaly_kissel_hit", 120, RenderKind.POOL,
            0, 20, 0.0D, 0.0D, true,
            InfectionType.BIO, 5),
    CAROUSEL("carousel", "g6.anomaly.type.carousel", 6.0F,
            "anomaly_carousel", "anomaly_carousel_hit", 110, RenderKind.SPIN,
            0, 60, 0.18D, 0.12D, false,
            InfectionType.RADIATION, 3),
    TRAMPOLINE("trampoline", "g6.anomaly.type.trampoline", 10.0F,
            "anomaly_trampoline", "anomaly_trampoline_hit", 120, RenderKind.POOL_PULSE,
            0, 40, 0.0D, 1.45D, false,
            InfectionType.RADIATION, 5),
    STEAM("steam", "g6.anomaly.type.steam", 6.0F,
            "anomaly_steam", "anomaly_steam_hit", 80, RenderKind.STEAM,
            0, 20, 0.0D, 0.0D, true,
            InfectionType.THERMAL, 5),
    LIGHTER("lighter", "g6.anomaly.type.lighter", 14.0F,
            "anomaly_lighter", "anomaly_lighter_hit", 70, RenderKind.FIRE,
            0, 70, 0.0D, 0.0D, false,
            InfectionType.THERMAL, 5),
    BLACKHOLE("blackhole", "g6.anomaly.type.blackhole", 16.0F,
            "anomaly_blackhole", "anomaly_blackhole_active", 90, RenderKind.BUBBLE,
            0, 100, 0.0D, 0.0D, false,
            InfectionType.RADIATION, 3);

    /** How the client draws the anomaly field. */
    public enum RenderKind {
        /** Upright camera-facing glow, e.g. electra arcs. */
        VERTICAL,
        /** Slowly rotating upright billboard, e.g. carousel swirl. */
        SPIN,
        /** Static horizontal pool on the region floor, e.g. kissel. */
        POOL,
        /** Horizontal pool with a slow pulse, e.g. trampoline. */
        POOL_PULSE,
        /** Several rising translucent columns, e.g. steam. */
        STEAM,
        /** Flickering fire billboards, e.g. lighter. */
        FIRE,
        /** Pulsing bubble billboard, e.g. blackhole. */
        BUBBLE
    }

    private final String id;
    private final String titleKey;
    private final float damage;
    private final String ambientSoundId;
    private final String hitSoundId;
    private final int ambientIntervalTicks;
    private final RenderKind renderKind;
    private final int windupTicks;
    private final int cooldownTicks;
    private final double pullStrength;
    private final double liftSpeed;
    private final boolean aura;
    private final InfectionType infectionType;
    private final int infectionPerTick;

    AnomalyType(String id, String titleKey, float damage, String ambientSoundId,
                String hitSoundId, int ambientIntervalTicks, RenderKind renderKind,
                int windupTicks, int cooldownTicks, double pullStrength,
                double liftSpeed, boolean aura,
                InfectionType infectionType, int infectionPerTick) {
        this.id = id;
        this.titleKey = titleKey;
        this.damage = damage;
        this.ambientSoundId = ambientSoundId;
        this.hitSoundId = hitSoundId;
        this.ambientIntervalTicks = ambientIntervalTicks;
        this.renderKind = renderKind;
        this.windupTicks = windupTicks;
        this.cooldownTicks = cooldownTicks;
        this.pullStrength = pullStrength;
        this.liftSpeed = liftSpeed;
        this.aura = aura;
        this.infectionType = infectionType;
        this.infectionPerTick = infectionPerTick;
    }

    public String id() {
        return id;
    }

    /** Translation key of the display name; resolve with {@link #titleComponent()}. */
    public String titleKey() {
        return titleKey;
    }

    public Component titleComponent() {
        return Component.translatable(titleKey);
    }

    public float damage() {
        return damage;
    }

    public String ambientSoundId() {
        return ambientSoundId;
    }

    public String hitSoundId() {
        return hitSoundId;
    }

    public int ambientIntervalTicks() {
        return ambientIntervalTicks;
    }

    public RenderKind renderKind() {
        return renderKind;
    }

    /** Kept for appearance-notice packet compatibility; traps have no windup. */
    public int windupTicks() {
        return windupTicks;
    }

    /** Discharge cooldown shared by the whole field, in ticks. */
    public int cooldownTicks() {
        return cooldownTicks;
    }

    /** Horizontal pull applied toward the field center, blocks per scan. */
    public double pullStrength() {
        return pullStrength;
    }

    /** Vertical launch applied at discharge, blocks per scan. */
    public double liftSpeed() {
        return liftSpeed;
    }

    /** True for auras with continuous pressure; false for armed traps. */
    public boolean isAura() {
        return aura;
    }

    /** Active height above the local collision surface, independent of region integer Y. */
    public double contactHeight() {
        return switch (this) {
            case KISSEL, TRAMPOLINE -> 0.35D;
            case LIGHTER -> 1.4D;
            case ELECTRA, STEAM, CAROUSEL, BLACKHOLE -> 3.0D;
        };
    }

    /** Background contamination channel of an authored anomaly zone. */
    public InfectionType infectionType() {
        return infectionType;
    }

    /** Authored zone contamination dose per tick, before suit filtration. */
    public int infectionPerTick() {
        return infectionPerTick;
    }

    /** Resolves the region type token {@code anomaly} or {@code anomaly_<id>}. */
    public static AnomalyType resolve(String regionType, String regionId) {
        if (regionType == null) {
            return null;
        }
        String normalized = regionType.trim().toLowerCase(Locale.ROOT);
        if (normalized.equals("anomaly")) {
            // Legacy maps often kept the anomaly name only in the region id.
            // Honour that hint before falling back to the old deterministic mix.
            String idHint = regionId == null ? "" : regionId.toLowerCase(Locale.ROOT);
            if (idHint.contains("lighter") || idHint.contains("zharka")
                    || idHint.contains("жарк") || idHint.contains("fire")) {
                return LIGHTER;
            }
            AnomalyType[] values = values();
            int index = Math.floorMod(regionId.hashCode(), values.length);
            return values[index];
        }
        if (normalized.startsWith("anomaly_")) {
            return fromId(normalized.substring("anomaly_".length()));
        }
        return fromId(normalized);
    }

    public static AnomalyType fromId(String id) {
        if (id == null) {
            return null;
        }
        String normalized = id.trim().toLowerCase(Locale.ROOT);
        if (normalized.equals("zharka") || normalized.equals("жарка")
                || normalized.equals("fire")) {
            return LIGHTER;
        }
        for (AnomalyType type : values()) {
            if (type.id.equals(normalized)) {
                return type;
            }
        }
        return null;
    }
}
