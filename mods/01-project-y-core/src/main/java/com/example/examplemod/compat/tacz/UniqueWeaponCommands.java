package com.example.examplemod.compat.tacz;

import com.example.examplemod.ExampleMod;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Operator-only direct access to unique reward blueprints. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class UniqueWeaponCommands {
    private UniqueWeaponCommands() { }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("projecty")
                .then(Commands.literal("uniqueweapon").requires(source -> source.hasPermission(2))
                        .then(Commands.literal("list").executes(context -> {
                            for (var b : UniqueWeapons.all()) {
                                context.getSource().sendSuccess(() -> Component.literal(b.id() + " — " + b.name()
                                        + " · ").append(Component.translatable(b.rank().titleKey())), false);
                            }
                            return UniqueWeapons.all().size();
                        }))
                        .then(Commands.literal("give")
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                UniqueWeapons.all().stream().map(UniqueWeapons.Blueprint::id), builder))
                                        .executes(context -> give(context, context.getSource().getPlayerOrException()))
                                        .then(Commands.argument("target", EntityArgument.player())
                                                .executes(context -> give(context, EntityArgument.getPlayer(context, "target"))))))));
    }

    private static int give(CommandContext<CommandSourceStack> context, ServerPlayer target)
            throws CommandSyntaxException {
        String id = StringArgumentType.getString(context, "id");
        ItemStack stack = UniqueWeapons.create(id);
        if (stack.isEmpty()) {
            context.getSource().sendFailure(Component.literal("Не удалось создать «" + id
                    + "»: неизвестный вариант или недоступна полная комплектация. Подробности в журнале."));
            return 0;
        }
        Component name = stack.getHoverName().copy();
        if (!target.getInventory().add(stack)) target.drop(stack, false);
        target.inventoryMenu.broadcastChanges();
        context.getSource().sendSuccess(() -> Component.literal("Выдано: ").append(name)
                .append(" → ").append(target.getDisplayName()), true);
        return 1;
    }
}
