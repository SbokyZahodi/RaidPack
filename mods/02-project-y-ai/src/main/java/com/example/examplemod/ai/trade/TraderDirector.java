package com.example.examplemod.ai.trade;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.inventory.ProjectYCurrency;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.OpenTraderPacket;
import com.example.examplemod.pda.ProjectYPdaCatalog;
import com.example.examplemod.pda.ProjectYRating;
import com.example.examplemod.trade.TraderTrade;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * Server-side owner of base traders.
 *
 * <p>Base NPCs are authored map entities. After the contact consolidation the
 * base keeps exactly one physical trader — the representative of the trade
 * association channel; every other contact works through the PDA. The
 * operator command remains available for deliberate placement, and
 * {@code /projecty trader cleanup} consolidates traders left over from older
 * saves into that single representative.</p>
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
                                .executes(TraderDirector::spawn))
                        .then(Commands.literal("cleanup")
                                .requires(source -> source.hasPermission(2))
                                .executes(TraderDirector::cleanup))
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
        if (com.example.examplemod.ai.hub.HubNpcDirector.isWorker(trader)) {
            com.example.examplemod.ai.hub.HubNpcDirector.open(player, trader);
            return;
        }
        if (com.example.examplemod.trade.FieldTrade.isFieldTrader(trader.getTraderId())) {
            com.example.examplemod.ai.events.RaidEventDirector.openTrade(player, trader);
            return;
        }
        if (HideoutScientist.isScientist(trader)) { HideoutScientist.open(player, trader); return; }
        String traderId = trader.getTraderId();
        if (traderId.isBlank()) {
            // Bodies authored before ids were stored were always the merchant.
            traderId = TraderTrade.MERCHANT_TRADER_ID;
            trader.setTraderId(traderId);
        }
        if (!TraderTrade.isMerchantTrader(traderId)) {
            // Leftover quest-givers do not trade: their work moved to the PDA.
            // The notification is a plain server-side string, so resolve the
            // channel name here instead of sending a translatable component.
            com.example.examplemod.network.ProjectYNotifications.notify(player,
                    TraderTrade.displayNameText(traderId)
                            + ": я не торгую. Поручения — в ПДА (P),"
                            + " покупки — у торгового представителя.");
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
        int factionIndex = ProjectYPdaCatalog.factionIndexForTrader(traderId);
        int rating = factionIndex >= 0 ? ProjectYRating.get(player) : 0;
        ModNetworking.sendToPlayer(player, new OpenTraderPacket(
                traderId, factionIndex, rating, ProjectYCurrency.getRoubles(player)));
    }

    /** Places the single trade-association representative at the operator's feet. */
    private static int spawn(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        ServerLevel level = player.serverLevel();
        // Spawn exactly where the operator stands: one step ahead at foot
        // level. No heightmap lookup — that is what used to throw traders
        // onto roofs when spawned indoors.
        Vec3 look = player.getLookAngle();
        double x = player.getX() + look.x * 1.5D;
        double z = player.getZ() + look.z * 1.5D;
        double y = player.getY();
        if (!spawnTrader(level, new BlockPos((int) Math.floor(x), (int) Math.floor(y),
                (int) Math.floor(z)), player.getYRot())) {
            context.getSource().sendFailure(Component.literal(
                    "[Project Y] Мир отклонил появление торгового представителя."));
            return 0;
        }
        Component displayName = TraderTrade.displayName(TraderTrade.MERCHANT_TRADER_ID);
        context.getSource().sendSuccess(() -> Component.literal("[Project Y] ")
                        .append(displayName)
                        .append(Component.literal(" — торговый представитель поставлен на базу."))
                        .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static boolean spawnTrader(ServerLevel level, BlockPos position, float yaw) {
        TraderEntity trader = ExampleMod.TRADER.get().create(level);
        if (trader == null) {
            return false;
        }
        trader.moveTo(position.getX() + 0.5D, position.getY(), position.getZ() + 0.5D, yaw, 0.0F);
        trader.setTraderId(TraderTrade.MERCHANT_TRADER_ID);
        trader.setPersistenceRequired();
        trader.setInvulnerable(true);
        trader.setCanPickUpLoot(false);
        trader.applyTraderName(TraderTrade.displayName(TraderTrade.MERCHANT_TRADER_ID));
        return level.addFreshEntity(trader);
    }

    /**
     * Consolidates every loaded base trader into the single merchant
     * representative: keeps exactly one trader of the merchant channel
     * (preferring the legacy {@code centa} body, then the one nearest to the
     * operator), normalizes its stored id and name, and discards all other
     * trader entities. Safe to run repeatedly; the player should stand near
     * the base so the NPC chunks are loaded.
     */
    private static int cleanup(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        MinecraftServer server = context.getSource().getServer();
        List<TraderEntity> traders = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            for (Entity entity : level.getAllEntities()) {
                if (entity instanceof TraderEntity trader && trader.isAlive() && !HideoutScientist.isScientist(trader)
                        && !com.example.examplemod.ai.hub.HubNpcDirector.isWorker(trader)
                        && !com.example.examplemod.trade.FieldTrade.isFieldTrader(trader.getTraderId())) {
                    traders.add(trader);
                }
            }
        }
        TraderEntity keeper = chooseMerchantKeeper(player, traders);
        if (traders.isEmpty()) {
            context.getSource().sendSuccess(() -> Component.literal(
                            "[Project Y] Торговцы не найдены — мир не изменён.")
                    .withStyle(ChatFormatting.YELLOW), true);
            return 1;
        }
        int removed = 0;
        for (TraderEntity trader : traders) {
            if (trader != keeper) {
                trader.discard();
                removed++;
            }
        }
        if (keeper == null) {
            int finalRemoved = removed;
            context.getSource().sendSuccess(() -> Component.literal(
                            "[Project Y] Торговый представитель не найден —"
                                    + " убрано всех торговцев: " + finalRemoved + "."
                                    + " На базе не осталось ни одного торговца.")
                    .withStyle(ChatFormatting.YELLOW), true);
            return 1;
        }
        keeper.setTraderId(TraderTrade.MERCHANT_TRADER_ID);
        keeper.applyTraderName(TraderTrade.displayName(TraderTrade.MERCHANT_TRADER_ID));
        keeper.setPersistenceRequired();
        keeper.setInvulnerable(true);
        keeper.setCanPickUpLoot(false);
        int finalRemoved = removed;
        context.getSource().sendSuccess(() -> Component.literal("[Project Y] ")
                        .append(TraderTrade.displayName(TraderTrade.MERCHANT_TRADER_ID))
                        .append(Component.literal(": торговый представитель оставлен на базе."
                                + " Убрано лишних торговцев: " + finalRemoved + "."))
                        .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    /**
     * Merchant body to keep: merchant-channel traders only (blank legacy ids
     * count as the merchant too), legacy {@code centa} first, then the body
     * nearest to the operator.
     */
    private static TraderEntity chooseMerchantKeeper(ServerPlayer player, List<TraderEntity> traders) {
        TraderEntity keeper = null;
        int keeperRank = Integer.MAX_VALUE;
        double keeperDistance = Double.MAX_VALUE;
        for (TraderEntity trader : traders) {
            String traderId = trader.getTraderId();
            if (!traderId.isBlank() && !TraderTrade.isMerchantTrader(traderId)) {
                continue;
            }
            int rank = TraderTrade.LEGACY_MERCHANT_TRADER_ID.equals(traderId) ? 0
                    : TraderTrade.MERCHANT_TRADER_ID.equals(traderId) ? 1 : 2;
            double distance = trader.level() == player.level()
                    ? trader.distanceToSqr(player) : Double.MAX_VALUE;
            if (keeper == null || rank < keeperRank
                    || (rank == keeperRank && distance < keeperDistance)) {
                keeper = trader;
                keeperRank = rank;
                keeperDistance = distance;
            }
        }
        return keeper;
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
}
