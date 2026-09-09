package com.example.examplemod.ai.corpse.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.corpse.client.NpcCorpseRenderer;
import com.example.examplemod.ai.mutant.client.MutantCorpseRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Advances corpse ragdoll physics once per client tick. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE,
        value = Dist.CLIENT)
public final class CorpseClientTick {
    private CorpseClientTick() {
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null || minecraft.isPaused()) {
            return;
        }
        MutantCorpseRenderer.tickRigs(level);
        NpcCorpseRenderer.tickRigs(level);
    }
}
