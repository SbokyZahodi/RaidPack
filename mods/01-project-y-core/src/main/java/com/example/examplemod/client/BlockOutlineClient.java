package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHighlightEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Removes the vanilla block selection outline.
 *
 * <p>Vanilla draws a black wireframe box around the block in the crosshair
 * target every frame. Project Y draws its own reticle and world markers, so
 * the stock box only adds visual noise: it fights the extraction HUD, shows
 * through the first-person weapon and betrays the exact face the player aims
 * at. Cancelling {@link RenderHighlightEvent.Block} keeps the world clean while
 * leaving every other highlight untouched: entity highlights (a separate
 * event), the block-breaking overlay, custom markers and the hideout
 * reservation cubes all keep rendering as before.
 * </p>
 */
@Mod.EventBusSubscriber(
        modid = ExampleMod.MODID,
        bus = Mod.EventBusSubscriber.Bus.FORGE,
        value = Dist.CLIENT)
public final class BlockOutlineClient {
    private BlockOutlineClient() {
    }

    @SubscribeEvent
    public static void onRenderBlockHighlight(RenderHighlightEvent.Block event) {
        event.setCanceled(true);
    }
}
