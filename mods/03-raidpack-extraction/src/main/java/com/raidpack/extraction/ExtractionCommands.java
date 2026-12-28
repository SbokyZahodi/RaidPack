package com.raidpack.extraction;

import com.raidpack.ExampleMod;
import com.raidpack.decor.RaidCrateLoot;
import com.raidpack.inventory.ProjectYPickupRelay;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.raidpack.world.RaidLocations;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Administrative commands for the first Agroprom raid slice. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ExtractionCommands {
    private ExtractionCommands() {
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("raidpack")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("raid")
                        .then(Commands.literal("start").executes(ExtractionCommands::start)
                                .then(Commands.argument("location", StringArgumentType.word())
                                        .suggests((context, builder) -> {
                                            RaidLocations.ALL.forEach(location -> builder.suggest(location.id()));
                                            return builder.buildFuture();
                                        })
                                        .executes(context -> start(context,
                                                StringArgumentType.getString(context, "location")))))
                        .then(Commands.literal("status").executes(ExtractionCommands::status))
                        .then(Commands.literal("abort").executes(ExtractionCommands::abort))
                        .then(Commands.literal("extract").executes(ExtractionCommands::extract))
                        .then(Commands.literal("loot").executes(ExtractionCommands::loot))
                        .then(Commands.literal("intel")
                                .executes(ExtractionCommands::intelStatus)
                                .then(Commands.literal("give").executes(ExtractionCommands::intelGive)))
                        .then(Commands.literal("modifier")
                                .executes(ExtractionCommands::modifierStatus)
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .suggests((context, builder) -> {
                                            for (var modifier : com.raidpack.world.RaidModifier.values()) {
                                                if (modifier.isEnabled()) {
                                                    builder.suggest(modifier.id());
                                                }
                                            }
                                            return builder.buildFuture();
                                        })
                                        .executes(context -> setModifier(context,
                                                StringArgumentType.getString(context, "id")))))
                        .then(Commands.literal("tier2")
                                .then(Commands.literal("unlock").executes(ctx -> setTier2(ctx, true)))
                                .then(Commands.literal("lock").executes(ctx -> setTier2(ctx, false)))
                                .then(Commands.literal("map").executes(ExtractionCommands::giveTier2Pass))
                                .then(Commands.literal("pass").executes(ExtractionCommands::giveTier2Pass)))
                        .then(Commands.literal("validate").executes(ExtractionCommands::validate)))
                .then(Commands.literal("granit")
                        .then(Commands.literal("test").executes(ExtractionCommands::granitTest))
                        .then(Commands.literal("enter").executes(ExtractionCommands::granitEnter))
                        .then(Commands.literal("exit").executes(ExtractionCommands::granitExit))
                        .then(Commands.literal("status").executes(ExtractionCommands::granitStatus))
                        .then(Commands.literal("reroll").executes(ExtractionCommands::granitReroll))
                        .then(Commands.literal("pass").executes(ExtractionCommands::granitGivePass))
                        .then(Commands.literal("report").executes(ExtractionCommands::granitGiveReport))));
    }

    private static int setTier2(CommandContext<CommandSourceStack> context, boolean unlocked)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        com.raidpack.hideout.HideoutService.setTier2Unlocked(player, unlocked);
        context.getSource().sendSuccess(() -> Component.literal("[RaidPack] Tier 2 route "
                + (unlocked ? "unlocked" : "locked") + "."), false);
        return 1;
    }

    private static int giveTier2Pass(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        var remainder = ProjectYPickupRelay.addBackpackFirst(player.getInventory(),
                new net.minecraft.world.item.ItemStack(ExampleMod.TIER2_PASS.get()));
        if (!remainder.isEmpty()) player.drop(remainder, false);
        context.getSource().sendSuccess(() -> Component.literal("[RaidPack] North Trail Map (T2) given."), false);
        return 1;
    }

    private static int intelStatus(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        context.getSource().sendSuccess(() -> Component.literal("[RaidPack] ")
                .append(RaidDiscovery.diagnostic(player)), false);
        return 1;
    }

    private static int intelGive(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        var pda = RaidDiscovery.diagnosticPda(player);
        if (pda.isEmpty()) {
            context.getSource().sendFailure(Component.literal("[RaidPack] ").append(RaidDiscovery.diagnostic(player)));
            return 0;
        }
        var remainder = ProjectYPickupRelay.addBackpackFirst(player.getInventory(), pda);
        if (!remainder.isEmpty()) player.drop(remainder, false);
        context.getSource().sendSuccess(() -> Component.literal("[RaidPack] ")
                .append(Component.translatable("command.raidpack.intel_given")), false);
        return 1;
    }

    private static int start(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        return start(context, "agroprom");
    }

    private static int start(CommandContext<CommandSourceStack> context, String locationId)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        AgropromRaid.StartResult result = AgropromRaid.start(player, locationId);
        if (result.ok()) {
            source.sendSuccess(() -> Component.literal("[RaidPack] ")
                    .append(Component.translatable("command.raidpack.raid_started", locationId))
                    .withStyle(ChatFormatting.GOLD), false);
            return 1;
        }
        source.sendFailure(Component.literal("[RaidPack] ").append(result.message()));
        return 0;
    }

    private static int status(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        AgropromRaid.Status status = AgropromRaid.status(player);
        if (!status.active()) {
            source.sendSuccess(() -> Component.literal("[RaidPack] ")
                    .append(status.result())
                    .append(Component.translatable("command.raidpack.status_radiation", status.radiation()))
                    .withStyle(ChatFormatting.GRAY), false);
            return 1;
        }
        Component channel = status.channelExit().isBlank()
                ? Component.translatable("command.raidpack.none")
                : Component.literal(status.channelExit())
                        .append(Component.translatable("command.raidpack.channel_seconds",
                                seconds(status.channelRemainingTicks())));
        source.sendSuccess(() -> Component.literal("[RaidPack] ")
                .append(Component.translatable("command.raidpack.status_active",
                        Component.translatable(com.raidpack.world.ActiveRaidState.current().titleKey()),
                        seconds(status.remainingTicks()), channel, status.radiation()))
                .withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    private static int modifierStatus(CommandContext<CommandSourceStack> context) {
        var current = com.raidpack.world.ActiveRaidState.current();
        context.getSource().sendSuccess(() -> Component.literal("[RaidPack] ")
                .append(Component.translatable("command.raidpack.modifier_current", Component.translatable(current.titleKey()), current.id()))
                .withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    private static int setModifier(CommandContext<CommandSourceStack> context, String rawId) {
        var modifier = com.raidpack.world.RaidModifier.fromId(rawId);
        if (!modifier.id().equalsIgnoreCase(rawId == null ? "" : rawId.trim())) {
            context.getSource().sendFailure(Component.literal("[RaidPack] ")
                    .append(Component.translatable("command.raidpack.modifier_unknown", rawId)));
            return 0;
        }
        com.raidpack.world.ActiveRaidState.queueOverride(modifier);
        context.getSource().sendSuccess(() -> Component.literal("[RaidPack] ")
                .append(Component.translatable("command.raidpack.modifier_queued", Component.translatable(modifier.titleKey())))
                .withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static int abort(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        if (!AgropromRaid.abort(player, Component.translatable("command.raidpack.raid_aborted_admin"))) {
            source.sendFailure(Component.literal("[RaidPack] ")
                    .append(Component.translatable("command.raidpack.no_active_raid")));
            return 0;
        }
        return 1;
    }

    private static int extract(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        if (!AgropromRaid.forceExtract(player)) {
            source.sendFailure(Component.literal("[RaidPack] ")
                    .append(Component.translatable("command.raidpack.no_active_raid")));
            return 0;
        }
        return 1;
    }

    private static int validate(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        AgropromRaid.Validation validation = AgropromRaid.validate(source.getLevel());
        if (validation.valid()) {
            source.sendSuccess(() -> Component.literal("[RaidPack] ")
                    .append(Component.translatable("command.raidpack.agroprom_ready"))
                    .withStyle(ChatFormatting.GREEN), false);
            return 1;
        }
        source.sendFailure(Component.literal("[RaidPack] ")
                .append(Component.translatable("command.raidpack.missing_objects",
                        String.join(", ", validation.missing()))));
        return 0;
    }

    /**
     * Ручной рефил рейдового лута: заполняет все декор-ящики внутри
     * {@code raid_boundary} кроме {@code safe_zone}. Нужно для проверки
     * расстановки лута без перезапуска рейда.
     */
    private static int loot(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        int filled = RaidCrateLoot.fillOnRaidStart(source.getLevel());
        if (filled < 0) {
            source.sendFailure(Component.literal("[RaidPack] ")
                    .append(Component.translatable("command.raidpack.missing_boundary")));
            return 0;
        }
        int count = filled;
        source.sendSuccess(() -> Component.literal("[RaidPack] ")
                .append(Component.translatable("command.raidpack.loot_filled", count))
                .withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static long seconds(long ticks) {
        return Math.max(0L, (ticks + 19L) / 20L);
    }

    private static int granitTest(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        com.raidpack.extraction.granit.GranitTestLoadout.equipAndEnter(player);
        context.getSource().sendSuccess(() -> Component.literal(
                "[RaidPack] Тестовый набор для «Гранита» выдан (АО-4, M4A1, M1014, налобник, ПНВ, медицина, патроны). Вход в лабораторию...")
                .withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    private static int granitEnter(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        com.raidpack.extraction.granit.GranitDungeonInstance.tryBeginEntry(
                player.serverLevel(), player.blockPosition(), player, false, false);
        context.getSource().sendSuccess(() -> Component.literal("[RaidPack] Entering Granit dungeon instance..."), false);
        return 1;
    }

    private static int granitExit(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        com.raidpack.extraction.granit.GranitDungeonInstance.tryBeginExit(
                player.serverLevel(), player.blockPosition(), player);
        context.getSource().sendSuccess(() -> Component.literal("[RaidPack] Exiting Granit dungeon instance..."), false);
        return 1;
    }

    private static int granitStatus(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        boolean inside = com.raidpack.extraction.granit.GranitDungeonInstance.isInDungeon(player);
        long rem = seconds(com.raidpack.extraction.granit.GranitDungeonInstance.remainingTicks(player));
        String summary = com.raidpack.extraction.granit.GranitDungeonDirector.diagnosticSummary();
        context.getSource().sendSuccess(() -> Component.literal(
                "[RaidPack][Granit] inside=" + inside + " remaining=" + rem + "s | " + summary), false);
        return 1;
    }

    private static int granitReroll(CommandContext<CommandSourceStack> context) {
        com.raidpack.extraction.granit.GranitDungeonDirector.startFreshRun(context.getSource().getLevel());
        String summary = com.raidpack.extraction.granit.GranitDungeonDirector.diagnosticSummary();
        context.getSource().sendSuccess(() -> Component.literal("[RaidPack][Granit] rerolled: " + summary), false);
        return 1;
    }

    private static int granitGivePass(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        var rem = ProjectYPickupRelay.addBackpackFirst(player.getInventory(),
                new net.minecraft.world.item.ItemStack(ExampleMod.GRANIT_DUNGEON_PASS.get()));
        if (!rem.isEmpty()) player.drop(rem, false);
        context.getSource().sendSuccess(() -> Component.literal("[RaidPack] Granit Pass given."), false);
        return 1;
    }

    private static int granitGiveReport(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        var rem = ProjectYPickupRelay.addBackpackFirst(player.getInventory(),
                new net.minecraft.world.item.ItemStack(ExampleMod.GRANIT_INCIDENT_REPORT.get()));
        if (!rem.isEmpty()) player.drop(rem, false);
        context.getSource().sendSuccess(() -> Component.literal("[RaidPack] Granit Emergency Data Carrier given."), false);
        return 1;
    }
}
