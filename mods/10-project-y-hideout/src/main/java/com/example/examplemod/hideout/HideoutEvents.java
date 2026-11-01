package com.example.examplemod.hideout;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.hideout.compat.ZcraftHideoutCompat;
import com.example.examplemod.network.ProjectYNotifications;
import com.example.examplemod.network.ModNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.level.PistonEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class HideoutEvents {
    private HideoutEvents() { }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void interact(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)
                || !HideoutService.applicable(level)) return;
        // Check both hands before ZCraft can create any collision proxies or open a station UI.
        if (event.getItemStack().getItem() instanceof BlockItem item) {
            BlockPlaceContext context = new BlockPlaceContext(player, event.getHand(), event.getItemStack(), event.getHitVec());
            BlockState state = item.getBlock().getStateForPlacement(context);
            String problem = state == null ? null : conflict(level, state, context.getClickedPos());
            if (problem != null) {
                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.FAIL);
                ProjectYNotifications.notify(player, problem);
                return;
            }
        }
        String kind = HideoutService.managedKind(level, event.getPos());
        if (!kind.isBlank()) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            if (event.getHand() == InteractionHand.MAIN_HAND) HideoutSessions.open(player, kind, event.getPos());
            return;
        }
    }
    private static String conflict(ServerLevel level, BlockState state, BlockPos pos) {
        try {
            var reservation = HideoutReservations.conflict(ZcraftHideoutCompat.occupiedCells(state, pos));
            return reservation == null ? null : "Место зарезервировано под " + reservation.title() + ".";
        } catch (IllegalStateException error) {
            // Unknown geometry near the building must not bypass the reservation.
            return HideoutReservations.near(pos, 16)
                    ? "Не удалось проверить размеры мебели." : null;
        }
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void placed(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !HideoutService.applicable(level)) return;
        String reason = conflict(level, event.getPlacedBlock(), event.getPos());
        if (event instanceof BlockEvent.EntityMultiPlaceEvent multi) {
            for (var snapshot : multi.getReplacedBlockSnapshots()) {
                if (HideoutReservations.conflict(java.util.List.of(snapshot.getPos())) != null) reason = "Место зарезервировано под оборудование убежища.";
            }
        }
        if (reason != null) {
            event.setCanceled(true);
            if (event.getEntity() instanceof ServerPlayer player) ProjectYNotifications.notify(player, reason);
        }
    }
    public static boolean protectedBlock(ServerLevel level, BlockPos pos) {
        if (HideoutService.managed(level, pos)) return true;
        for (var site : HideoutLayout.SITES) for (var equipment : HideoutLayout.equipment(site.id()))
            if (equipment.mount() == HideoutLayout.Mount.WALL
                    && equipment.pos().relative(equipment.facing().getOpposite()).equals(pos)) return true;
        // Protect only supports directly below a planned object's footprint.
        for (var area : HideoutReservations.all()) {
            var cells = area.cells();
            if (cells.contains(pos.above()) && !cells.contains(pos)) return true;
        }
        return false;
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void broken(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level && HideoutService.applicable(level)
                && protectedBlock(level, event.getPos())) {
            event.setCanceled(true);
            if (event.getPlayer() instanceof ServerPlayer player) ProjectYNotifications.notify(player, "Оборудование убежища закреплено на месте.");
        }
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void explosion(ExplosionEvent.Detonate event) {
        if (event.getLevel() instanceof ServerLevel level && HideoutService.applicable(level))
            event.getAffectedBlocks().removeIf(pos -> protectedBlock(level, pos));
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void piston(PistonEvent.Pre event) {
        if (event.getLevel() instanceof ServerLevel level && HideoutService.applicable(level)
                && HideoutReservations.near(event.getPos(), 13))
            event.setCanceled(true);
    }
    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        if (player.tickCount % 100 == 0) {
            if (!com.example.examplemod.extraction.AgropromRaid.isActive(player)) HideoutService.ensureBase(player);
            syncReservations(player);
        }
        var state = HideoutService.state(player);
        long remaining = state.getLong("KitchenRemaining");
        if (state.getBoolean("kitchen") && remaining > 0) {
            state.putLong("KitchenRemaining", HideoutRules.advanceKitchen(remaining, 1));
            if (remaining == 1 || player.tickCount % 20 == 0) HideoutData.get(player.serverLevel()).setDirty();
        }
        HideoutSessions.tick(player);
        HideoutRadio.tick(player);
    }
    private static void syncReservations(ServerPlayer player) {
        ModNetworking.sendToPlayer(player, new HideoutReservationsPacket(HideoutService.applicable(player.serverLevel())));
    }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) { HideoutService.ensureBase(player); syncReservations(player); }
    }
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) syncReservations(player);
    }
    @SubscribeEvent public static void respawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) syncReservations(player);
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) { HideoutSessions.close(event.getEntity().getUUID()); }
    @SubscribeEvent public static void stop(ServerStoppedEvent event) { HideoutSessions.clear(); }
}
