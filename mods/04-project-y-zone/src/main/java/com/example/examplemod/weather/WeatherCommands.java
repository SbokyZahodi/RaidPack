package com.example.examplemod.weather;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.atmosphere.ZoneWeather;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Arrays;
import java.util.Locale;

/** Operator control over the Zone atmosphere director. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class WeatherCommands {
    private WeatherCommands() {
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        String[] ids = Arrays.stream(ZoneWeather.values()).map(ZoneWeather::id).toArray(String[]::new);
        dispatcher.register(Commands.literal("projecty")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("weather")
                        .then(Commands.literal("status").executes(WeatherCommands::status))
                        .then(Commands.literal("set")
                                .then(Commands.argument("state",
                                        com.mojang.brigadier.arguments.StringArgumentType.word())
                                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                ids, builder))
                                        .executes(WeatherCommands::set)))));
    }

    private static int status(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        String text = WeatherDirector.status(source.getServer());
        source.sendSuccess(() -> Component.literal(text).withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    private static int set(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        String raw = com.mojang.brigadier.arguments.StringArgumentType.getString(context, "state");
        ZoneWeather forced = ZoneWeather.fromId(raw.toLowerCase(Locale.ROOT));
        if (!forced.id().equals(raw.toLowerCase(Locale.ROOT))) {
            source.sendFailure(Component.literal("[Project Y] Неизвестное состояние погоды: " + raw));
            return 0;
        }
        String error = WeatherDirector.setState(source.getServer(), forced);
        if (!error.isEmpty()) {
            source.sendFailure(Component.literal("[Project Y] " + error));
            return 0;
        }
        source.sendSuccess(() -> Component.literal(
                "[Project Y] Погода переведена в " + forced.id() + ".").withStyle(ChatFormatting.AQUA), false);
        return 1;
    }
}
