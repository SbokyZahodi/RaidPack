package com.raidpack.ai.corpse.client;

import com.raidpack.ExampleMod;
import com.raidpack.ai.corpse.CorpseContent;
import com.raidpack.ai.mutant.client.MutantCorpseRenderer;
import com.raidpack.ai.mutant.client.MutantTextureFilter;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Client-only renderer registration for Project Y physical corpses. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD,
        value = Dist.CLIENT)
public final class CorpseClient {
    private CorpseClient() {
    }

    @SubscribeEvent
    public static void reload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> {
            CorpseBloodTextures.invalidateAll();
            MutantTextureFilter.invalidateAll();
        });
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(CorpseContent.MUTANT_CORPSE.get(), MutantCorpseRenderer::new);
        event.registerEntityRenderer(CorpseContent.NPC_CORPSE.get(), NpcCorpseRenderer::new);
    }
}
