package com.example.examplemod.ai.boss;

import java.util.List;
import java.util.Optional;
import java.util.function.IntUnaryOperator;

/** Pure spawn rolls, testable without starting a world. */
public final class BossSpawnRules {
    public static final int CHANCE_SCALE = 10_000;

    private BossSpawnRules() {
    }

    /**
     * One independent chance per eligible boss. Later bosses are only reached
     * when the previous ones did not roll, so a raid still produces at most one
     * encounter. This keeps adding a second boss to a location additive rather
     * than overwriting the first boss's chance.
     */
    public static Optional<BossDefinition> roll(List<BossDefinition> definitions, IntUnaryOperator nextInt) {
        return roll(definitions, 1.0D, nextInt);
    }

    public static Optional<BossDefinition> roll(List<BossDefinition> definitions, double chanceScale,
                                                IntUnaryOperator nextInt) {
        if (definitions == null || definitions.isEmpty()) {
            return Optional.empty();
        }
        double scale = Math.max(0.0D, chanceScale);
        for (BossDefinition definition : definitions) {
            int ticket = nextInt.applyAsInt(CHANCE_SCALE);
            long threshold = Math.min(CHANCE_SCALE, Math.round(definition.spawnChance() * scale * CHANCE_SCALE));
            if (ticket < threshold) {
                return Optional.of(definition);
            }
        }
        return Optional.empty();
    }

    public static BossDefinition.Zone chooseZone(BossDefinition definition, IntUnaryOperator nextInt) {
        if (definition.zones().isEmpty()) {
            throw new IllegalArgumentException("Boss has no spawn zones: " + definition.id());
        }
        return definition.zones().get(nextInt.applyAsInt(definition.zones().size()));
    }
}
