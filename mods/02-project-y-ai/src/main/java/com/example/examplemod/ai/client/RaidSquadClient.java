package com.example.examplemod.ai.client;

import com.example.examplemod.ExampleMod;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Client-only renderer registration for AI-domain entities. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD,
        value = Dist.CLIENT)
public final class RaidSquadClient {
    private RaidSquadClient() {
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ExampleMod.LOOT_BACKPACK.get(), LootBackpackRenderer::new);
        event.registerEntityRenderer(com.example.examplemod.ai.events.AnomalousEventContent.CARGO.get(), LootBackpackRenderer::new);
        event.registerEntityRenderer(com.example.examplemod.ai.events.AnomalousEventContent.DEVICE.get(), AnomalousDeviceRenderer::new);
        event.registerEntityRenderer(ExampleMod.TRADER.get(),
                com.example.examplemod.ai.trade.client.TraderRenderer::new);
        event.registerEntityRenderer(ExampleMod.FENCE.get(),
                com.example.examplemod.ai.trade.client.FenceRenderer::new);
        event.registerEntityRenderer(ExampleMod.INFORMANT.get(),
                com.example.examplemod.ai.trade.client.InformantRenderer::new);
    }
}
