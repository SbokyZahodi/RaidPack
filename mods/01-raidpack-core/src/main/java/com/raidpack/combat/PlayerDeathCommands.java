package com.raidpack.combat;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.raidpack.ExampleMod;
import com.raidpack.combat.PlayerDeathEvents.Classification;
import com.raidpack.combat.PlayerDeathRadio.RadioCause;
import com.raidpack.combat.PlayerDeathScenario.ImpactStyle;
import com.raidpack.combat.PlayerDeathScenario.Kind;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Operator command to trigger a real player death with a chosen animation scenario
 * (and matching post-respawn radio report):
 * /raidpack death <contamination|headshot|torso|mutant> [target]
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class PlayerDeathCommands {
    private PlayerDeathCommands() {
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("raidpack")
                .then(Commands.literal("death")
                        .requires(source -> source.hasPermission(2))
                        .then(variant("contamination", new Classification(Kind.CONTAMINATION, ImpactStyle.NONE, RadioCause.INFECTION_BIO)))
                        .then(variant("headshot", new Classification(Kind.HEADSHOT, ImpactStyle.BULLET, RadioCause.HEADSHOT)))
                        .then(variant("torso", new Classification(Kind.TORSO, ImpactStyle.BULLET, RadioCause.GUNFIRE)))
                        .then(variant("mutant", new Classification(Kind.TORSO, ImpactStyle.MUTANT, RadioCause.MUTANT_GENERIC)))));
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> variant(
            String name, Classification classification) {
        return Commands.literal(name)
                .executes(ctx -> trigger(ctx, ctx.getSource().getPlayerOrException(), classification))
                .then(Commands.argument("target", EntityArgument.player())
                        .executes(ctx -> trigger(ctx, EntityArgument.getPlayer(ctx, "target"), classification)));
    }

    private static int trigger(CommandContext<CommandSourceStack> context, ServerPlayer target,
                               Classification classification) throws CommandSyntaxException {
        PlayerDeathEvents.triggerForcedDeath(target, classification);
        return 1;
    }
}
