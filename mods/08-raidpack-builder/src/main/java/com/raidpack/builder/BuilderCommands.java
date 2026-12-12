package com.raidpack.builder;

import com.raidpack.ExampleMod;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
// import net.minecraftforge.fml.common.Mod; // временно отключено вместе с подпиской выше

// TEMPORARILY DISABLED (2026-12-09): строительный модуль отключён по просьбе пользователя.
// Раскомментировать две строки ниже и вернуть импорт Mod, чтобы включить обратно.
// @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class BuilderCommands {
    private BuilderCommands() {
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("ai")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("undo").executes(context -> undo(context.getSource().getPlayerOrException()))
                        .then(Commands.argument("id", IntegerArgumentType.integer(1)).executes(context -> identified(context.getSource().getPlayerOrException(), "undo", IntegerArgumentType.getInteger(context, "id"), ""))))
                .then(Commands.literal("status").executes(context -> status(context.getSource().getPlayerOrException())))
                .then(Commands.literal("preview").then(Commands.argument("request", StringArgumentType.greedyString())
                        .executes(context -> build(context.getSource().getPlayerOrException(), StringArgumentType.getString(context, "request"), true))))
                .then(Commands.literal("apply").executes(context -> action(context.getSource().getPlayerOrException(), "apply", ""))
                        .then(Commands.argument("id", IntegerArgumentType.integer(1)).executes(context -> identified(context.getSource().getPlayerOrException(), "apply", IntegerArgumentType.getInteger(context, "id"), ""))))
                .then(Commands.literal("cancel").then(Commands.argument("id", IntegerArgumentType.integer(1))
                        .executes(context -> identified(context.getSource().getPlayerOrException(), "cancel", IntegerArgumentType.getInteger(context, "id"), ""))))
                .then(Commands.literal("discard").executes(context -> action(context.getSource().getPlayerOrException(), "discard", "")))
                .then(Commands.literal("revise")
                        .then(Commands.argument("id", IntegerArgumentType.integer(1)).then(Commands.argument("changes", StringArgumentType.greedyString())
                                .executes(context -> identified(context.getSource().getPlayerOrException(), "revise", IntegerArgumentType.getInteger(context, "id"), StringArgumentType.getString(context, "changes")))))
                        .then(Commands.argument("changes", StringArgumentType.greedyString())
                        .executes(context -> action(context.getSource().getPlayerOrException(), "revise", StringArgumentType.getString(context, "changes")))))
                .then(Commands.argument("request", StringArgumentType.greedyString())
                        .executes(context -> build(context.getSource().getPlayerOrException(),
                                StringArgumentType.getString(context, "request")))));
    }

    private static int build(ServerPlayer player, String request) {
        return build(player, request, false);
    }

    private static int build(ServerPlayer player, String request, boolean preview) {
        if (request.isBlank()) {
            player.sendSystemMessage(Component.translatable("g3.builder.command_describe"));
            return 0;
        }
        WorldEditSelectionCompat.Selection selection = WorldEditSelectionCompat.get(player).orElse(null);
        if (selection == null) {
            player.sendSystemMessage(Component.translatable("g3.builder.command_no_selection").withStyle(ChatFormatting.RED));
            return 0;
        }
        try { return BuilderService.request(player, selection, request.trim(), preview, null) ? 1 : 0; }
        catch (IllegalArgumentException error) { player.sendSystemMessage(Component.literal("[AI Builder] " + error.getMessage())); return 0; }
    }

    private static int undo(ServerPlayer player) {
        return action(player, "undo", "");
    }

    private static int action(ServerPlayer player, String action, String text) {
        try {
            return (switch (action) {
                case "apply" -> BuilderService.apply(player);
                case "revise" -> BuilderService.revise(player, text);
                case "discard" -> BuilderService.discard(player);
                default -> BuilderService.undo(player);
            }) ? 1 : 0;
        } catch (IllegalArgumentException error) {
            player.sendSystemMessage(Component.literal("[AI Builder] " + error.getMessage()));
            return 0;
        }
    }

    private static int identified(ServerPlayer player, String action, int id, String text) {
        try {
            return (switch (action) {
                case "apply" -> BuilderService.apply(player, id);
                case "cancel" -> BuilderService.cancel(player, id);
                case "revise" -> BuilderService.revise(player, id, text);
                default -> BuilderService.undo(player, id);
            }) ? 1 : 0;
        } catch (RuntimeException error) { player.sendSystemMessage(Component.literal("[AI Builder] " + error.getMessage())); return 0; }
    }

    private static int status(ServerPlayer player) {
        player.sendSystemMessage(Component.literal("[AI Builder] " + BuilderService.status(player)));
        return 1;
    }
}
