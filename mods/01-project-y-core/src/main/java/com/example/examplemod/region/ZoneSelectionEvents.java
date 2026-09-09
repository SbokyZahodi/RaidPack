package com.example.examplemod.region;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.OpenZoneEditorPacket;
import com.example.examplemod.network.ProjectYNotifications;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Handles the in-world two-click selection tool. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ZoneSelectionEvents {
    private static final int REQUIRED_PERMISSION_LEVEL = 2;

    private ZoneSelectionEvents() {
    }

    @SubscribeEvent
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (!isSelectionWand(event.getEntity(), event.getHand())) {
            return;
        }

        event.setCanceled(true);
        if (event.getLevel().isClientSide() || !hasPermission(event.getEntity())) {
            return;
        }

        if (event.getEntity().isShiftKeyDown() && event.getEntity() instanceof ServerPlayer player) {
            ModNetworking.sendToPlayer(player, new OpenZoneEditorPacket());
            return;
        }

        BlockPos position = event.getPos();
        ZoneSelectionManager.setPosition(
                event.getEntity().getUUID(),
                1,
                event.getLevel().dimension().location().toString(),
                position);
        sendPositionMessage(event.getEntity(), 1, position);
    }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!isSelectionWand(event.getEntity(), event.getHand())) {
            return;
        }

        event.setCanceled(true);
        if (event.getLevel().isClientSide() || !hasPermission(event.getEntity())) {
            return;
        }

        if (event.getEntity().isShiftKeyDown() && event.getEntity() instanceof ServerPlayer player) {
            ModNetworking.sendToPlayer(player, new OpenZoneEditorPacket());
            return;
        }

        BlockPos position = event.getPos();
        ZoneSelectionManager.setPosition(
                event.getEntity().getUUID(),
                2,
                event.getLevel().dimension().location().toString(),
                position);
        sendPositionMessage(event.getEntity(), 2, position);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        // Do not touch the transient selection map while Forge is tearing down
        // an integrated server. The map is process-local and is discarded with
        // the server; avoiding the late class lookup prevents shutdown crashes.
    }

    private static boolean isSelectionWand(Player player, InteractionHand hand) {
        return player.getItemInHand(hand).is(ExampleMod.ZONE_WAND.get());
    }

    private static boolean hasPermission(Player player) {
        return player.hasPermissions(REQUIRED_PERMISSION_LEVEL);
    }

    private static void sendPositionMessage(Player player, int index, BlockPos position) {
        String label = index == 1 ? "Позиция 1" : "Позиция 2";
        String first = label + ": "
                + position.getX() + " " + position.getY() + " " + position.getZ();
        boolean complete = ZoneSelectionManager.get(player.getUUID())
                .map(ZoneSelectionManager.Selection::isComplete).orElse(false);
        if (player instanceof ServerPlayer serverPlayer) {
            ProjectYNotifications.notify(serverPlayer, first);
            if (complete) {
                ProjectYNotifications.notify(serverPlayer,
                        "Выделение готово. Используйте /projecty zones create <id> <type>");
            }
            return;
        }
        player.sendSystemMessage(Component.literal("[Project Y] " + first));
        if (complete) {
            player.sendSystemMessage(Component.literal(
                    "Выделение готово. Используйте /projecty zones create <id> <type>"));
        }
    }
}
