package com.example.examplemod.inventory;

import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.player.Player;

/**
 * Small server-owned currency primitive for the inventory prototype.
 * Economy and trading can replace this key later without changing the screen.
 */
public final class ProjectYCurrency {
    public static final int DEFAULT_ROUBLES = 250_000;
    private static final String ROUBLES_KEY = "project_y_roubles";

    private ProjectYCurrency() {
    }

    public static int getRoubles(Player player) {
        if (!player.getPersistentData().contains(ROUBLES_KEY, Tag.TAG_INT)) {
            if (!player.level().isClientSide) {
                player.getPersistentData().putInt(ROUBLES_KEY, DEFAULT_ROUBLES);
            }
            return DEFAULT_ROUBLES;
        }
        return Math.max(0, player.getPersistentData().getInt(ROUBLES_KEY));
    }
}
