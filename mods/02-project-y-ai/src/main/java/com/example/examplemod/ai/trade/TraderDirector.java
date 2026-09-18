package com.example.examplemod.ai.trade;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.inventory.ProjectYCurrency;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.OpenTraderPacket;
import com.example.examplemod.pda.ProjectYPdaCatalog;
import com.example.examplemod.pda.ProjectYReputation;
import com.example.examplemod.trade.TraderTrade;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Server-side owner of base traders.
 *
 * <p>Base traders are authored map entities. The operator command remains
 * available for deliberate placement, but character creation never creates
 * additional traders.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class TraderDirector {
    private TraderDirector() {
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("projecty")
                .then(Commands.literal("trader")
                        .then(Commands.literal("spawn")
                                .requires(source -> source.hasPermission(2))
                                .then(Commands.argument("trader", StringArgumentType.word())
                                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                ProjectYPdaCatalog.TRADERS.stream()
                                                        .map(ProjectYPdaCatalog.Trader::id), builder))
                                        .executes(TraderDirector::spawn))
                                .executes(TraderDirector::spawnDefault))
                        .then(Commands.literal("remove")
                                .requires(source -> source.hasPermission(2))
                                .executes(TraderDirector::removeNearby))));
    }

    /** Right-clicking a trader opens the trade screen instead of vanilla handling. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onTraderInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND
                || event.getLevel().isClientSide
                || !(event.getEntity() instanceof ServerPlayer player)
                || !(event.getTarget() instanceof TraderEntity trader)) {
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(net.minecraft.world.InteractionResult.CONSUME);
        openFor(player, trader);
    }

    /** Sends the authoritative trader snapshot that opens the client screen. */
    public static void openFor(ServerPlayer player, TraderEntity trader) {
        if (player == null || trader == null || !trader.isAlive()) {
            return;
        }
        String traderId = trader.getTraderId();
        if (traderId.isBlank()) {
            traderId = TraderTrade.MERCHANT_TRADER_ID;
            trader.setTraderId(traderId);
        }
        if (!TraderTrade.MERCHANT_TRADER_ID.equals(traderId)) {
            // Quest-givers do not trade: their work lives on the PDA board.
            com.example.examplemod.network.ProjectYNotifications.notify(player,
                    displayName(traderId) + ": я не торгую. Задания смотри в ПДА (P),"
                            + " за покупками — к Центе.");
            return;
        }
        // The suit is the trader's rendered body now, not equipment.
        // Strip legacy chest pieces from earlier spawns so the armor layer
        // cannot double-draw the torso over the suit.
        if (trader.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST)
                .getItem() instanceof com.example.examplemod.content.LegacyArmorItem) {
            trader.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST,
                    net.minecraft.world.item.ItemStack.EMPTY);
        }
        int traderIndex = ProjectYPdaCatalog.traderIndex(traderId);
        int reputation = traderIndex >= 0 ? ProjectYReputation.get(player, traderIndex) : 0;
        ModNetworking.sendToPlayer(player, new OpenTraderPacket(
                traderId, traderIndex, reputation, ProjectYCurrency.getRoubles(player)));
    }

    private static int spawnDefault(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        return spawn(context, ProjectYPdaCatalog.TRADERS.get(0).id());
    }

    private static int spawn(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        return spawn(context, StringArgumentType.getString(context, "trader"));
    }

    private static int spawn(CommandContext<CommandSourceStack> context, String traderId)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        if (ProjectYPdaCatalog.traderIndex(traderId) < 0) {
            context.getSource().sendFailure(Component.literal(
                    "[Project Y] Неизвестный торговец: " + traderId));
            return 0;
        }
        ServerLevel level = player.serverLevel();
        // Spawn exactly where the operator stands: one step ahead at foot
        // level. No heightmap lookup — that is what used to throw traders
        // onto roofs when spawned indoors.
        net.minecraft.world.phys.Vec3 look = player.getLookAngle();
        double x = player.getX() + look.x * 1.5D;
        double z = player.getZ() + look.z * 1.5D;
        double y = player.getY();
        if (!spawnTrader(level, traderId, new BlockPos((int) Math.floor(x), (int) Math.floor(y),
                (int) Math.floor(z)), player.getYRot())) {
            context.getSource().sendFailure(Component.literal(
                    "[Project Y] Мир отклонил появление торговца."));
            return 0;
        }
        String finalTraderId = traderId;
        context.getSource().sendSuccess(() -> Component.literal(
                        "[Project Y] " + displayName(finalTraderId) + " поставлен на базу."
                                + (TraderTrade.MERCHANT_TRADER_ID.equals(finalTraderId)
                                        ? "" : " Торгует только Цента."))
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static boolean spawnTrader(ServerLevel level, String traderId, BlockPos position) {
        return spawnTrader(level, traderId, position, 0.0F);
    }

    private static boolean spawnTrader(ServerLevel level, String traderId, BlockPos position, float yaw) {
        TraderEntity trader = ExampleMod.TRADER.get().create(level);
        if (trader == null) {
            return false;
        }
        trader.moveTo(position.getX() + 0.5D, position.getY(), position.getZ() + 0.5D, yaw, 0.0F);
        trader.setTraderId(traderId);
        trader.setPersistenceRequired();
        trader.setInvulnerable(true);
        trader.setCanPickUpLoot(false);
        trader.applyTraderName(displayName(traderId));
        return level.addFreshEntity(trader);
    }

    private static int removeNearby(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        AABB box = player.getBoundingBox().inflate(TraderTrade.INTERACT_RANGE);
        int removed = 0;
        for (Entity candidate : player.serverLevel().getEntities(
                ExampleMod.TRADER.get(), box, Entity::isAlive)) {
            candidate.discard();
            removed++;
        }
        if (removed == 0) {
            context.getSource().sendFailure(Component.literal(
                    "[Project Y] Рядом нет торговцев."));
            return 0;
        }
        int finalRemoved = removed;
        context.getSource().sendSuccess(() -> Component.literal(
                        "[Project Y] Убрано торговцев: " + finalRemoved + ".")
                .withStyle(ChatFormatting.YELLOW), true);
        return 1;
    }

    private static String displayName(String traderId) {
        return switch (traderId) {
            case "centa" -> "Цента // Торговец";
            case "grinch" -> "Гринч // Снабженец";
            case "umnik" -> "Умник // Техник";
            case "skif" -> "Скиф // Проводник";
            case "voron" -> "Ворон // Разведчик";
            default -> traderId + " // Торговец";
        };
    }
}
