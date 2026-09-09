package com.example.examplemod.ai.trade;

import com.example.examplemod.ExampleMod;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** MOD-bus setup for AI-domain entities that need attribute suppliers. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class TraderEntitySetup {
    private TraderEntitySetup() {
    }

    @SubscribeEvent
    public static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(ExampleMod.TRADER.get(), TraderEntity.createAttributes().build());
        event.put(ExampleMod.FENCE.get(),
                com.example.examplemod.ai.trade.FenceEntity.createAttributes().build());
        event.put(ExampleMod.INFORMANT.get(), InformantEntity.createAttributes().build());
    }
}
