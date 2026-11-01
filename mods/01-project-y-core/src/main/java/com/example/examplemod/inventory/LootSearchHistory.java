package com.example.examplemod.inventory;

import net.minecraft.nbt.CompoundTag;

import java.util.UUID;

/**
 * Tracks which players already searched a container. The search animation
 * only stops running after a completed search, never just after opening.
 * The caller owns the backing tag (block entity or entity persistent data),
 * so the state lives and dies with the container itself.
 */
public final class LootSearchHistory
{
    private static final String KEY_PREFIX = "project_y_searched_";

    private LootSearchHistory() {}

    /** Reading history must not complete an interrupted search. */
    public static boolean isSearched(CompoundTag data, UUID playerId)
    {
        return data.getBoolean(KEY_PREFIX + playerId);
    }

    public static void markSearched(CompoundTag data, UUID playerId)
    {
        data.putBoolean(KEY_PREFIX + playerId, true);
    }
}
