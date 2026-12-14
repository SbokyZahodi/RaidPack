package com.raidpack.content.artefact;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Base profiles, unique epic traits and additive effects. Integer quarter-percent units keep UI and game exact. */
public final class ArtefactProperties {
    public static final int CAPACITY = 3;
    public static final int LEGACY_BRIGHTNESS = 2;
    /** Atom reduces negative stat quarters on all other artefacts in the same container by 35%. */
    public static final int ATOM_NEGATIVE_REDUCTION_PERCENT = 35;

    public enum Stat {
        BULLET_PROTECTION("bullet_protection", true),
        RUPTURE_PROTECTION("rupture_protection", true),
        ANOMALY_PROTECTION("anomaly_protection", true),
        COMBAT_STABILITY("combat_stability", true),
        MAX_HEALTH("max_health", true),
        REGEN("regen", true),
        HEALING_SPEED("healing_speed", true),
        INFECTION_CLEARANCE("infection_clearance", true),
        DETOXIFICATION("detoxification", true),
        MOVE_SPEED("move_speed", true),
        SPRINT("sprint", true),
        METABOLISM("metabolism", true);

        private final String key;
        private final boolean increaseHelps;

        Stat(String key, boolean increaseHelps) {
            this.key = key;
            this.increaseHelps = increaseHelps;
        }

        public String titleKey() { return "artefact.raidpack.stat." + key; }
        public boolean beneficial(int value) { return increaseHelps ? value > 0 : value < 0; }
    }

    /** Signature passive traits exclusive to epic artefacts. */
    public enum UniqueEffect {
        SOLNCE_SURGE("solnce_surge"),
        GELIY_LIGHTNESS("geliy_lightness"),
        KRISTAL_SHELL("kristal_shell"),
        PROTOMEDUZA_SYMBIOSIS("protomeduza_symbiosis"),
        YANTAR_CAPSULE("yantar_capsule"),
        KRIOGEN_THERMOSTASIS("kriogen_thermostasis"),
        ATOM_STABILIZER("atom_stabilizer"),
        ZERKALO_DISCHARGE("zerkalo_discharge"),
        OSKOLOK_ADRENALINE("oskolok_adrenaline"),
        PRIZMA_REFRACTION("prizma_refraction"),
        SPIRAL_MOMENTUM("spiral_momentum");

        private final String key;

        UniqueEffect(String key) {
            this.key = key;
        }

        public String titleKey() { return "artefact.raidpack.unique." + key; }
        public String descriptionKey() { return "artefact.raidpack.unique." + key + ".desc"; }
    }

    /**
     * One artefact's stat spread: two to four stats, each with its own sign,
     * plus an optional signature epic effect. The first entry is the core stat
     * and must be beneficial; positive combat stability is reserved for artefacts
     * that also provide positive bullet protection.
     * Values are whole-percent units at brightness 2 (1 unit = 1% at brightness 2,
     * scaled by brightness + 2 into quarter-percent units), except
     * {@link Stat#INFECTION_CLEARANCE}, which is in contamination units per second
     * at brightness 2 (scaled into quarter-units/sec).
     */
    public record Profile(int tier, Map<Stat, Integer> values, UniqueEffect uniqueEffect) {
        public Profile(int tier, Map<Stat, Integer> values) {
            this(tier, values, null);
        }

        public Profile {
            if (tier < 1 || tier > 3) {
                throw new IllegalArgumentException("Artefact tier must be 1..3");
            }
            if (values == null || values.size() < 2 || values.size() > 4) {
                throw new IllegalArgumentException("Artefact profile needs two to four stats");
            }
            LinkedHashMap<Stat, Integer> ordered = new LinkedHashMap<>();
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
            if (ordered.size() < 2) {
                throw new IllegalArgumentException("Artefact profile needs two distinct stats");
            }
            if (!beneficial) {
                throw new IllegalArgumentException("Artefact profile must include at least one benefit");
            }
            Map.Entry<Stat, Integer> first = ordered.entrySet().iterator().next();
            if (!first.getKey().beneficial(first.getValue())) {
                throw new IllegalArgumentException("Artefact core stat must be beneficial: " + first.getKey());
            }
            if (ordered.getOrDefault(Stat.COMBAT_STABILITY, 0) > 0
                    && ordered.getOrDefault(Stat.BULLET_PROTECTION, 0) <= 0) {
                throw new IllegalArgumentException("Positive combat stability requires positive bullet protection");
            }
            values = Collections.unmodifiableMap(ordered);
        }

        /** The first, strongest stat of the spread. */
        public Stat core() {
            return values.keySet().iterator().next();
        }

        /** Readable catalogue form: {@code Profile.of(2, SPRINT, 12, ANOMALY_PROTECTION, 8)}. */
        public static Profile of(int tier, Object... pairs) {
            return of(tier, null, pairs);
        }

        /** Readable catalogue form with an epic signature effect. */
        public static Profile of(int tier, UniqueEffect uniqueEffect, Object... pairs) {
            if (pairs.length == 0 || pairs.length % 2 != 0) {
                throw new IllegalArgumentException("Expected Stat/value pairs");
            }
            LinkedHashMap<Stat, Integer> values = new LinkedHashMap<>();
            for (int i = 0; i < pairs.length; i += 2) {
                if (!(pairs[i] instanceof Stat stat) || !(pairs[i + 1] instanceof Integer value)) {
                    throw new IllegalArgumentException("Expected Stat/value pairs");
                }
                if (values.putIfAbsent(stat, value) != null) {
                    throw new IllegalArgumentException("Duplicate artefact stat: " + stat);
                }
            }
            return new Profile(tier, values, uniqueEffect);
        }

        public Effects at(int brightness) {
            int scale = normalizeBrightness(brightness) + 2;
            LinkedHashMap<Stat, Integer> scaled = new LinkedHashMap<>();
            values.forEach((stat, value) -> scaled.put(stat, value * scale));
            Set<UniqueEffect> uniques = uniqueEffect == null ? Set.of() : Set.of(uniqueEffect);
            return new Effects(scaled, uniques);
        }
    }

    public record Effects(Map<Stat, Integer> values, Set<UniqueEffect> uniques) {
        public static final Effects NONE = new Effects(Map.of(), Set.of());

        public Effects(Map<Stat, Integer> values) {
            this(values, Set.of());
        }

        public Effects {
            EnumMap<Stat, Integer> limited = new EnumMap<>(Stat.class);
            if (values != null) {
                values.forEach((stat, value) -> {
                    int clamped = limit(stat, value);
                    if (clamped != 0) limited.put(stat, clamped);
                });
            }
            values = limited.isEmpty() ? Map.of() : Collections.unmodifiableMap(limited);
            if (uniques == null || uniques.isEmpty()) {
                uniques = Set.of();
            } else {
                EnumSet<UniqueEffect> copy = EnumSet.noneOf(UniqueEffect.class);
                copy.addAll(uniques);
                uniques = Collections.unmodifiableSet(copy);
            }
        }

        public int quarters(Stat stat) { return values.getOrDefault(stat, 0); }
        public double multiplier(Stat stat) { return 1.0D + quarters(stat) / 400.0D; }
        public boolean has(UniqueEffect effect) { return effect != null && uniques.contains(effect); }

        public Effects plus(Effects other) {
            if (other == null) return this;
            EnumMap<Stat, Integer> combined = new EnumMap<>(Stat.class);
            combined.putAll(values);
            other.values.forEach((stat, value) -> combined.merge(stat, value, Integer::sum));
            EnumSet<UniqueEffect> mergedUniques = EnumSet.noneOf(UniqueEffect.class);
            mergedUniques.addAll(uniques);
            mergedUniques.addAll(other.uniques);
            return new Effects(combined, mergedUniques);
        }
    }

    private ArtefactProperties() {}

    /**
     * Combines all fitted artefacts in one container, applying container-wide
     * modifiers such as Atom's negative-stat stabilization on sibling artefacts.
     */
    public static Effects combine(List<Effects> pieces) {
        if (pieces == null || pieces.isEmpty()) {
            return Effects.NONE;
        }
        boolean atomStabilizer = false;
        for (Effects piece : pieces) {
            if (piece != null && piece.has(UniqueEffect.ATOM_STABILIZER)) {
                atomStabilizer = true;
                break;
            }
        }
        EnumMap<Stat, Integer> combined = new EnumMap<>(Stat.class);
        EnumSet<UniqueEffect> uniques = EnumSet.noneOf(UniqueEffect.class);
        for (Effects piece : pieces) {
            if (piece == null) continue;
            boolean stabilizePiece = atomStabilizer && !piece.has(UniqueEffect.ATOM_STABILIZER);
            piece.values().forEach((stat, quarters) -> {
                int adjusted = quarters;
                if (stabilizePiece && !stat.beneficial(quarters)) {
                    adjusted = Math.round(quarters * ((100 - ATOM_NEGATIVE_REDUCTION_PERCENT) / 100.0F));
                }
                combined.merge(stat, adjusted, Integer::sum);
            });
            uniques.addAll(piece.uniques());
        }
        return new Effects(combined, uniques);
    }

    /** Caps a summed quarter-percent value per stat so every build stays playable. */
    private static int limit(Stat stat, int quarters) {
        return switch (stat) {
            case BULLET_PROTECTION, RUPTURE_PROTECTION, ANOMALY_PROTECTION -> clamp(quarters, -160, 240);
            case COMBAT_STABILITY -> clamp(quarters, -160, 320);
            case MAX_HEALTH -> clamp(quarters, -120, 240);
            case REGEN -> clamp(quarters, 0, 240);
            case HEALING_SPEED -> clamp(quarters, -200, 400);
            case INFECTION_CLEARANCE -> clamp(quarters, -40, 100);
            case DETOXIFICATION -> clamp(quarters, -120, 240);
            case MOVE_SPEED -> clamp(quarters, -120, 120);
            case SPRINT -> clamp(quarters, -160, 160);
            case METABOLISM -> clamp(quarters, -240, 240);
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

    /** Fence sell price multiplier by brightness: 70% / 85% / 100% / 135% / 180%. */
    public static int priceMultiplierPercent(int brightness) {
        return switch (normalizeBrightness(brightness)) {
            case 0 -> 70;
            case 1 -> 85;
            case 2 -> 100;
            case 3 -> 135;
            case 4 -> 180;
            default -> 100;
        };
    }

    /** Scales a base fence price by artefact brightness. */
    public static int scalePrice(int basePrice, int brightness) {
        if (basePrice <= 0) return 0;
        return Math.max(1, Math.round(basePrice * (priceMultiplierPercent(brightness) / 100.0F)));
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
