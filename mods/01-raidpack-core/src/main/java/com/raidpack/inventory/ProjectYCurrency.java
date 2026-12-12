package com.raidpack.inventory;

import com.raidpack.ExampleMod;
import com.raidpack.achievement.ProjectYAchievements;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraft.world.entity.player.Player;

/**
 * Small server-owned currency primitive for the inventory prototype.
 * Economy and trading can replace this key later without changing the screen.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ProjectYCurrency {
    public static final int DEFAULT_ROUBLES = 30_000;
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

    public static int addRoubles(Player player, int delta) {
        if (player == null) {
            return 0;
        }
        if (player.level().isClientSide) {
            return getRoubles(player);
        }
        long next = Math.max(0L, (long) getRoubles(player) + delta);
        int result = (int) Math.min(Integer.MAX_VALUE, next);
        player.getPersistentData().putInt(ROUBLES_KEY, result);
        if (player instanceof ServerPlayer serverPlayer) {
            ProjectYAchievements.onBalanceChanged(serverPlayer, result);
        }
        return result;
    }

    public static int setRoubles(Player player, int amount) {
        if (player == null) {
            return 0;
        }
        if (player.level().isClientSide) {
            return getRoubles(player);
        }
        int result = Math.max(0, amount);
        player.getPersistentData().putInt(ROUBLES_KEY, result);
        if (player instanceof ServerPlayer serverPlayer) {
            ProjectYAchievements.onBalanceChanged(serverPlayer, result);
        }
        return result;
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        CompoundTag source = event.getOriginal().getPersistentData();
        if (source.contains(ROUBLES_KEY, Tag.TAG_INT)) {
            event.getEntity().getPersistentData().putInt(ROUBLES_KEY,
                    Math.max(0, source.getInt(ROUBLES_KEY)));
        }
    }
}
