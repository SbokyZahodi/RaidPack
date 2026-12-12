package com.raidpack.ai;

import java.util.function.IntUnaryOperator;
import net.minecraft.util.RandomSource;

/**
 * Rank of a squad NPC, rolled once at spawn. The rank owns the TACZ loadout
 * template. Simulation equipment is independently rolled from the shared
 * catalog by {@link RankedNpcEquipment}; Master is deliberately rare.
 *
 * <p>Fallback loadout contents and faction skins live in
 * {@code tacznpc_loadouts.json}. The display name is deliberately not part of
 * a loadout any more: identity is faction + rank (see {@link com.raidpack.ai.compat.tacznpcs.NpcNames}). Profiles and quest squads request the
 * generic {@link #RANKED_TEMPLATE}, which resolves to a concrete rank
 * template right before the NPC entity is created.</p>
 */
public enum SquadRank {
    NOVICE("Новичок", "project_y_novice", 45, 1.60),
    SKILLED("Опытный", "project_y_skilled", 35, 0.90),
    VETERAN("Ветеран", "project_y_veteran", 17, 0.50),
    MASTER("Мастер", "project_y_master", 3, 0.25);

    /**
     * Generic loadout: every spawn request with this template rolls an
     * individual rank per member instead of using one fixed loadout.
     */
    public static final String RANKED_TEMPLATE = "project_y_raid";

    private static final SquadRank LOWEST = NOVICE;

    private final String title;
    private final String templateId;
    private final int weight;
    private final double aimDeviationDegrees;

    SquadRank(String title, String templateId, int weight, double aimDeviationDegrees) {
        this.title = title;
        this.templateId = templateId;
        this.weight = weight;
        this.aimDeviationDegrees = aimDeviationDegrees;
    }

    /** Russian display name of the rank. */
    public String title() {
        return title;
    }

    /** i18n key of the rank display name (g4.rank.*). */
    public String titleKey() {
        return "g4.rank." + name().toLowerCase(java.util.Locale.ROOT);
    }

    /** TACZ loadout template carrying this rank's weapon and armor. */
    public String templateId() {
        return templateId;
    }

    /** Horizontal one-sigma aim error, added to the gun's own spread even while aiming. */
    public double aimDeviationDegrees() {
        return aimDeviationDegrees;
    }

    /** Weighted roll against the level random, never below {@code minimum}. */
    public static SquadRank roll(RandomSource random, SquadRank minimum) {
        return rollBy(random::nextInt, minimum);
    }

    /**
     * Pure weighted roll: {@code nextInt} must follow the
     * {@link RandomSource#nextInt(int)} contract (returns {@code 0..bound-1}).
     * Kept Minecraft-free so the standalone checks can exercise it.
     */
    public static SquadRank rollBy(IntUnaryOperator nextInt, SquadRank minimum) {
        SquadRank floor = minimum == null ? LOWEST : minimum;
        int total = 0;
        for (SquadRank rank : values()) {
            if (rank.ordinal() >= floor.ordinal()) {
                total += rank.weight;
            }
        }
        if (total <= 0) {
            return floor;
        }
        int roll = nextInt.applyAsInt(total);
        for (SquadRank rank : values()) {
            if (rank.ordinal() < floor.ordinal()) {
                continue;
            }
            roll -= rank.weight;
            if (roll < 0) {
                return rank;
            }
        }
        return floor;
    }

    /**
     * Spawn loadout for a template request: the generic ranked template
     * resolves to one rolled rank loadout; concrete templates pass through
     * unchanged so non-ranked loadouts keep working.
     */
    public static String resolveTemplate(String template, RandomSource random) {
        return RANKED_TEMPLATE.equals(template)
                ? roll(random, null).templateId
                : template;
    }

    /** Equipment variants retain their rank name, independently of their gun/armor combination. */
    public static SquadRank forTemplate(String template) {
        for (SquadRank rank : values()) {
            if (rank.templateId.equals(template) || template != null && template.startsWith(rank.templateId + "_")) {
                return rank;
            }
        }
        return NOVICE;
    }

    /** Rank by NBT name, or {@code null} when unknown or blank. */
    public static SquadRank parse(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        try {
            return valueOf(name);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
