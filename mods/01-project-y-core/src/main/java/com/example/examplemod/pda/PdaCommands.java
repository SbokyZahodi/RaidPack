package com.example.examplemod.pda;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.ShowNotificationPacket;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Administrative inspection and test commands for the prototype PDA data. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class PdaCommands {
    private PdaCommands() {
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("projecty")
                .then(Commands.literal("pda")
                        .then(Commands.literal("reputation")
                                .requires(source -> source.hasPermission(2))
                                .executes(PdaCommands::reputation))
                        .then(Commands.literal("task")
                                .then(Commands.literal("start")
                                        .then(Commands.argument("id", StringArgumentType.word())
                                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                        ProjectYPdaCatalog.TASKS.stream()
                                                                .map(ProjectYPdaCatalog.Task::id), builder))
                                                .executes(PdaCommands::startTask)))
                                .then(Commands.literal("abandon")
                                        .executes(PdaCommands::abandonTask))
                                .then(Commands.literal("status")
                                        .executes(PdaCommands::taskStatus))
                                .then(Commands.literal("reset")
                                        .requires(source -> source.hasPermission(2))
                                        .executes(PdaCommands::resetTasks))
                                .then(Commands.literal("enable")
                                        .requires(source -> source.hasPermission(2))
                                        .executes(PdaCommands::enableTasks))
                                .then(Commands.literal("complete")
                                        .requires(source -> source.hasPermission(2))
                                        .then(Commands.argument("id", StringArgumentType.word())
                                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                        ProjectYPdaCatalog.TASKS.stream()
                                                                .map(ProjectYPdaCatalog.Task::id), builder))
                                                .executes(PdaCommands::completeTask)))))
                .then(Commands.literal("notification")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.argument("text", StringArgumentType.greedyString())
                                .executes(PdaCommands::notification))));
    }

    private static int reputation(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        context.getSource().sendSuccess(() -> Component.literal("[Project Y] Репутация PDA:")
                .withStyle(ChatFormatting.GOLD), false);
        for (int index = 0; index < ProjectYPdaCatalog.TRADERS.size(); index++) {
            String traderId = ProjectYPdaCatalog.TRADERS.get(index).id();
            int value = ProjectYReputation.get(player, index);
            context.getSource().sendSuccess(() -> Component.literal(
                    "- " + traderId + ": " + value), false);
        }
        return 1;
    }

    private static int startTask(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        String taskId = StringArgumentType.getString(context, "id");
        ProjectYQuestDirector.TaskResult result = ProjectYQuestDirector.start(player, taskId);
        if (!result.ok()) {
            context.getSource().sendFailure(Component.literal("[Project Y] " + result.message()));
            return 0;
        }
        return 1;
    }

    private static int abandonTask(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        ProjectYQuestDirector.TaskResult result = ProjectYQuestDirector.abandon(player);
        if (!result.ok()) {
            context.getSource().sendFailure(Component.literal("[Project Y] " + result.message()));
            return 0;
        }
        return 1;
    }

    private static int taskStatus(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        if (ProjectYQuestDirector.tasksDisabled(player)) {
            context.getSource().sendSuccess(() -> Component.literal(
                    "[Project Y] Задания отключены."), false);
            return 1;
        }
        var snapshots = ProjectYQuestDirector.snapshots(player);
        if (snapshots.isEmpty()) {
            context.getSource().sendSuccess(() -> Component.literal(
                    "[Project Y] Активных заданий нет."), false);
        } else {
            for (ProjectYQuestDirector.Snapshot snapshot : snapshots) {
                context.getSource().sendSuccess(() -> Component.literal(
                        "[Project Y] " + snapshot.activeTaskId() + ": "
                                + snapshot.progress() + "/" + snapshot.required()
                                + (snapshot.targetId().isBlank() ? "" : " @ " + snapshot.targetId())), false);
            }
        }
        return 1;
    }

    private static int resetTasks(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        ProjectYQuestDirector.TaskResult result = ProjectYQuestDirector.resetAndDisable(player);
        if (!result.ok()) {
            context.getSource().sendFailure(Component.literal("[Project Y] " + result.message()));
            return 0;
        }
        return 1;
    }

    private static int enableTasks(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        ProjectYQuestDirector.TaskResult result = ProjectYQuestDirector.enable(player);
        if (!result.ok()) {
            context.getSource().sendFailure(Component.literal("[Project Y] " + result.message()));
            return 0;
        }
        return 1;
    }

    private static int completeTask(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        String taskId = StringArgumentType.getString(context, "id");
        ProjectYPdaTasks.CompletionResult result = ProjectYPdaTasks.complete(player, taskId);
        if (!result.ok()) {
            context.getSource().sendFailure(Component.literal(
                    "[Project Y] " + result.message()));
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.literal(
                "[Project Y] Задание " + result.taskId() + " выполнено. "
                        + result.traderId() + ": +" + result.reputationDelta()
                        + " (итог " + result.resultingReputation() + "), деньги +"
                        + result.moneyDelta() + " ₽ (итог " + result.resultingMoney() + ").")
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int notification(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        String text = StringArgumentType.getString(context, "text").trim();
        if (text.isBlank()) {
            context.getSource().sendFailure(Component.literal(
                    "[Project Y] Текст уведомления не может быть пустым."));
            return 0;
        }

        ModNetworking.sendToPlayer(player, new ShowNotificationPacket(text));
        return 1;
    }
}
