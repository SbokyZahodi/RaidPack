package com.example.examplemod.builder;

import com.example.examplemod.ExampleMod;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class BuilderCommands {
    private BuilderCommands() {
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("ai")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("undo").executes(context -> undo(context.getSource().getPlayerOrException())))
                .then(Commands.literal("status").executes(context -> status(context.getSource().getPlayerOrException())))
                .then(Commands.argument("request", StringArgumentType.greedyString())
                        .executes(context -> build(context.getSource().getPlayerOrException(),
                                StringArgumentType.getString(context, "request")))));
    }

    private static int build(ServerPlayer player, String request) {
        if (request.isBlank()) {
            player.sendSystemMessage(Component.literal("[AI Builder] Опишите постройку после /ai."));
            return 0;
        }
        WorldEditSelectionCompat.Selection selection = WorldEditSelectionCompat.get(player).orElse(null);
        if (selection == null) {
            player.sendSystemMessage(Component.literal("[AI Builder] Не вижу выделение WorldEdit. "
                    + "Проверьте, что WorldEdit установлен и выбраны две точки.").withStyle(ChatFormatting.RED));
            return 0;
        }
        return BuilderService.request(player, selection, request.trim()) ? 1 : 0;
    }

    private static int undo(ServerPlayer player) {
        return BuilderService.undo(player) ? 1 : 0;
    }

    private static int status(ServerPlayer player) {
        player.sendSystemMessage(Component.literal("[AI Builder] " + BuilderService.status(player)));
        return 1;
    }
}
