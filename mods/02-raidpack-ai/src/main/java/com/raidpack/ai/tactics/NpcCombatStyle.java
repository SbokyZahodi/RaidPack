package com.raidpack.ai.tactics;

import java.util.Locale;

/**
 * Combat firing doctrine of an operator. Ordinary squads use {@link #STANDARD};
 * dedicated machine-gunner escorts can opt into {@link #SUPPRESSIVE} for long
 * sustained bursts, minimal pauses and relentless cover suppression.
 */
public enum NpcCombatStyle {
    STANDARD,
    SUPPRESSIVE;

    public static final String NBT_KEY = "project_y_combat_style";

    public static NpcCombatStyle parse(String value) {
        if (value == null || value.isBlank()) {
            return STANDARD;
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return STANDARD;
        }
    }

    public boolean suppressive() {
        return this == SUPPRESSIVE;
    }
}
