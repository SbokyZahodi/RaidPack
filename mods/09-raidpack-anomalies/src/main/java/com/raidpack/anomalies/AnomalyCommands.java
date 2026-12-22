package com.raidpack.anomalies;

import com.raidpack.ExampleMod;
import com.raidpack.region.ZoneRegion;
import com.raidpack.region.ZoneRegionStore;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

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
    private static final List<String> PREDATOR_IDS = Arrays.stream(
            com.raidpack.anomalies.roaming.RoamingAnomalyType.values())
            .map(com.raidpack.anomalies.roaming.RoamingAnomalyType::id)
            .toList();
    private static final SuggestionProvider<CommandSourceStack> PREDATOR_SUGGESTIONS =
            (context, builder) -> SharedSuggestionProvider.suggest(PREDATOR_IDS, builder);

    private AnomalyCommands() {
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("raidpack")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("anomaly")
                        .then(Commands.literal("list").executes(AnomalyCommands::list))
                        .then(Commands.literal("here").executes(AnomalyCommands::here))
                        .then(Commands.literal("phase").executes(AnomalyCommands::phase))
                        .then(Commands.literal("wand").executes(AnomalyCommands::wand))
                        .then(Commands.literal("lights")
                                .then(Commands.literal("scan")
                                        .executes(context -> scanLights(context, 16))
                                        .then(Commands.argument("radius", IntegerArgumentType.integer(1, 32))
                                                .executes(context -> scanLights(context,
                                                        IntegerArgumentType.getInteger(context, "radius")))))
                                .then(Commands.literal("remove")
                                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                .executes(AnomalyCommands::removeLegacyLight))))
                        .then(Commands.literal("set")
                                .then(Commands.argument("type", StringArgumentType.word())
                                        .suggests(TYPE_SUGGESTIONS)
                                        .executes(AnomalyCommands::setWandType)))
                        .then(Commands.literal("spawn")
                                .then(Commands.argument("type", StringArgumentType.word())
                                        .suggests(TYPE_SUGGESTIONS)
                                        .executes(AnomalyCommands::spawn)))
                        .then(Commands.literal("react")
                                .then(Commands.argument("type", StringArgumentType.word())
                                        .suggests(TYPE_SUGGESTIONS)
                                        .executes(AnomalyCommands::react)))
                        .then(Commands.literal("predator")
                                .then(Commands.literal("spawn")
                                        .then(Commands.argument("type", StringArgumentType.word())
                                                .suggests(PREDATOR_SUGGESTIONS)
                                                .executes(AnomalyCommands::spawnPredator)))
                                .then(Commands.literal("list").executes(AnomalyCommands::listPredators))
                                .then(Commands.literal("remove").executes(AnomalyCommands::removePredator))
                                .then(Commands.literal("clear").executes(AnomalyCommands::clearPredators))
                                .then(Commands.literal("status").executes(AnomalyCommands::statusPredator)))
                        .then(Commands.literal("remove").executes(AnomalyCommands::remove))));
    }

    private static int scanLights(CommandContext<CommandSourceStack> context, int radius)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        var level = player.serverLevel();
        var lights = AnomalyLightStore.get(level);
        BlockPos center = player.blockPosition();
        List<String> found = new ArrayList<>();
        int count = 0;
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-radius, -radius, -radius),
                center.offset(radius, radius, radius))) {
            if (!level.isLoaded(pos) || lights.owns(pos)) {
                continue;
            }
            var state = level.getBlockState(pos);
            if (state.is(Blocks.LIGHT)) {
                count++;
                if (found.size() < 16) {
                    found.add(Component.translatable("g6.anomaly.light_entry", pos.getX(), pos.getY(), pos.getZ(),
                            state.getValue(LightBlock.LEVEL)).getString());
                }
            }
        }
        final int total = count;
        context.getSource().sendSuccess(() -> Component.translatable("g6.anomaly.lights_scan",
                total, String.join("; ", found)), false);
        return count;
    }

    private static int removeLegacyLight(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var level = context.getSource().getLevel();
        BlockPos pos = BlockPosArgument.getLoadedBlockPos(context, "pos");
        var state = level.getBlockState(pos);
        if (!state.is(Blocks.LIGHT) || AnomalyLightStore.get(level).owns(pos)) {
            context.getSource().sendFailure(Component.translatable("g6.anomaly.light_here_none"));
            return 0;
        }
        var replacement = state.getValue(LightBlock.WATERLOGGED)
                ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState();
        if (!level.setBlock(pos, replacement, 3)) {
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.translatable("g6.anomaly.light_removed",
                pos.getX(), pos.getY(), pos.getZ()), true);
        return 1;
    }

    private static int wand(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        net.minecraft.world.item.ItemStack wand =
                new net.minecraft.world.item.ItemStack(ExampleMod.ANOMALY_WAND.get());
        if (!player.getInventory().add(wand)) {
            player.drop(wand, false);
        }
        context.getSource().sendSuccess(() -> Component.translatable("g6.anomaly.wand_given")
                .withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static int react(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        String typeId = StringArgumentType.getString(context, "type").toLowerCase(Locale.ROOT);
        AnomalyType type = AnomalyType.fromId(typeId);
        if (type == null || AnomalyReactionMotion.Kind.fromAnomalyType(type) == null) {
            context.getSource().sendFailure(Component.literal(
                    "Доступные реакции: electra, lighter (zharka), kissel, carousel, trampoline"));
            return 0;
        }
        byte phase = type == AnomalyType.CAROUSEL
                ? AnomalyReactionMotion.PHASE_CAPTURE
                : AnomalyReactionMotion.PHASE_HIT;
        if (type == AnomalyType.CAROUSEL) {
            var spinSound = AnomalySounds.get("anomaly_carousel_spin");
            if (spinSound != null) {
                player.serverLevel().playSound(null, player.getX(), player.getY() + 0.8D, player.getZ(),
                        spinSound, net.minecraft.sounds.SoundSource.AMBIENT, 1.15F, 1.0F);
            }
        }
        AnomalyManager.broadcastReaction(player.serverLevel(), player, type, phase);
        context.getSource().sendSuccess(() -> Component.literal("Запущена анимация реакции: " + type.id())
                .withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static int setWandType(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        String typeId = StringArgumentType.getString(context, "type").toLowerCase(Locale.ROOT);
        AnomalyType type = AnomalyType.fromId(typeId);
        if (type == null) {
            context.getSource().sendFailure(Component.translatable("g6.anomaly.unknown_type",
                    typeId, String.join(", ", TYPE_IDS)));
            return 0;
        }
        net.minecraft.world.item.ItemStack held = player.getMainHandItem();
        if (!(held.getItem() instanceof AnomalyWandItem)) {
            held = player.getOffhandItem();
        }
        if (!(held.getItem() instanceof AnomalyWandItem)) {
            context.getSource().sendFailure(Component.translatable("g6.anomaly.hold_wand"));
            return 0;
        }
        AnomalyWandItem.setType(held, type);
        context.getSource().sendSuccess(() -> Component.translatable("g6.anomaly.wand_type_set",
                type.titleComponent()).withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static int spawn(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        String typeId = StringArgumentType.getString(context, "type").toLowerCase(Locale.ROOT);
        AnomalyType type = AnomalyType.fromId(typeId);
        if (type == null) {
            context.getSource().sendFailure(Component.translatable("g6.anomaly.unknown_type",
                    typeId, String.join(", ", TYPE_IDS)));
            return 0;
        }

        BlockPos center = player.blockPosition().relative(player.getDirection(), 3);
        ZoneRegion region = AnomalySingles.placeSingle(player.serverLevel(), center, type);
        context.getSource().sendSuccess(() -> Component.translatable("g6.anomaly.spawned",
                type.titleComponent(), region.id()).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int remove(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        AnomalyInstance nearest = AnomalySingles.removeNearest(
                player.serverLevel(), player.position(), 8.0D);
        if (nearest == null) {
            context.getSource().sendFailure(Component.translatable("g6.anomaly.none_nearby"));
            return 0;
        }

        context.getSource().sendSuccess(() -> Component.translatable("g6.anomaly.removed",
                nearest.type().titleComponent(), nearest.region().id())
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> context) {
        List<AnomalyInstance> instances = collect(context.getSource());
        CommandSourceStack source = context.getSource();
        if (instances.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("g6.anomaly.list_empty",
                    String.join(", ", TYPE_IDS)), false);
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("g6.anomaly.list_header", instances.size())
                .withStyle(ChatFormatting.YELLOW), false);
        for (AnomalyInstance instance : instances) {
            source.sendSuccess(() -> Component.translatable("g6.anomaly.list_line", instance.region().id(),
                    instance.region().type(), instance.type().titleComponent(),
                    trim(instance.type().damage()), instance.dimensionId(),
                    instance.region().sizeX(), instance.region().sizeY(), instance.region().sizeZ()), false);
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
                hits.add(instance.type().titleComponent().getString());
            }
        }
        if (hits.isEmpty()) {
            context.getSource().sendSuccess(() -> Component.translatable("g6.anomaly.here_none"), false);
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.translatable("g6.anomaly.here_inside",
                String.join(", ", hits)), false);
        return hits.size();
    }

    private static int phase(CommandContext<CommandSourceStack> context) {
        List<AnomalyInstance> instances = collect(context.getSource());
        CommandSourceStack source = context.getSource();
        String dimensionId = source.getLevel().dimension().location().toString();
        if (instances.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("g6.anomaly.phase_none"), false);
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("g6.anomaly.phase_header", instances.size())
                .withStyle(ChatFormatting.YELLOW), false);
        for (AnomalyInstance instance : instances) {
            String state = AnomalyManager.describe(dimensionId, instance.region().id());
            source.sendSuccess(() -> Component.translatable("g6.anomaly.phase_line", instance.region().id(),
                    instance.type().titleComponent(), state), false);
        }
        return instances.size();
    }

    private static List<AnomalyInstance> collect(CommandSourceStack source) {
        String dimensionId = source.getLevel().dimension().location().toString();
        List<AnomalyInstance> instances = new ArrayList<>(
                AnomalyPlacementStore.get(source.getLevel()).inDimension(dimensionId));
        for (ZoneRegion region : ZoneRegionStore.get(source.getLevel()).all()) {
            AnomalyType type = AnomalyType.resolve(region.type(), region.id());
            if (type != null && region.dimensionId().equals(dimensionId)) {
                instances.add(new AnomalyInstance(region, type));
            }
        }
        instances.addAll(AnomalyZoneSpawner.activeInstances(dimensionId));
        return instances;
    }

    private static int spawnPredator(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        String typeId = StringArgumentType.getString(context, "type").toLowerCase(Locale.ROOT);
        var type = com.raidpack.anomalies.roaming.RoamingAnomalyType.fromId(typeId);
        if (type == null) {
            context.getSource().sendFailure(Component.literal(
                    "[RaidPack] Неизвестная аномалия-хищник: " + typeId + ". Доступны: " + String.join(", ", PREDATOR_IDS)));
            return 0;
        }
        var look = player.getLookAngle();
        var horiz = new net.minecraft.world.phys.Vec3(look.x, 0.0D, look.z);
        if (horiz.lengthSqr() < 0.01D) {
            horiz = new net.minecraft.world.phys.Vec3(1.0D, 0.0D, 0.0D);
        }
        var spawnPos = player.position().add(horiz.normalize().scale(9.0D));
        var created = com.raidpack.anomalies.roaming.RoamingAnomalyManager.spawn(
                player.serverLevel(), type, spawnPos, 48.0D, "", true, Long.MAX_VALUE);
        if (created == null) {
            context.getSource().sendFailure(Component.literal("[RaidPack] Не удалось создать аномалию-хищника."));
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.literal("[RaidPack] Создана аномалия-хищник: ")
                .append(type.titleComponent())
                .append(" (#" + created.id() + ")")
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int listPredators(CommandContext<CommandSourceStack> context) {
        String dim = context.getSource().getLevel().dimension().location().toString();
        var list = com.raidpack.anomalies.roaming.RoamingAnomalyManager.activeInDimension(dim);
        if (list.isEmpty()) {
            context.getSource().sendSuccess(() -> Component.literal(
                    "[RaidPack] Активных бродячих аномалий нет. Типы: " + String.join(", ", PREDATOR_IDS)), false);
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.literal(
                "[RaidPack] Бродячие аномалии: " + list.size()).withStyle(ChatFormatting.YELLOW), false);
        for (var inst : list) {
            context.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                    "#%d | %s | %s | (%.1f, %.1f, %.1f) | int=%.2f sec=%.2f",
                    inst.id(), inst.type().id(), inst.phase().name(),
                    inst.pos().x, inst.pos().y, inst.pos().z,
                    inst.intensity(), inst.secondaryMetric())), false);
        }
        return list.size();
    }

    private static int removePredator(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        var removed = com.raidpack.anomalies.roaming.RoamingAnomalyManager.removeNearest(
                player.serverLevel(), player.position(), 24.0D);
        if (removed == null) {
            context.getSource().sendFailure(Component.literal("[RaidPack] Рядом (24 бл.) нет бродячих аномалий."));
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.literal("[RaidPack] Удалена аномалия: ")
                .append(removed.type().titleComponent())
                .append(" (#" + removed.id() + ")")
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int clearPredators(CommandContext<CommandSourceStack> context) {
        int count = com.raidpack.anomalies.roaming.RoamingAnomalyManager.clearDimension(
                context.getSource().getLevel(), true, null);
        context.getSource().sendSuccess(() -> Component.literal(
                "[RaidPack] Удалено бродячих аномалий: " + count).withStyle(ChatFormatting.GREEN), true);
        return count;
    }

    private static int statusPredator(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        var nearest = com.raidpack.anomalies.roaming.RoamingAnomalyManager.findNearest(
                player.serverLevel(), player.position(), 48.0D);
        if (nearest == null) {
            context.getSource().sendFailure(Component.literal("[RaidPack] В радиусе 48 бл. нет бродячих аномалий."));
            return 0;
        }
        double dist = nearest.pos().distanceTo(player.position());
        context.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "[RaidPack] #%d %s | фаза=%s (%d/%d) | dist=%.1f | int=%.2f sec=%.2f aux=%d",
                nearest.id(), nearest.type().id(), nearest.phase().name(),
                nearest.phaseTicks(), nearest.phaseDurationTicks(), dist,
                nearest.intensity(), nearest.secondaryMetric(), nearest.auxCounter()))
                .withStyle(ChatFormatting.AQUA), false);
        return 1;
    }

    private static String trim(float value) {
        return value == Math.floor(value) ? String.valueOf((int) value) : String.valueOf(value);
    }
}
