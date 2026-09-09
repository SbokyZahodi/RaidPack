package com.example.examplemod.anomalies;

import java.util.Locale;

/**
 * Anomaly catalogue for Project Y. Damage values mirror the balance table of
 * the reference StalCraft anomaly config. Every entry is backed by assets
 * imported from the reference client (textures and OGG sounds).
 *
 * <p>Regions authored with the type {@code anomaly_<id>} select the anomaly
 * explicitly; a plain {@code anomaly} region gets a stable per-region type
 * derived from the region id so imported maps vary without extra tooling.</p>
 */
public enum AnomalyType {
    ELECTRA("electra", "Электра", 10.0F,
            "anomaly_electra", "anomaly_electra_hit", 90, RenderKind.VERTICAL),
    KISSEL("kissel", "Кисель", 8.0F,
            "anomaly_kissel", "anomaly_kissel_hit", 120, RenderKind.POOL),
    CAROUSEL("carousel", "Карусель", 5.0F,
            "anomaly_carousel", "anomaly_carousel_bolt", 110, RenderKind.SPIN),
    TRAMPOLINE("trampoline", "Трамплина", 8.0F,
            "anomaly_trampoline", "anomaly_trampoline_hit", 120, RenderKind.POOL_PULSE),
    STEAM("steam", "Пар", 8.0F,
            "anomaly_steam", "anomaly_steam_hit", 80, RenderKind.STEAM),
    FUNNEL("funnel", "Воронка", 10.0F,
            "anomaly_funnel", "anomaly_funnel", 100, RenderKind.EYE),
    LIGHTER("lighter", "Жарка", 8.0F,
            "anomaly_lighter", "anomaly_lighter", 70, RenderKind.FIRE),
    BLACKHOLE("blackhole", "Чёрная дыра", 1.0F,
            "anomaly_blackhole", "anomaly_blackhole_active", 90, RenderKind.BUBBLE);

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

    AnomalyType(String id, String title, float damage, String ambientSoundId,
                String hitSoundId, int ambientIntervalTicks, RenderKind renderKind) {
        this.id = id;
        this.title = title;
        this.damage = damage;
        this.ambientSoundId = ambientSoundId;
        this.hitSoundId = hitSoundId;
        this.ambientIntervalTicks = ambientIntervalTicks;
        this.renderKind = renderKind;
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

    /** Resolves the region type token {@code anomaly} or {@code anomaly_<id>}. */
    public static AnomalyType resolve(String regionType, String regionId) {
        if (regionType == null) {
            return null;
        }
        String normalized = regionType.toLowerCase(Locale.ROOT);
        if (normalized.equals("anomaly")) {
            AnomalyType[] values = values();
            int index = Math.floorMod(regionId.hashCode(), values.length);
            return values[index];
        }
        if (normalized.startsWith("anomaly_")) {
            return fromId(normalized.substring("anomaly_".length()));
        }
        return null;
    }

    public static AnomalyType fromId(String id) {
        for (AnomalyType type : values()) {
            if (type.id.equals(id)) {
                return type;
            }
        }
        return null;
    }
}
