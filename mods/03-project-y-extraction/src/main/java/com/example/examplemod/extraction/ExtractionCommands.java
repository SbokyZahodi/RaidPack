package com.example.examplemod.extraction;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.decor.RaidCrateLoot;
import com.example.examplemod.inventory.ProjectYPickupRelay;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.example.examplemod.world.RaidLocations;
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
        dispatcher.register(Commands.literal("projecty")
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
                                            for (var modifier : com.example.examplemod.world.RaidModifier.values()) {
                                                builder.suggest(modifier.id());
                                            }
                                            return builder.buildFuture();
                                        })
                                        .executes(context -> setModifier(context,
                                                StringArgumentType.getString(context, "id")))))
                        .then(Commands.literal("validate").executes(ExtractionCommands::validate))));
    }

    private static int intelStatus(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        context.getSource().sendSuccess(() -> Component.literal(
                "[RaidPack] " + RaidDiscovery.diagnostic(player)), false);
        return 1;
    }

    private static int intelGive(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        var pda = RaidDiscovery.diagnosticPda(player);
        if (pda.isEmpty()) {
            context.getSource().sendFailure(Component.literal("[RaidPack] " + RaidDiscovery.diagnostic(player)));
            return 0;
        }
        var remainder = ProjectYPickupRelay.addBackpackFirst(player.getInventory(), pda);
        if (!remainder.isEmpty()) player.drop(remainder, false);
        context.getSource().sendSuccess(() -> Component.literal(
                "[RaidPack] Выдан ПДА с наводкой на существующий тайник текущего рейда."), false);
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
            source.sendSuccess(() -> Component.literal(
                    "[RaidPack] Рейд начат: " + locationId).withStyle(ChatFormatting.GOLD), false);
            return 1;
        }
        source.sendFailure(Component.literal("[RaidPack] " + result.message()));
        return 0;
    }

    private static int status(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        AgropromRaid.Status status = AgropromRaid.status(player);
        if (!status.active()) {
            source.sendSuccess(() -> Component.literal(
                    "[RaidPack] " + status.result() + " | радиация: " + status.radiation() + "/100"
            ).withStyle(ChatFormatting.GRAY), false);
            return 1;
        }
        String channel = status.channelExit().isBlank()
                ? "нет"
                : status.channelExit() + " (" + seconds(status.channelRemainingTicks()) + "с)";
        source.sendSuccess(() -> Component.literal(
                "[RaidPack] Рейд активен (" + com.example.examplemod.world.ActiveRaidState.current().displayName()
                        + ") | осталось " + seconds(status.remainingTicks())
                        + "с | эвакуация: " + channel + " | радиация: " + status.radiation() + "/100"
        ).withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    private static int modifierStatus(CommandContext<CommandSourceStack> context) {
        var current = com.example.examplemod.world.ActiveRaidState.current();
        context.getSource().sendSuccess(() -> Component.literal(
                "[RaidPack] Модификатор рейда: " + current.displayName() + " (" + current.id() + ")"
        ).withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    private static int setModifier(CommandContext<CommandSourceStack> context, String rawId) {
        var modifier = com.example.examplemod.world.RaidModifier.fromId(rawId);
        if (!modifier.id().equalsIgnoreCase(rawId == null ? "" : rawId.trim())) {
            context.getSource().sendFailure(Component.literal("[RaidPack] Неизвестный модификатор: " + rawId));
            return 0;
        }
        com.example.examplemod.world.ActiveRaidState.queueOverride(modifier);
        context.getSource().sendSuccess(() -> Component.literal(
                "[RaidPack] Для следующего рейда задан модификатор: " + modifier.displayName()
        ).withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static int abort(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        if (!AgropromRaid.abort(player, "Рейд остановлен администратором.")) {
            source.sendFailure(Component.literal("[RaidPack] Активного рейда нет."));
            return 0;
        }
        return 1;
    }

    private static int extract(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        if (!AgropromRaid.forceExtract(player)) {
            source.sendFailure(Component.literal("[RaidPack] Активного рейда нет."));
            return 0;
        }
        return 1;
    }

    private static int validate(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        AgropromRaid.Validation validation = AgropromRaid.validate(source.getLevel());
        if (validation.valid()) {
            source.sendSuccess(() -> Component.literal(
                    "[RaidPack] Агропром готов: сейв-зона, вход и 2 выхода найдены."
            ).withStyle(ChatFormatting.GREEN), false);
            return 1;
        }
        source.sendFailure(Component.literal("[RaidPack] Не хватает объектов: "
                + String.join(", ", validation.missing())));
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
            source.sendFailure(Component.literal("[RaidPack] Не найдена граница рейда 'raid_boundary'."));
            return 0;
        }
        int count = filled;
        source.sendSuccess(() -> Component.literal(
                "[RaidPack] Рейдовый лут заполнен: ящиков " + count + " (safe_zone пропущена)."
        ).withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static long seconds(long ticks) {
        return Math.max(0L, (ticks + 19L) / 20L);
    }
}
