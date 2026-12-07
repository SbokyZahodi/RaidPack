package com.example.examplemod.content.artefact;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/** Base profiles and additive effects. Integer quarter-percent units keep the UI and game exact. */
public final class ArtefactProperties {
    public static final int CAPACITY = 3;
    public static final int LEGACY_BRIGHTNESS = 2;

    public enum Stat {
        SPRINT("sprint", true),
        MOVEMENT_HUNGER("movement_hunger", false),
        HEALING("healing", true),
        BULLET_DAMAGE("bullet_damage", false),
        MUTANT_DAMAGE("mutant_damage", false),
        ANOMALY_DAMAGE("anomaly_damage", false),
        MAX_HEALTH("max_health", true),
        REGEN("regen", true),
        INFECTION("infection", false),
        FALL_DAMAGE("fall_damage", false),
        FOOD("food", true);

        private final String key;
        private final boolean increaseHelps;

        Stat(String key, boolean increaseHelps) {
            this.key = key;
            this.increaseHelps = increaseHelps;
        }

        public String titleKey() { return "artefact.examplemod.stat." + key; }
        public boolean beneficial(int value) { return increaseHelps ? value > 0 : value < 0; }
    }

    /**
     * One find's stat spread: any number of stats, each with its own sign.
     * Values are quarter-percent units before the brightness scale and follow
     * the stat's own direction (a negative anomaly value is protection).
     */
    public record Profile(int tier, Map<Stat, Integer> values) {
        public Profile {
            if (tier < 1 || tier > 3) {
                throw new IllegalArgumentException("Artefact tier must be 1..3");
            }
            if (values == null || values.isEmpty()) {
                throw new IllegalArgumentException("Artefact profile needs at least one stat");
            }
            EnumMap<Stat, Integer> ordered = new EnumMap<>(Stat.class);
            boolean beneficial = false;
            for (Map.Entry<Stat, Integer> entry : values.entrySet()) {
                Stat stat = entry.getKey();
                Integer value = entry.getValue();
                if (stat == null || value == null || value == 0) {
                    throw new IllegalArgumentException("Artefact profile values must be non-zero");
                }
                ordered.put(stat, value);
                beneficial |= stat.beneficial(value);
            }
            if (!beneficial) {
                throw new IllegalArgumentException("Artefact profile must include at least one benefit");
            }
            // EnumMap keeps the catalogue order stable for tooltips and the container screen.
            values = Collections.unmodifiableMap(ordered);
        }

        /** Readable catalogue form: {@code Profile.of(2, SPRINT, 12, ANOMALY_DAMAGE, -8)}. */
        public static Profile of(int tier, Object... pairs) {
            if (pairs.length == 0 || pairs.length % 2 != 0) {
                throw new IllegalArgumentException("Expected Stat/value pairs");
            }
            EnumMap<Stat, Integer> values = new EnumMap<>(Stat.class);
            for (int i = 0; i < pairs.length; i += 2) {
                if (!(pairs[i] instanceof Stat stat) || !(pairs[i + 1] instanceof Integer value)) {
                    throw new IllegalArgumentException("Expected Stat/value pairs");
                }
                if (values.putIfAbsent(stat, value) != null) {
                    throw new IllegalArgumentException("Duplicate artefact stat: " + stat);
                }
            }
            return new Profile(tier, values);
        }

        public Effects at(int brightness) {
            int scale = normalizeBrightness(brightness) + 2;
            EnumMap<Stat, Integer> scaled = new EnumMap<>(Stat.class);
            values.forEach((stat, value) -> scaled.put(stat, value * scale));
            return new Effects(scaled);
        }
    }

    public record Effects(Map<Stat, Integer> values) {
        public static final Effects NONE = new Effects(Map.of());

        public Effects {
            EnumMap<Stat, Integer> limited = new EnumMap<>(Stat.class);
            if (values != null) {
                values.forEach((stat, value) -> limited.put(stat, limit(stat, value)));
            }
            values = limited.isEmpty() ? Map.of() : Collections.unmodifiableMap(limited);
        }

        public int quarters(Stat stat) { return values.getOrDefault(stat, 0); }
        public double multiplier(Stat stat) { return 1.0D + quarters(stat) / 400.0D; }

        public Effects plus(Effects other) {
            EnumMap<Stat, Integer> combined = new EnumMap<>(Stat.class);
            combined.putAll(values);
            other.values.forEach((stat, value) -> combined.merge(stat, value, Integer::sum));
            return new Effects(combined);
        }
    }

    private ArtefactProperties() {}

    /**
     * Caps a summed quarter-percent value per stat. The lowest negative limit
     * also keeps a full build playable: the harshest multiplier stays above
     * zero (-320 quarters is a 20% multiplier).
     */
    private static int limit(Stat stat, int quarters) {
        return switch (stat) {
            case SPRINT -> clamp(quarters, -200, 150);
            case MOVEMENT_HUNGER -> clamp(quarters, -200, 200);
            case HEALING -> clamp(quarters, -200, 400);
            case BULLET_DAMAGE, MUTANT_DAMAGE, ANOMALY_DAMAGE -> clamp(quarters, -240, 160);
            case MAX_HEALTH -> clamp(quarters, -80, 160);
            case REGEN -> clamp(quarters, 0, 240);
            case INFECTION -> clamp(quarters, -200, 100);
            case FALL_DAMAGE -> clamp(quarters, -320, 0);
            case FOOD -> clamp(quarters, -160, 200);
        };
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    public static int normalizeBrightness(int brightness) {
        return brightness >= 0 && brightness <= 4 ? brightness : LEGACY_BRIGHTNESS;
    }

    public static int strengthPercent(int brightness) {
        return (normalizeBrightness(brightness) + 2) * 25;
    }

    /** Natural finds use a single server roll. Grade 3 occurs 10% and grade 4 occurs 3%. */
    public static int brightnessForRoll(int roll) {
        if (roll < 0 || roll >= 100) throw new IllegalArgumentException("Expected a roll from 0 to 99");
        if (roll < 35) return 0;
        if (roll < 65) return 1;
        if (roll < 87) return 2;
        return roll < 97 ? 3 : 4;
    }

    public static boolean fits(int artefactTier, int containerTier) {
        return artefactTier >= 1 && artefactTier <= containerTier && containerTier <= 3;
    }
}
