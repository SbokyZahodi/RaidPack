package com.example.examplemod.item;

import com.example.examplemod.ExampleMod;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Server-authoritative pause between completed food, drink and medical uses. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class ConsumableCooldowns {
    public static final int COOLDOWN_TICKS = 20;

    private ConsumableCooldowns() {
    }

    @SubscribeEvent
    public static void onUseFinished(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        // Forge keeps the pre-use stack here, even when the last item was
        // consumed or a drink was replaced with its empty container.
        ItemStack stack = event.getItem();
        Item item = stack.getItem();
        if (item instanceof CooldownConsumable || stack.isEdible()
                || stack.getUseAnimation() == UseAnim.DRINK) {
            // Vanilla blocks both hands and other stacks of this item type
            // and synchronizes the cooldown to the client. Keep any cooldown
            // that the item itself has already started.
            if (!player.getCooldowns().isOnCooldown(item)) {
                player.getCooldowns().addCooldown(item, COOLDOWN_TICKS);
            }
        }
    }
}
