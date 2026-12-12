package com.raidpack.blowout;

import com.raidpack.Config;
import com.raidpack.ExampleMod;
import com.raidpack.blowout.BlowoutPhase;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Operator control over the global blowout event. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class BlowoutCommands {
    private BlowoutCommands() {
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("raidpack")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("blowout")
                        .then(Commands.literal("status").executes(BlowoutCommands::status))
                        .then(Commands.literal("start").executes(BlowoutCommands::start)
                                .then(Commands.argument("warningSec", IntegerArgumentType.integer(5, 600))
                                        .then(Commands.argument("strikeSec", IntegerArgumentType.integer(5, 600))
                                                .executes(BlowoutCommands::startTimed))))
                        .then(Commands.literal("stop").executes(BlowoutCommands::stop))
                        .then(Commands.literal("shelter").executes(BlowoutCommands::shelter))));
    }

    private static int status(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        BlowoutDirector.Status status = BlowoutDirector.status(source.getServer());
        BlowoutPhase phase = BlowoutPhase.fromId(status.phaseId());
        Component text = phase.active()
                ? Component.translatable("g6.blowout.active", status.phaseId(), status.secondsLeft())
                : Component.translatable("g6.blowout.none", status.nextInSeconds());
        if (status.fertileSecondsLeft() > 0L) {
            text = text.copy().append(Component.translatable("g6.blowout.fertile",
                    status.fertileSecondsLeft(), status.artefactsSpawned(), status.artefactsCap()));
        } else if (status.artefactsSpawned() > 0) {
            text = text.copy().append(Component.translatable("g6.blowout.artefacts",
                    status.artefactsSpawned(), status.artefactsCap()));
        }
        final Component finalText = text;
        source.sendSuccess(() -> finalText.copy().withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    private static int start(CommandContext<CommandSourceStack> context) {
        return startWith(context, Config.blowoutWarningSec, Config.blowoutStrikeSec);
    }

    private static int startTimed(CommandContext<CommandSourceStack> context) {
        int warning = IntegerArgumentType.getInteger(context, "warningSec");
        int strike = IntegerArgumentType.getInteger(context, "strikeSec");
        return startWith(context, warning, strike);
    }

    private static int startWith(CommandContext<CommandSourceStack> context, int warningSec, int strikeSec) {
        CommandSourceStack source = context.getSource();
        int effectiveWarningSec = Math.min(warningSec, BlowoutBalance.MAX_WARNING_SECONDS);
        Component error = BlowoutDirector.startNow(source.getServer(),
                (long) effectiveWarningSec * 20L, (long) strikeSec * 20L);
        if (!error.getString().isEmpty()) {
            source.sendFailure(Component.translatable("g6.blowout.error_prefix", error));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("g6.blowout.started",
                effectiveWarningSec, strikeSec).withStyle(ChatFormatting.RED), false);
        return 1;
    }

    private static int stop(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        Component error = BlowoutDirector.stopNow(source.getServer());
        if (!error.getString().isEmpty()) {
            source.sendFailure(Component.translatable("g6.blowout.error_prefix", error));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("g6.blowout.stopped")
                .withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static int shelter(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        boolean sheltered = BlowoutShelter.isSheltered(player.serverLevel(), player.blockPosition());
        Component text = sheltered
                ? Component.translatable("g6.blowout.sheltered")
                : Component.translatable("g6.blowout.exposed");
        source.sendSuccess(() -> text.copy()
                .withStyle(sheltered ? ChatFormatting.GREEN : ChatFormatting.RED), false);
        return sheltered ? 1 : 0;
    }
}
