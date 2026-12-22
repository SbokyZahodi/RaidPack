package com.raidpack.client;

import com.raidpack.ExampleMod;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Hides idle empty first-person hands so a bare arm does not remain on screen
 * when no item is held.
 *
 * <p>Runs at {@link EventPriority#LOWEST} so dedicated bare-hand scenes
 * ({@link DeathHandGuardClient}, {@link PdaDeviceScene}, watch inspection,
 * skinning, anomaly reactions, TaCZ weapon rendering, and
 * {@code SprintFirstPersonAnimator}'s bare-hand sprint pass) claim the event
 * first at higher priority, while any remaining unclaimed empty hand is
 * suppressed before vanilla {@code ItemInHandRenderer} draws it.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class EmptyHandGuardClient {
    private EmptyHandGuardClient() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderHand(RenderHandEvent event) {
        if (event.isCanceled()) {
            return;
        }
        if (shouldHide(event.getItemStack())) {
            event.setCanceled(true);
        }
    }

    static boolean shouldHide(ItemStack stack) {
        return stack == null || stack.isEmpty();
    }
}
