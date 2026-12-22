package com.raidpack.hideout;

import com.raidpack.ExampleMod;
import com.raidpack.content.RadioCassetteContent;
import com.raidpack.hideout.compat.ZcraftHideoutCompat;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.ProjectYNotifications;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;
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
                ProjectYNotifications.notify(player, messageComponent(problem));
                return;
            }
        }
        String kind = HideoutService.managedKind(level, event.getPos());
        if (!kind.isBlank()) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            if (event.getHand() == InteractionHand.MAIN_HAND) {
                if (kind.equals("radio")) {
                    if (!player.isShiftKeyDown() && RadioCassetteContent.isCassette(player.getMainHandItem())) {
                        HideoutRadio.use(player, event.getPos(), false);
                    } else if (player.isShiftKeyDown()) {
                        HideoutRadio.toggleFromWorld(player, event.getPos());
                    } else {
                        HideoutSessions.open(player, "radio", event.getPos());
                    }
                } else if (kind.equals("medbay")) {
                    if (HideoutService.access(player, "medbay", event.getPos()) && HideoutService.level(player, "medbay") > 0) {
                        if (player.isShiftKeyDown()) {
                            int lvl = HideoutService.level(player, "medbay");
                            String err = HideoutService.rehabilitateAtMedbay(player);
                            if (err.isBlank()) {
                                player.displayClientMessage(Component.translatable("g2.medbay.rehab_done_" + lvl), true);
                            } else {
                                player.displayClientMessage(messageComponent(err), true);
                            }
                        } else {
                            HideoutSessions.open(player, "medbay", event.getPos());
                        }
                    }
                } else HideoutSessions.open(player, kind, event.getPos());
            }
        }
    }

    private static String conflict(ServerLevel level, BlockState state, BlockPos pos) {
        try {
            var reservation = HideoutReservations.conflict(ZcraftHideoutCompat.occupiedCells(state, pos));
            return reservation == null ? null : "g2.hideout.reserved_for\u0001" + reservation.title();
        } catch (IllegalStateException error) {
            // Unknown geometry near the building must not bypass the reservation.
            return HideoutReservations.near(pos, 16)
                    ? "g2.hideout.cannot_check_size" : null;
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void placed(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !HideoutService.applicable(level)) return;
        String reason = conflict(level, event.getPlacedBlock(), event.getPos());
        if (event instanceof BlockEvent.EntityMultiPlaceEvent multi) {
            for (var snapshot : multi.getReplacedBlockSnapshots()) {
                if (HideoutReservations.conflict(java.util.List.of(snapshot.getPos())) != null) reason = "g2.hideout.reserved_equipment";
            }
        }
        if (reason != null) {
            event.setCanceled(true);
            if (event.getEntity() instanceof ServerPlayer player) ProjectYNotifications.notify(player, messageComponent(reason));
        }
    }

    public static boolean protectedBlock(ServerLevel level, BlockPos pos) {
        if (HideoutService.managed(level, pos)) return true;
        if (HideoutIntroService.isProtectedSofa(level, pos)) return true;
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
            if (!com.raidpack.extraction.AgropromRaid.isActive(player)) HideoutService.ensureBase(player);
            syncReservations(player);
            HideoutRadio.sync(player);
            HideoutService.syncNeeded(player);
            RadioForecast.tickAlerts(player);
        }
        HideoutSessions.tick(player);
    }

    private static void syncReservations(ServerPlayer player) {
        ModNetworking.sendToPlayer(player, new HideoutReservationsPacket(HideoutService.applicable(player.serverLevel())));
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            HideoutService.ensureBase(player);
            syncReservations(player);
            HideoutRadio.sync(player);
            HideoutService.syncNeeded(player);
            HideoutIntroService.tryStartOnLogin(player);
        }
    }

    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            syncReservations(player);
            HideoutRadio.sync(player);
            HideoutService.syncNeeded(player);
        }
    }

    @SubscribeEvent public static void respawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            syncReservations(player);
            HideoutRadio.sync(player);
            HideoutService.syncNeeded(player);
        }
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) { HideoutSessions.close(event.getEntity().getUUID()); }

    @SubscribeEvent public static void stop(ServerStoppedEvent event) { HideoutSessions.clear(); }

    /** Resolves a g2 message (optionally control-char joined args) into a component. */
    private static Component messageComponent(String message) {
        if (message.startsWith("g2.")) {
            int sep = message.indexOf(1);
            if (sep >= 0) {
                String[] parts = message.split("\u0001", -1);
                Object[] args = new Object[parts.length - 1];
                for (int i = 1; i < parts.length; i++) {
                    args[i - 1] = (parts[i].startsWith("g2.") || parts[i].startsWith("block.") || parts[i].startsWith("item."))
                            ? Component.translatable(parts[i]) : parts[i];
                }
                return Component.translatable(parts[0], args);
            }
            return Component.translatable(message);
        }
        return Component.literal(message);
    }
}
