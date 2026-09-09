package com.example.examplemod.inventory;

import com.example.examplemod.ExampleMod;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Operator commands for the rouble balance.
 * Core owns the currency primitive, so the debug/admin command lives here.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class MoneyCommands {
    private MoneyCommands() {
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("projecty")
                .then(Commands.literal("money")
                        .then(Commands.literal("balance")
                                .executes(MoneyCommands::balanceSelf)
                                .then(Commands.argument("target", EntityArgument.player())
                                        .requires(source -> source.hasPermission(2))
                                        .executes(MoneyCommands::balanceOther)))
                        .then(Commands.literal("give")
                                .requires(source -> source.hasPermission(2))
                                .then(Commands.argument("amount", IntegerArgumentType.integer(1))
                                        .executes(MoneyCommands::giveSelf)
                                        .then(Commands.argument("target", EntityArgument.player())
                                                .executes(MoneyCommands::giveOther))))
                        .then(Commands.literal("take")
                                .requires(source -> source.hasPermission(2))
                                .then(Commands.argument("amount", IntegerArgumentType.integer(1))
                                        .executes(MoneyCommands::takeSelf)
                                        .then(Commands.argument("target", EntityArgument.player())
                                                .executes(MoneyCommands::takeOther))))
                        .then(Commands.literal("set")
                                .requires(source -> source.hasPermission(2))
                                .then(Commands.argument("amount", IntegerArgumentType.integer(0))
                                        .executes(MoneyCommands::setSelf)
                                        .then(Commands.argument("target", EntityArgument.player())
                                                .executes(MoneyCommands::setOther))))));
    }

    private static int balanceSelf(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        return reportBalance(context, player);
    }

    private static int balanceOther(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer target = EntityArgument.getPlayer(context, "target");
        return reportBalance(context, target);
    }

    private static int reportBalance(CommandContext<CommandSourceStack> context, ServerPlayer target) {
        int balance = ProjectYCurrency.getRoubles(target);
        context.getSource().sendSuccess(() -> Component.literal(
                        "[Project Y] Баланс " + target.getGameProfile().getName() + ": " + balance + " ₽.")
                .withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    private static int giveSelf(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        return give(context, player);
    }

    private static int giveOther(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer target = EntityArgument.getPlayer(context, "target");
        return give(context, target);
    }

    private static int give(CommandContext<CommandSourceStack> context, ServerPlayer target) {
        int amount = IntegerArgumentType.getInteger(context, "amount");
        int result = ProjectYCurrency.addRoubles(target, amount);
        context.getSource().sendSuccess(() -> Component.literal(
                        "[Project Y] Выдано " + amount + " ₽ игроку "
                                + target.getGameProfile().getName() + ". Баланс: " + result + " ₽.")
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int takeSelf(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        return take(context, player);
    }

    private static int takeOther(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer target = EntityArgument.getPlayer(context, "target");
        return take(context, target);
    }

    private static int take(CommandContext<CommandSourceStack> context, ServerPlayer target) {
        int amount = IntegerArgumentType.getInteger(context, "amount");
        int result = ProjectYCurrency.addRoubles(target, -amount);
        context.getSource().sendSuccess(() -> Component.literal(
                        "[Project Y] Снято " + amount + " ₽ у игрока "
                                + target.getGameProfile().getName() + ". Баланс: " + result + " ₽.")
                .withStyle(ChatFormatting.YELLOW), true);
        return 1;
    }

    private static int setSelf(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        return set(context, player);
    }

    private static int setOther(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer target = EntityArgument.getPlayer(context, "target");
        return set(context, target);
    }

    private static int set(CommandContext<CommandSourceStack> context, ServerPlayer target) {
        int amount = IntegerArgumentType.getInteger(context, "amount");
        int result = ProjectYCurrency.setRoubles(target, amount);
        context.getSource().sendSuccess(() -> Component.literal(
                        "[Project Y] Баланс игрока " + target.getGameProfile().getName()
                                + " установлен: " + result + " ₽.")
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }
}
