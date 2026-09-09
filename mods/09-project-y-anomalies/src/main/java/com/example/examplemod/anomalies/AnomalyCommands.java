package com.example.examplemod.anomalies;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.region.ZoneRegion;
import com.example.examplemod.region.ZoneRegionStore;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * Inspection commands for anomaly fields. Authoring stays with the regular
 * region tooling: create a region of type {@code anomaly_<id>} (for example
 * {@code anomaly_electra}) with the wand or the zone editor.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class AnomalyCommands {

    private AnomalyCommands() {
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("projecty")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("anomaly")
                        .then(Commands.literal("list").executes(AnomalyCommands::list))
                        .then(Commands.literal("here").executes(AnomalyCommands::here))));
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
        List<String> ids = new ArrayList<>();
        for (AnomalyType type : AnomalyType.values()) {
            ids.add("anomaly_" + type.id());
        }
        return String.join(", ", ids);
    }

    private static String trim(float value) {
        return value == Math.floor(value) ? String.valueOf((int) value) : String.valueOf(value);
    }
}
