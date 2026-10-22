package com.example.examplemod.content.watch;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.ModNetworking;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Server-validated cosmetic action, broadcast to tracking players. Never changes the raid deadline. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class WatchInspection {
    private static final Map<UUID, Held> ACTIVE = new HashMap<>();
    private WatchInspection() { }

    public static void request(ServerPlayer player, boolean looking) {
        Held previous = ACTIVE.get(player.getUUID());
        if (!looking || !allowed(player)) {
            if (ACTIVE.remove(player.getUUID()) != null) broadcast(player, false);
            return;
        }
        ACTIVE.put(player.getUUID(), new Held(player.level().dimension(), player.getInventory().selected,
                player.getInventory().getSelected().getItem(), player.getInventory().offhand.get(0).getItem(),
                player.serverLevel().getGameTime()));
        if (previous == null) broadcast(player, true);
    }

    private static boolean allowed(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator() && !player.isSleeping() && !player.isUsingItem()
                && !player.isSwimming() && !player.isFallFlying() && player.containerMenu == player.inventoryMenu;
    }

    private static void broadcast(ServerPlayer player, boolean looking) {
        ModNetworking.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> player),
                new WatchInspectSyncPacket(player.getUUID(), looking));
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        Held held = ACTIVE.get(player.getUUID());
        if (held != null && (!allowed(player) || !held.dimension.equals(player.level().dimension())
                || held.slot != player.getInventory().selected
                || held.main != player.getInventory().getSelected().getItem()
                || held.off != player.getInventory().offhand.get(0).getItem()
                || player.serverLevel().getGameTime() - held.refreshed > 60)) request(player, false);
    }

    @SubscribeEvent
    public static void tracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer viewer && event.getTarget() instanceof ServerPlayer target)
            ModNetworking.sendToPlayer(viewer, new WatchInspectSyncPacket(target.getUUID(), ACTIVE.containsKey(target.getUUID())));
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) { ACTIVE.remove(event.getEntity().getUUID()); }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) { ACTIVE.clear(); }

    private record Held(ResourceKey<Level> dimension, int slot, Item main, Item off, long refreshed) { }
}
