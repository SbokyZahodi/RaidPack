package com.example.examplemod.pda;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.ProjectYNotifications;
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

import java.util.ArrayList;
import java.util.List;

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
                        .then(Commands.literal("rating")
                                .requires(source -> source.hasPermission(2))
                                .executes(PdaCommands::rating))
                        .then(Commands.literal("reputation")
                                .requires(source -> source.hasPermission(2))
                                .executes(PdaCommands::rating))
                        .then(Commands.literal("faction")
                                .executes(PdaCommands::factionList)
                                .then(Commands.literal("set")
                                        .requires(source -> source.hasPermission(2))
                                        .then(Commands.argument("faction", StringArgumentType.word())
                                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                        ProjectYPdaCatalog.FACTIONS.stream()
                                                                .map(ProjectYPdaCatalog.Faction::id), builder))
                                                .then(Commands.argument("value",
                                                                com.mojang.brigadier.arguments.IntegerArgumentType
                                                                        .integer(0, FactionReputationData.MAX_REPUTATION))
                                                        .executes(PdaCommands::factionSet))))
                                .then(Commands.literal("add")
                                        .requires(source -> source.hasPermission(2))
                                        .then(Commands.argument("faction", StringArgumentType.word())
                                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                        ProjectYPdaCatalog.FACTIONS.stream()
                                                                .map(ProjectYPdaCatalog.Faction::id), builder))
                                                .then(Commands.argument("amount",
                                                                com.mojang.brigadier.arguments.IntegerArgumentType
                                                                        .integer(-FactionReputationData.MAX_REPUTATION,
                                                                                FactionReputationData.MAX_REPUTATION))
                                                        .executes(PdaCommands::factionAdd)))))
                        .then(Commands.literal("task")
                                .then(Commands.literal("start")
                                        .then(Commands.argument("id", StringArgumentType.word())
                                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                        offerAndActiveIds(context.getSource()), builder))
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
                                                        offerAndActiveIds(context.getSource()), builder))
                                                .executes(PdaCommands::completeTask)))
                                .then(Commands.literal("board")
                                        .then(Commands.literal("list")
                                                .executes(PdaCommands::boardList))
                                        .then(Commands.literal("refresh")
                                                .requires(source -> source.hasPermission(2))
                                                .executes(PdaCommands::boardRefresh)))))
                .then(Commands.literal("notification")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.argument("text", StringArgumentType.greedyString())
                                .executes(PdaCommands::notification))));
    }

    private static int rating(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        int value = ProjectYRating.get(player);
        RatingProgression.Rank rank = RatingProgression.rankFor(value);
        context.getSource().sendSuccess(() -> Component.literal("[Project Y] Рейтинг: "
                + value + " / " + RatingProgression.MAX_RATING + " • ")
                .append(Component.translatable(rank.titleKey()))
                .append(" • ×" + rank.moneyMultiplier()), false);
        return 1;
    }

    private static int factionList(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        context.getSource().sendSuccess(() -> Component.literal(
                        "[Project Y] Репутация с группировками (максимум "
                                + FactionReputationData.MAX_REPUTATION + "):")
                .withStyle(ChatFormatting.GOLD), false);
        for (int index = 0; index < ProjectYPdaCatalog.FACTIONS.size(); index++) {
            String factionId = ProjectYPdaCatalog.factionId(index);
            int value = ProjectYFactionReputation.get(player, index);
            int finalIndex = index;
            context.getSource().sendSuccess(() -> Component.literal(
                    "- " + factionId + ": " + value + " / "
                            + FactionReputationData.MAX_REPUTATION
                            + "  (заданий в пуле: "
                            + ProjectYPdaCatalog.typesFor(finalIndex).size() + ")"), false);
        }
        return 1;
    }

    private static int factionSet(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        int index = factionIndexArgument(context);
        if (index < 0) {
            return 0;
        }
        int value = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(context, "value");
        int stored = ProjectYFactionReputation.set(player, index, value);
        ProjectYRating.sync(player);
        context.getSource().sendSuccess(() -> Component.literal(
                "[Project Y] Репутация " + ProjectYPdaCatalog.factionId(index)
                        + " = " + stored + "."), true);
        return 1;
    }

    private static int factionAdd(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        int index = factionIndexArgument(context);
        if (index < 0) {
            return 0;
        }
        int amount = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(context, "amount");
        int applied = ProjectYFactionReputation.add(player, index, amount);
        ProjectYRating.sync(player);
        context.getSource().sendSuccess(() -> Component.literal(
                "[Project Y] Репутация " + ProjectYPdaCatalog.factionId(index)
                        + ": " + (applied >= 0 ? "+" : "") + applied
                        + " (итог " + ProjectYFactionReputation.get(player, index) + ")."), true);
        return 1;
    }

    /** Resolves the faction argument or reports the failure and returns {@code -1}. */
    private static int factionIndexArgument(CommandContext<CommandSourceStack> context) {
        String factionId = StringArgumentType.getString(context, "faction");
        int index = ProjectYPdaCatalog.factionIndex(factionId);
        if (index < 0) {
            context.getSource().sendFailure(Component.literal(
                    "[Project Y] Неизвестная группировка: " + factionId));
        }
        return index;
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

    private static Iterable<String> offerAndActiveIds(CommandSourceStack source) {
        List<String> ids = new ArrayList<>(ProjectYPdaCatalog.TASKS.stream()
                .map(ProjectYPdaCatalog.Task::id).toList());
        if (source.getEntity() instanceof ServerPlayer player) {
            for (ProjectYOfferBoard.Offer offer : ProjectYOfferBoard.offers(player)) {
                ids.add(offer.id());
            }
            for (ProjectYQuestDirector.Snapshot snapshot : ProjectYQuestDirector.snapshots(player)) {
                ids.add(snapshot.activeTaskId());
            }
        }
        return ids;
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
                String faction = snapshot.factionIndex() < 0 ? "?"
                        : ProjectYPdaCatalog.factionId(snapshot.factionIndex());
                context.getSource().sendSuccess(() -> Component.literal(
                        "[Project Y] " + snapshot.activeTaskId() + " [" + snapshot.type()
                                + " от " + faction
                                + (snapshot.urgency() != null
                                && !snapshot.urgency().isBlank()
                                ? ", " + snapshot.urgency() : "") + "]: "
                                + snapshot.progress() + "/" + snapshot.required()
                                + " raids_left=" + snapshot.raidsLeft()
                                + (snapshot.targetId().isBlank() ? "" : " @ " + snapshot.targetId())), false);
            }
        }
        return boardList(context);
    }

    private static int boardList(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        var offers = ProjectYOfferBoard.offers(player);
        long left = Math.max(0L, ProjectYOfferBoard.nextRotationAt(player) - System.currentTimeMillis());
        context.getSource().sendSuccess(() -> Component.literal(
                "[Project Y] Доска офферов (" + offers.size() + "), обновление через "
                        + (left / 60_000L) + " мин " + ((left / 1_000L) % 60L) + " с:")
                .withStyle(ChatFormatting.GOLD), false);
        if (offers.isEmpty()) {
            context.getSource().sendSuccess(() -> Component.literal(
                    "[Project Y] Офферов нет — дождитесь ротации."), false);
        }
        for (ProjectYOfferBoard.Offer offer : offers) {
            String factionId = ProjectYPdaCatalog.factionId(offer.factionIndex());
            int preview = OfferEconomy.moneyFor(offer.baseMoney(),
                    ProjectYRating.get(player));
            net.minecraft.network.chat.MutableComponent line = Component.literal(
                    "- " + offer.id() + " [" + offer.type() + ", тир " + offer.tier()
                            + ", " + factionId + ", " + offer.urgencyOrRegular() + "]: +"
                            + offer.ratingReward()
                            + " реп, ~" + preview + " ₽");
            if (!offer.items().isEmpty()) {
                line.append(Component.literal(", предметы: "));
                boolean firstItem = true;
                for (QuestRewardTable.RewardItem item : offer.items()) {
                    if (!firstItem) {
                        line.append(Component.literal(", "));
                    }
                    firstItem = false;
                    line.append(QuestRewardTable.displayName(item.catalogId()));
                    if (item.count() > 1) {
                        line.append(Component.literal(" ×" + item.count()));
                    }
                }
            }
            context.getSource().sendSuccess(() -> line, false);
        }
        return 1;
    }

    private static int boardRefresh(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        ProjectYOfferBoard.forceRefresh(player);
        ProjectYRating.sync(player);
        context.getSource().sendSuccess(() -> Component.literal(
                "[Project Y] Доска офферов перетасована принудительно."), false);
        return boardList(context);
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
                        + "Рейтинг +" + result.ratingDelta()
                        + " (итог " + result.resultingRating() + "), репутация "
                        + result.factionId() + " +" + result.factionReputationDelta()
                        + ", деньги +" + result.moneyDelta()
                        + " ₽ (итог " + result.resultingMoney() + ").")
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

        ProjectYNotifications.notify(player, text);
        return 1;
    }
}
