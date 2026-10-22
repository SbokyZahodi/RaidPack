package com.example.examplemod.ai.trade;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.inventory.ProjectYCurrency;
import com.example.examplemod.trade.ProjectYFenceMenu;
import com.example.examplemod.trade.TraderTrade;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkHooks;

/**
 * Server-side owner of the fence (Скупщик). The fence is authored in the map
 * and copied with its entity data; the operator command remains available for
 * deliberate placement.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class FenceDirector {
    private FenceDirector() {
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("projecty")
                .then(Commands.literal("fence")
                        .then(Commands.literal("spawn")
                                .requires(source -> source.hasPermission(2))
                                .executes(FenceDirector::spawn))
                        .then(Commands.literal("remove")
                                .requires(source -> source.hasPermission(2))
                                .executes(FenceDirector::removeNearby))));
    }

    /** Right-clicking a fence opens the sell screen instead of vanilla handling. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onFenceInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND
                || event.getLevel().isClientSide
                || !(event.getEntity() instanceof ServerPlayer player)
                || !(event.getTarget() instanceof FenceEntity fence)) {
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(net.minecraft.world.InteractionResult.CONSUME);
        openFor(player, fence);
    }

    /** Opens the authoritative sell menu anchored to this fence. */
    public static void openFor(ServerPlayer player, FenceEntity fence) {
        if (player == null || fence == null || !fence.isAlive()) {
            return;
        }
        Vec3 position = fence.position();
        MenuProvider provider = new SimpleMenuProvider(
                (containerId, inventory, menuPlayer) -> ProjectYFenceMenu.server(
                        containerId, inventory, position),
                Component.literal("Скупщик"));
        NetworkHooks.openScreen(player, provider, buffer -> {
            buffer.writeDouble(position.x);
            buffer.writeDouble(position.y);
            buffer.writeDouble(position.z);
            com.example.examplemod.inventory.ProjectYInventoryLayout.write(
                    com.example.examplemod.inventory.ProjectYInventoryLayout.loadFor(player), buffer);
            buffer.writeVarInt(com.example.examplemod.inventory.ProjectYWeaponLoadout.loadFor(player)
                    .getActiveInventorySlot() + 1);
        });
    }

    private static int spawn(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        ServerLevel level = player.serverLevel();
        // Same placement rule as the base traders: one step ahead at foot
        // level, no heightmap lookup that would drop the NPC onto roofs.
        Vec3 look = player.getLookAngle();
        double x = player.getX() + look.x * 1.5D;
        double z = player.getZ() + look.z * 1.5D;
        double y = player.getY();
        if (!spawnFence(level, new BlockPos((int) Math.floor(x), (int) Math.floor(y),
                (int) Math.floor(z)), player.getYRot())) {
            context.getSource().sendFailure(Component.literal(
                    "[Project Y] Мир отклонил появление скупщика."));
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.literal(
                        "[Project Y] Скупщик поставлен на базу.")
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static boolean spawnFence(ServerLevel level, BlockPos position, float yaw) {
        FenceEntity fence = ExampleMod.FENCE.get().create(level);
        if (fence == null) {
            return false;
        }
        fence.moveTo(position.getX() + 0.5D, position.getY(), position.getZ() + 0.5D, yaw, 0.0F);
        fence.setPersistenceRequired();
        fence.setInvulnerable(true);
        fence.setCanPickUpLoot(false);
        fence.applyFenceName("Скупщик");
        return level.addFreshEntity(fence);
    }

    private static int removeNearby(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        AABB box = player.getBoundingBox().inflate(TraderTrade.INTERACT_RANGE);
        int removed = 0;
        for (Entity candidate : player.serverLevel().getEntities(
                ExampleMod.FENCE.get(), box, Entity::isAlive)) {
            candidate.discard();
            removed++;
        }
        if (removed == 0) {
            context.getSource().sendFailure(Component.literal(
                    "[Project Y] Рядом нет скупщиков."));
            return 0;
        }
        int finalRemoved = removed;
        context.getSource().sendSuccess(() -> Component.literal(
                        "[Project Y] Убрано скупщиков: " + finalRemoved + ".")
                .withStyle(ChatFormatting.YELLOW), true);
        return 1;
    }
}
