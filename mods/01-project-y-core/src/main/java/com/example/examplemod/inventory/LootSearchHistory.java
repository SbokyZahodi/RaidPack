package com.example.examplemod.inventory;

import net.minecraft.nbt.CompoundTag;

import java.util.UUID;

/**
 * Tracks which players already searched a container. The search animation
 * only runs on the first open; afterwards the contents are shown instantly.
 * The caller owns the backing tag (block entity or entity persistent data),
 * so the state lives and dies with the container itself.
 */
public final class LootSearchHistory
{
    private static final String KEY_PREFIX = "project_y_searched_";

    private LootSearchHistory() {}

    /**
     * Returns {@code true} when this player already searched the container,
     * otherwise flags it as searched and returns {@code false}.
     */
    public static boolean checkAndMark(CompoundTag data, UUID playerId)
    {
        String key = KEY_PREFIX + playerId;
        if (data.getBoolean(key))
            return true;
        data.putBoolean(key, true);
        return false;
    }
}
