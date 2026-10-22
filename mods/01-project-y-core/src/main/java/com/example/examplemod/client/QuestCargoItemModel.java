package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.pda.ProjectYQuestDirector;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/** Selects the cargo icon from the existing quest tag, including saved cargo. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class QuestCargoItemModel {
    private QuestCargoItemModel() {
    }

    @SubscribeEvent
    public static void registerModelProperty(FMLClientSetupEvent event) {
        event.enqueueWork(() -> ItemProperties.register(Items.PAPER,
                new ResourceLocation(ExampleMod.MODID, "quest_cargo"),
                (stack, level, entity, seed) -> ProjectYQuestDirector.isStashCargo(stack) ? 1.0F : 0.0F));
    }
}
