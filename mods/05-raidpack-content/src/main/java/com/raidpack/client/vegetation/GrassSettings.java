package com.raidpack.client.vegetation;

import com.raidpack.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.client.gui.screens.OptionsScreen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class GrassSettings {
    private GrassSettings() { }
    @SubscribeEvent public static void options(ScreenEvent.Init.Post event) {
        if (event.getScreen() instanceof OptionsScreen screen) {
            event.addListener(new GrassSettingsScreen.ModernButton(screen.width - 86, 6, 76, Component.translatable("g6.grass.title"), () ->
                    Minecraft.getInstance().setScreen(new GrassSettingsScreen(screen))));
        }
    }
    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        @SubscribeEvent public static void setup(FMLClientSetupEvent event) {
            ModLoadingContext.get().registerExtensionPoint(ConfigScreenHandler.ConfigScreenFactory.class,
                    () -> new ConfigScreenHandler.ConfigScreenFactory((mc, parent) -> new GrassSettingsScreen(parent)));
        }
    }
}
