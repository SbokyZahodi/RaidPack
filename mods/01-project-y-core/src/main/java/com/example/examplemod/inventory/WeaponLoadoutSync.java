package com.example.examplemod.inventory;

import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.SyncWeaponLoadoutPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Keeps the client field HUD in step with the server-authoritative weapon
 * loadout. A cheap per-tick comparison pushes {@link SyncWeaponLoadoutPacket}
 * only when the loadout actually changed, so every mutation path (draw keys,
 * the inventory menu, external removals) is covered without touching each
 * call site.
 */
@Mod.EventBusSubscriber
public final class WeaponLoadoutSync {
    private static final Map<UUID, Snapshot> LAST_SYNCED = new HashMap<>();

    private WeaponLoadoutSync() {
    }

    /** Sends the current loadout immediately, bypassing the change check. */
    public static void syncPlayer(ServerPlayer player) {
        send(player);
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            // An empty marker forces the first tick after login to push a
            // full sync, including the empty-loadout case.
            LAST_SYNCED.put(player.getUUID(), new Snapshot(
                    new ItemStack[ProjectYWeaponLoadout.SLOT_COUNT],
                    Integer.MIN_VALUE, Integer.MIN_VALUE));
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
            ProjectYWeaponLoadout loadout = ProjectYWeaponLoadout.loadFor(player);
            Snapshot current = new Snapshot(storedStacks(loadout),
                    loadout.getActiveSlot(),
                    loadout.getActiveInventorySlot());
            if (!current.equals(LAST_SYNCED.get(player.getUUID()))) {
                send(player);
            }
        }
    }

    private static void send(ServerPlayer player) {
        ProjectYWeaponLoadout loadout = ProjectYWeaponLoadout.loadFor(player);
        ItemStack[] stored = storedStacks(loadout);
        ModNetworking.sendToPlayer(player, new SyncWeaponLoadoutPacket(
                stored, loadout.getActiveSlot(), loadout.getActiveInventorySlot()));
        LAST_SYNCED.put(player.getUUID(), new Snapshot(
                stored, loadout.getActiveSlot(), loadout.getActiveInventorySlot()));
    }

    private static ItemStack[] storedStacks(ProjectYWeaponLoadout loadout) {
        ItemStack[] stored = new ItemStack[ProjectYWeaponLoadout.SLOT_COUNT];
        for (int slot = 0; slot < stored.length; slot++) {
            stored[slot] = loadout.getItem(slot);
        }
        return stored;
    }

    private static Iterable<ServerPlayer> playerList() {
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        return server == null ? java.util.List.of() : server.getPlayerList().getPlayers();
    }

    private record Snapshot(ItemStack[] stored, int activeSlot, int activeInventorySlot) {
        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Snapshot snapshot)) {
                return false;
            }
            if (activeSlot != snapshot.activeSlot
                    || activeInventorySlot != snapshot.activeInventorySlot
                    || stored.length != snapshot.stored.length) {
                return false;
            }
            for (int slot = 0; slot < stored.length; slot++) {
                if (!ItemStack.matches(stored[slot], snapshot.stored[slot])) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public int hashCode() {
            return Objects.hash(activeSlot, activeInventorySlot);
        }
    }
}
