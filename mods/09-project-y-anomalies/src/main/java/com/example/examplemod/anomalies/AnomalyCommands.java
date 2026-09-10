package com.example.examplemod.anomalies;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.region.ZoneRegion;
import com.example.examplemod.region.ZoneRegionStore;
import com.example.examplemod.region.ZoneRegionSync;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Commands for inspecting anomaly fields and quickly spawning one near the player.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class AnomalyCommands {
    private static final List<String> TYPE_IDS = Arrays.stream(AnomalyType.values())
            .map(AnomalyType::id)
            .toList();
    private static final SuggestionProvider<CommandSourceStack> TYPE_SUGGESTIONS =
            (context, builder) -> SharedSuggestionProvider.suggest(TYPE_IDS, builder);

    private AnomalyCommands() {
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("projecty")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("anomaly")
                        .then(Commands.literal("list").executes(AnomalyCommands::list))
                        .then(Commands.literal("here").executes(AnomalyCommands::here))
                        .then(Commands.literal("spawn")
                                .then(Commands.argument("type", StringArgumentType.word())
                                        .suggests(TYPE_SUGGESTIONS)
                                        .executes(AnomalyCommands::spawn)))
                        .then(Commands.literal("remove").executes(AnomalyCommands::remove))));
    }

    private static int spawn(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        String typeId = StringArgumentType.getString(context, "type").toLowerCase(Locale.ROOT);
        AnomalyType type = AnomalyType.fromId(typeId);
        if (type == null) {
            context.getSource().sendFailure(Component.literal(
                    "Неизвестный тип аномалии '" + typeId + "'. Доступно: " + String.join(", ", TYPE_IDS)));
            return 0;
        }

        BlockPos center = player.blockPosition().relative(player.getDirection(), 3);
        String id = "anomaly_" + type.id() + "_" + UUID.randomUUID().toString().substring(0, 8);
        String dimensionId = player.serverLevel().dimension().location().toString();
        ZoneRegion region = new ZoneRegion(id, "anomaly_" + type.id(), dimensionId,
                center.offset(-1, 0, -1), center.offset(1, 1, 1));
        ZoneRegionStore.get(player.serverLevel()).put(region);
        ZoneRegionSync.broadcast(player.getServer());
        context.getSource().sendSuccess(() -> Component.literal(
                "[Project Y] Аномалия " + type.title() + " создана рядом с вами: " + id)
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int remove(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        AnomalyInstance nearest = collect(context.getSource()).stream()
                .filter(instance -> instance.center().distanceToSqr(player.position()) <= 64.0D)
                .min(Comparator.comparingDouble(instance ->
                        instance.center().distanceToSqr(player.position())))
                .orElse(null);
        if (nearest == null) {
            context.getSource().sendFailure(Component.literal(
                    "Поблизости нет аномалии для удаления."));
            return 0;
        }

        ZoneRegionStore.get(player.serverLevel()).remove(nearest.region().id());
        ZoneRegionSync.broadcast(player.getServer());
        context.getSource().sendSuccess(() -> Component.literal(
                "[Project Y] Аномалия " + nearest.type().title()
                        + " удалена: " + nearest.region().id())
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> context) {
        List<AnomalyInstance> instances = collect(context.getSource());
        CommandSourceStack source = context.getSource();
        if (instances.isEmpty()) {
            source.sendSuccess(() -> Component.literal(
                    "[Project Y] Аномальных полей нет. Создайте регион типа anomaly_<тип>: "
                            + idList()), false);
            return 0;
        }
        source.sendSuccess(() -> Component.literal(
                "[Project Y] Аномальные поля (" + instances.size() + "):")
                .withStyle(ChatFormatting.YELLOW), false);
        for (AnomalyInstance instance : instances) {
            source.sendSuccess(() -> Component.literal("- " + instance.region().id()
                    + " [" + instance.region().type() + "] " + instance.type().title()
                    + ", урон " + trim(instance.type().damage())
                    + ", " + instance.dimensionId()
                    + " " + instance.region().sizeX() + "x"
                    + instance.region().sizeY() + "x" + instance.region().sizeZ()), false);
        }
        return instances.size();
    }

    private static int here(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = context.getSource().getPlayerOrException();
        List<AnomalyInstance> instances = collect(context.getSource());
        List<String> hits = new ArrayList<>();
        for (AnomalyInstance instance : instances) {
            if (instance.region().contains(instance.dimensionId(), player.blockPosition())) {
                hits.add(instance.type().title());
            }
        }
        if (hits.isEmpty()) {
            context.getSource().sendSuccess(() -> Component.literal(
                    "[Project Y] В текущей позиции аномалий нет."), false);
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.literal(
                "[Project Y] Вы внутри аномалии: " + String.join(", ", hits)), false);
        return hits.size();
    }

    private static List<AnomalyInstance> collect(CommandSourceStack source) {
        List<AnomalyInstance> instances = new ArrayList<>();
        String dimensionId = source.getLevel().dimension().location().toString();
        for (ZoneRegion region : ZoneRegionStore.get(source.getLevel()).all()) {
            AnomalyType type = AnomalyType.resolve(region.type(), region.id());
            if (type != null && region.dimensionId().equals(dimensionId)) {
                instances.add(new AnomalyInstance(region, type));
            }
        }
        return instances;
    }

    private static String idList() {
        return TYPE_IDS.stream().map(id -> "anomaly_" + id).collect(java.util.stream.Collectors.joining(", "));
    }

    private static String trim(float value) {
        return value == Math.floor(value) ? String.valueOf((int) value) : String.valueOf(value);
    }
}
