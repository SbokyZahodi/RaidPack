package com.example.examplemod.region;

import net.minecraft.core.BlockPos;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** In-memory selections used while an administrator is authoring regions. */
public final class ZoneSelectionManager {
    private static final Map<UUID, Selection> SELECTIONS = new ConcurrentHashMap<>();

    private ZoneSelectionManager() {
    }

    public static void setPosition(UUID playerId, int positionIndex, String dimensionId, BlockPos position) {
        Selection current = SELECTIONS.get(playerId);
        if (current == null || !current.dimensionId().equals(dimensionId)) {
            current = new Selection(dimensionId, null, null);
        }

        if (positionIndex == 1) {
            SELECTIONS.put(playerId, new Selection(dimensionId, position, current.pos2()));
        } else {
            SELECTIONS.put(playerId, new Selection(dimensionId, current.pos1(), position));
        }
    }

    public static Optional<Selection> get(UUID playerId) {
        return Optional.ofNullable(SELECTIONS.get(playerId));
    }

    public static void clear(UUID playerId) {
        SELECTIONS.remove(playerId);
    }

    public record Selection(String dimensionId, BlockPos pos1, BlockPos pos2) {
        public boolean isComplete() {
            return pos1 != null && pos2 != null;
        }

        public BlockPos min() {
            if (!isComplete()) {
                throw new IllegalStateException("Selection is incomplete");
            }
            return new BlockPos(
                    Math.min(pos1.getX(), pos2.getX()),
                    Math.min(pos1.getY(), pos2.getY()),
                    Math.min(pos1.getZ(), pos2.getZ()));
        }

        public BlockPos max() {
            if (!isComplete()) {
                throw new IllegalStateException("Selection is incomplete");
            }
            return new BlockPos(
                    Math.max(pos1.getX(), pos2.getX()),
                    Math.max(pos1.getY(), pos2.getY()),
                    Math.max(pos1.getZ(), pos2.getZ()));
        }
    }
}
