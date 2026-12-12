package com.raidpack.client;

import com.raidpack.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Hides the first-person hands on the death screen.
 *
 * <p>{@link RenderHandEvent} keeps firing while the local player is dead, so
 * both the vanilla hand renderer and modded first-person animators (medical,
 * backpack, etc.) still draw a hand over the death screen. Cancelling the
 * event here at {@link EventPriority#HIGHEST} removes the hand and also stops
 * lower-priority animator handlers from running for a dead player. Vanilla
 * hand rendering is skipped by the cancelled event itself.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class DeathHandGuardClient {
    private DeathHandGuardClient() {
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderHand(RenderHandEvent event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        if (PlayerDeathClient.isDying()) {
            PlayerDeathClient.renderFirstPersonHands(event, player);
            return;
        }
        if (player.isDeadOrDying()) {
            event.setCanceled(true);
        }
    }
}
