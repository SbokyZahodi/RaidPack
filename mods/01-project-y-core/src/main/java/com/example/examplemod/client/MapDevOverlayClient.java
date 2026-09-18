package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Toggles the DEV-only map overlays (squads, anomaly zones, raid boundary).
 * Key registration goes through the MOD bus, while tick handling goes
 * through the FORGE bus (TickEvent is a game-bus event).
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class MapDevOverlayClient {
    private static final KeyMapping TOGGLE_DEV_OVERLAYS = new KeyMapping(
            "key.examplemod.map_dev_overlay",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_F8,
            "key.categories.examplemod");

    private static final CopyOnWriteArrayList<Runnable> LISTENERS = new CopyOnWriteArrayList<>();

    private static boolean enabled;

    private MapDevOverlayClient() {
    }

    @Mod.EventBusSubscriber(
            modid = ExampleMod.MODID,
            bus = Mod.EventBusSubscriber.Bus.MOD,
            value = Dist.CLIENT)
    static final class ModBusHandler {
        @SubscribeEvent
        public static void registerKeyMappings(RegisterKeyMappingsEvent event) {
            event.register(TOGGLE_DEV_OVERLAYS);
        }
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        while (TOGGLE_DEV_OVERLAYS.consumeClick()) {
            enabled = !enabled;
            notifyListeners();
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player != null) {
                minecraft.player.displayClientMessage(
                        Component.translatable(enabled
                                ? "message.examplemod.map_dev_overlay.on"
                                : "message.examplemod.map_dev_overlay.off"),
                        true);
            }
        }
    }

    @SubscribeEvent
    public static void onLoggedOut(ClientPlayerNetworkEvent.LoggingOut event) {
        if (enabled) {
            enabled = false;
            notifyListeners();
        }
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static void addListener(Runnable listener) {
        LISTENERS.add(listener);
    }

    private static void notifyListeners() {
        for (Runnable listener : LISTENERS) {
            listener.run();
        }
    }
}
