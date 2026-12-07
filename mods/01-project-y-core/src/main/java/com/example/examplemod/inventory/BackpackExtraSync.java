package com.example.examplemod.inventory;

import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.SyncBackpackExtraPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Synchronizes the backpack whether or not its menu is open. TaCZ needs it
 * locally before sending a reload or refit request.
 */
@Mod.EventBusSubscriber
public final class BackpackExtraSync {
    private static final Map<UUID, ItemStack[]> LAST_SYNCED = new HashMap<>();

    private BackpackExtraSync() {
    }

    /** Sends changed cells immediately, before refreshing the refit screen. */
    public static void syncPlayer(ServerPlayer player) {
        var backpack = ProjectYBackpackInventory.of(player);
        ItemStack[] last = LAST_SYNCED.get(player.getUUID());
        boolean full = last == null;
        if (full) {
            last = new ItemStack[ProjectYBackpackInventory.BACKPACK_SLOTS];
        }
        ItemStack[] changed = null;
        for (int slot = 0; slot < last.length; slot++) {
            ItemStack current = backpack.getItem(slot + 1);
            if (full || !ItemStack.matches(current, last[slot])) {
                if (changed == null) {
                    changed = new ItemStack[last.length];
                }
                last[slot] = current.copy();
                changed[slot] = last[slot];
            }
        }
        if (changed != null) {
            // Some item APIs edit their existing stack in place.
            backpack.setChanged();
            ModNetworking.sendToPlayer(player, new SyncBackpackExtraPacket(changed));
            LAST_SYNCED.put(player.getUUID(), last);
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            // Force a full push on the first tick after login.
            LAST_SYNCED.remove(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            LAST_SYNCED.remove(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            LAST_SYNCED.remove(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        LAST_SYNCED.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        for (ServerPlayer player : playerList()) {
            syncPlayer(player);
        }
    }

    private static Iterable<ServerPlayer> playerList() {
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        return server == null ? java.util.List.of() : server.getPlayerList().getPlayers();
    }
}
