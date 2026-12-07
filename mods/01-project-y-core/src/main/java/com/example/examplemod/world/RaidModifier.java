package com.example.examplemod.world;

import java.util.Locale;
import java.util.function.IntUnaryOperator;

/**
 * Per-raid modifier rolled at deployment to vary tactical tempo, risk, and reward
 * without altering client visibility unfairly. Pure Java so unit tests run without Minecraft.
 */
public enum RaidModifier {
    NONE("none", "Штатный рейд", ""),
    MILITARY_SWEEP("military_sweep", "Военная зачистка",
            "В сектор вошли усиленные армейские наряды со связью и штабными КПК"),
    MUTANT_MIGRATION("mutant_migration", "Миграция мутантов",
            "Через периметр хлынули крупные стаи; охотники выносят редкую добычу"),
    ANOMALY_FEVER("anomaly_fever", "Аномальная лихорадка",
            "Поля кипят после всплеска: очаги бьют чаще и полны свежих артефактов"),
    TERRITORY_CLASH("territory_clash", "Передел сектора",
            "Наёмники и бандиты делят сектор — в глубину тянутся главари и груз с неба"),
    SCARY_ROAR("scary_roar", "Страшный рёв",
            "На территории замечены опасные мутанты — снорки и кровососы; будьте осторожнее");

    public static final int ROLL_SCALE = 10_000;
    /** Share of normal raids without an active modifier. */
    private static final int NONE_THRESHOLD = 4_800;

    private final String id;
    private final String displayName;
    private final String summary;

    RaidModifier(String id, String displayName, String summary) {
        this.id = id;
        this.displayName = displayName;
        this.summary = summary;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public String summary() {
        return summary;
    }

    public boolean isActive() {
        return this != NONE;
    }

    public String titleKey() {
        return "raid.examplemod.modifier." + id + ".title";
    }

    public String summaryKey() {
        return "raid.examplemod.modifier." + id + ".summary";
    }

    /** Rolls one raid modifier using a uniform {@code 0..9999} draw. */
    public static RaidModifier roll(IntUnaryOperator nextInt) {
        int ticket = nextInt.applyAsInt(ROLL_SCALE);
        if (ticket < 0 || ticket >= ROLL_SCALE) {
            throw new IllegalArgumentException("Roll outside range: " + ticket);
        }
        if (ticket < NONE_THRESHOLD) {
            return NONE;
        }
        RaidModifier[] all = values();
        int activeCount = all.length - 1;
        int slice = (ROLL_SCALE - NONE_THRESHOLD) / activeCount;
        int index = Math.min(activeCount - 1, (ticket - NONE_THRESHOLD) / slice);
        return all[index + 1];
    }

    /** Whether {@code raw} names a known modifier id, including {@code none}. */
    public static boolean isKnown(String raw) {
        if (raw == null) {
            return false;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        for (RaidModifier modifier : values()) {
            if (modifier.id.equals(normalized)) {
                return true;
            }
        }
        return false;
    }

    public static RaidModifier fromId(String raw) {
        if (raw == null || raw.isBlank()) {
            return NONE;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        for (RaidModifier modifier : values()) {
            if (modifier.id.equals(normalized)) {
                return modifier;
            }
        }
        return NONE;
    }

    /** Fair acoustic scaling shared by all factions and mutants. */
    public double gunshotHearingScale() {
        return this == TERRITORY_CLASH ? 1.25D : 1.0D;
    }

    /** Anomaly cooldown recovery speed multiplier. */
    public double anomalyCooldownStepScale() {
        return this == ANOMALY_FEVER ? 1.35D : 1.0D;
    }

    /** Basis-point chance (0..10000) for unstable container prepopulation. */
    public int unstableEventChanceBps() {
        return this == ANOMALY_FEVER ? 5_500 : 3_000;
    }

    /** Basis-point chance (0..10000) for minute airdrop roll. */
    public int airdropEventChanceBps() {
        return this == TERRITORY_CLASH ? 4_500 : 3_000;
    }

    /** Multiplier applied to boss spawn chance. */
    public double bossChanceScale() {
        return this == TERRITORY_CLASH ? 1.50D : 1.0D;
    }

    /** Extra members added to mutant packs during raid generation (clamped by group cap). */
    public int mutantPackBonus() {
        return this == MUTANT_MIGRATION ? 2 : 0;
    }

    /** Chance for a skinned mutant corpse to yield a bonus second part. */
    public double extraMutantPartChance() {
        return this == MUTANT_MIGRATION ? 0.35D : 0.0D;
    }

    /** Multiplier for PDA intel drop chance on military/mercenary corpses. */
    public double pdaDropMultiplier(boolean professionalFaction) {
        return this == MILITARY_SWEEP && professionalFaction ? 2.0D : 1.0D;
    }

    /** Additive rare-trophy drop chance for military/mercenary NPCs. */
    public double rareTrophyBonus(boolean professionalFaction) {
        return this == MILITARY_SWEEP && professionalFaction ? 0.02D : 0.0D;
    }

    /** Multiplier on reinforcement cooldown ticks. */
    public double reinforcementCooldownScale() {
        return (this == MILITARY_SWEEP || this == TERRITORY_CLASH) ? 0.75D : 1.0D;
    }

    /** Additional maximum reserve squads allowed per raid. */
    public int extraReinforcements() {
        return this == MILITARY_SWEEP ? 1 : 0;
    }

    /** Whether arch-anomaly standing artefacts roll an enhanced count and tier ceiling. */
    public boolean boostsStandingArtefacts() {
        return this == ANOMALY_FEVER;
    }

    /** Preference bias for reinforcement reserves: +1 mutant, -1 human, 0 neutral. */
    public int reserveBias() {
        return switch (this) {
            case MUTANT_MIGRATION -> 1;
            case MILITARY_SWEEP, TERRITORY_CLASH -> -1;
            default -> 0;
        };
    }
}
