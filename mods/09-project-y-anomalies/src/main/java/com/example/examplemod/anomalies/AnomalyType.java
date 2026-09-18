package com.example.examplemod.anomalies;

import com.example.examplemod.infection.InfectionType;

import java.util.Locale;

/**
 * Anomaly catalogue for Project Y. Damage values mirror the balance table of
 * the reference StalCraft anomaly config. Every entry is backed by assets
 * imported from the reference client (textures and OGG sounds).
 *
 * <p>Each type carries its discharge timing: traps (electra, carousel,
 * trampoline, funnel, blackhole, lighter) run {@code IDLE -> WINDUP ->
 * DISCHARGE -> COOLDOWN} when a victim enters the inner zone, while auras
 * (kissel, steam) apply continuous pressure inside the field and discharge
 * periodically. WINDUP gives the warning flash/sound so escape stays possible.
 * Lighter follows the S.T.A.L.K.E.R. Burner: almost invisible heat shimmer at
 * rest, a short audible/visible build-up once triggered, then a tall flame
 * pillar — never a permanent campfire.</p>
 *
 * <p>Regions authored with the type {@code anomaly_<id>} select the anomaly
 * explicitly; a plain {@code anomaly} region gets a stable per-region type
 * derived from the region id so imported maps vary without extra tooling.</p>
 *
 * <p>Players inside a field or an {@code anomaly_zone_<id>} receive
 * {@code infectionPerTick} units through {@code infectionType} before suit
 * filtration. Chemical, thermal and psy fields use their own channel; the
 * remaining fields carry the Zone background radiation.</p>
 */
public enum AnomalyType {
    ELECTRA("electra", "Электра", 10.0F,
            "anomaly_electra", "anomaly_electra_hit", 90, RenderKind.VERTICAL,
            4, 40, 0.0D, 0.0D, false,
            InfectionType.RADIATION, 2),
    KISSEL("kissel", "Кисель", 8.0F,
            "anomaly_kissel", "anomaly_kissel_hit", 120, RenderKind.POOL,
            0, 40, 0.0D, 0.0D, true,
            InfectionType.BIO, 2),
    CAROUSEL("carousel", "Карусель", 5.0F,
            "anomaly_carousel", "anomaly_carousel", 110, RenderKind.SPIN,
            24, 60, 0.35D, 0.12D, false,
            InfectionType.RADIATION, 1),
    TRAMPOLINE("trampoline", "Трамплина", 8.0F,
            "anomaly_trampoline", "anomaly_trampoline_hit", 120, RenderKind.POOL_PULSE,
            10, 40, 0.0D, 1.2D, false,
            InfectionType.RADIATION, 2),
    STEAM("steam", "Пар", 8.0F,
            "anomaly_steam", "anomaly_steam_hit", 80, RenderKind.STEAM,
            0, 40, 0.0D, 0.0D, true,
            InfectionType.THERMAL, 2),
    FUNNEL("funnel", "Воронка", 10.0F,
            "anomaly_funnel", "anomaly_funnel", 100, RenderKind.EYE,
            30, 60, 0.12D, 0.9D, false,
            InfectionType.PSI, 2),
    LIGHTER("lighter", "Жарка", 8.0F,
            "anomaly_lighter", "anomaly_lighter", 70, RenderKind.FIRE,
            20, 70, 0.0D, 0.0D, false,
            InfectionType.THERMAL, 2),
    BLACKHOLE("blackhole", "Чёрная дыра", 1.0F,
            "anomaly_blackhole", "anomaly_blackhole_active", 90, RenderKind.BUBBLE,
            40, 100, 0.0D, 0.0D, false,
            InfectionType.RADIATION, 1);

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
        /** Single rotating eye-like billboard, e.g. funnel. */
        EYE,
        /** Flickering fire billboards, e.g. lighter. */
        FIRE,
        /** Pulsing bubble billboard, e.g. blackhole. */
        BUBBLE
    }

    private final String id;
    private final String title;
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

    AnomalyType(String id, String title, float damage, String ambientSoundId,
                String hitSoundId, int ambientIntervalTicks, RenderKind renderKind,
                int windupTicks, int cooldownTicks, double pullStrength,
                double liftSpeed, boolean aura,
                InfectionType infectionType, int infectionPerTick) {
        this.id = id;
        this.title = title;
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

    public String title() {
        return title;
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

    /** Warning ticks between arming and discharge for trap anomalies. */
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

    /** Contamination channel applied while a player remains in the field. */
    public InfectionType infectionType() {
        return infectionType;
    }

    /** Contamination dose per tick, before suit filtration. */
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
