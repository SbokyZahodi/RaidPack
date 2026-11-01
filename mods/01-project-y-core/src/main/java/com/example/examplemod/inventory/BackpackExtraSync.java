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
 * Keeps the client mirror of the extra backpack cells in step with the
 * server-authoritative container. TaCZ checks ammunition locally before it
 * asks the server to reload, and its item handler only covers the vanilla
 * inventory, armor and offhand cells.
 */
@Mod.EventBusSubscriber
public final class BackpackExtraSync {
    private static final Map<UUID, ItemStack[]> LAST_SYNCED = new HashMap<>();

    private BackpackExtraSync() {
    }

    /** Sends the current extra cells immediately. */
    public static void syncPlayer(ServerPlayer player) {
        send(player);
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
            ItemStack[] current = snapshot(player);
            if (!same(current, LAST_SYNCED.get(player.getUUID()))) {
                send(player, current);
            }
        }
    }

    private static void send(ServerPlayer player) {
        send(player, snapshot(player));
    }

    private static void send(ServerPlayer player, ItemStack[] current) {
        // An ammo box consumed in place never calls setChanged, so this tick
        // comparison is also the persistence point for such mutations.
        ProjectYBackpackInventory.of(player).setChanged();
        ModNetworking.sendToPlayer(player, new SyncBackpackExtraPacket(current));
        LAST_SYNCED.put(player.getUUID(), copy(current));
    }

    private static ItemStack[] snapshot(ServerPlayer player) {
        ProjectYBackpackInventory backpack = ProjectYBackpackInventory.of(player);
        ItemStack[] stacks = new ItemStack[ProjectYBackpackInventory.EXTRA_SLOTS];
        for (int slot = 0; slot < stacks.length; slot++) {
            stacks[slot] = backpack.getItem(
                    ProjectYBackpackInventory.VANILLA_SLOTS + slot).copy();
        }
        return stacks;
    }

    private static ItemStack[] copy(ItemStack[] stacks) {
        ItemStack[] copy = new ItemStack[stacks.length];
        for (int slot = 0; slot < stacks.length; slot++) {
            copy[slot] = stacks[slot].copy();
        }
        return copy;
    }

    private static boolean same(ItemStack[] first, ItemStack[] second) {
        if (second == null || first.length != second.length) {
            return false;
        }
        for (int slot = 0; slot < first.length; slot++) {
            if (!ItemStack.matches(first[slot], second[slot])) {
                return false;
            }
        }
        return true;
    }

    private static Iterable<ServerPlayer> playerList() {
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        return server == null ? java.util.List.of() : server.getPlayerList().getPlayers();
    }
}
