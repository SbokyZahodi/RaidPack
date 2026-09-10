package com.example.examplemod.ai.mutant;

import com.example.examplemod.ExampleMod;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Disabled: the harvested part now spawns inside the mutant corpse container
 * ({@code CorpseSpawnEvents}) instead of scattering as a loose drop.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class MutantParts {
    private MutantParts() {
    }

    @SubscribeEvent
    public static void onDrops(LivingDropsEvent event) {
    }
}
