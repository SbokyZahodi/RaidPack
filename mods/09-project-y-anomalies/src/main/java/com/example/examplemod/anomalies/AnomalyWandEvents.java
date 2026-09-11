package com.example.examplemod.anomalies;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.ProjectYNotifications;
import com.example.examplemod.region.ZoneRegion;
import com.example.examplemod.region.ZoneRegionSync;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** In-world click handling for the single-anomaly authoring wand. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class AnomalyWandEvents {
    private static final int REQUIRED_PERMISSION_LEVEL = 2;
    private static final double REMOVE_RADIUS_BLOCKS = 8.0D;

    private AnomalyWandEvents() {
    }

    @SubscribeEvent
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (!isAnomalyWand(event.getEntity(), event.getHand())) {
            return;
        }
        // Never break blocks with the authoring tool. Left clicks never change
        // the type: it switches only through the picker menu (client
        // Shift+LeftClick) or the explicit set command.
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!isAnomalyWand(event.getEntity(), event.getHand())) {
            return;
        }
        event.setCanceled(true);
        // Mark the click consumed on both sides. Without an explicit SUCCESS
        // the cancelled block click degrades to PASS on the client, which then
        // falls through to air use (Item.use) and silently cycles the wand
        // type right after every placement.
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide()));
        if (event.getLevel().isClientSide() || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (!hasPermission(event.getEntity()) || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (player.isShiftKeyDown()) {
            removeNearest(player, level, event.getPos());
        } else {
            placeSingle(player, level, event.getPos());
        }
    }

    private static void placeSingle(ServerPlayer player, ServerLevel level, BlockPos ground) {
        ItemStack stack = player.getItemInHand(InteractionHand.MAIN_HAND);
        if (!(stack.getItem() instanceof AnomalyWandItem)) {
            stack = player.getItemInHand(InteractionHand.OFF_HAND);
        }
        AnomalyType type = stack.getItem() instanceof AnomalyWandItem
                ? AnomalyWandItem.getType(stack) : AnomalyType.ELECTRA;
        ZoneRegion region = AnomalySingles.placeSingle(level, ground, type);
        ZoneRegionSync.broadcast(player.getServer());
        ProjectYNotifications.notify(player, "Аномалия " + type.title() + ": "
                + ground.getX() + " " + ground.getY() + " " + ground.getZ());
    }

    private static void removeNearest(ServerPlayer player, ServerLevel level, BlockPos clicked) {
        Vec3 anchor = Vec3.atCenterOf(clicked);
        AnomalyInstance nearest = AnomalySingles.removeNearest(level, anchor, REMOVE_RADIUS_BLOCKS);
        if (nearest == null) {
            ProjectYNotifications.notify(player, "Поблизости нет аномалии для удаления.");
            return;
        }
        ZoneRegionSync.broadcast(player.getServer());
        ProjectYNotifications.notify(player, "Аномалия " + nearest.type().title()
                + " удалена: " + nearest.region().id());
    }

    private static boolean isAnomalyWand(Player player, InteractionHand hand) {
        return player.getItemInHand(hand).is(ExampleMod.ANOMALY_WAND.get());
    }

    private static boolean hasPermission(Player player) {
        return player.hasPermissions(REQUIRED_PERMISSION_LEVEL);
    }
}
