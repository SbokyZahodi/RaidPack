package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.util.Locale;

/** Client keybinding and entry point for the quick-slots radial menu. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class QuickRadialClient {
    public static final KeyMapping RADIAL_KEY = new KeyMapping(
            "key.examplemod.quick_radial",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_C,
            "key.categories.examplemod");

    private QuickRadialClient() {
    }

    @SubscribeEvent
    public static void registerKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(RADIAL_KEY);
    }

    public static boolean matchesKey(int keyCode, int scanCode) {
        return RADIAL_KEY.isActiveAndMatches(InputConstants.getKey(keyCode, scanCode));
    }

    public static String keyLabel() {
        String label = RADIAL_KEY.getTranslatedKeyMessage().getString();
        return label == null || label.isBlank() ? "C" : label.toUpperCase(Locale.ROOT);
    }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
    public static final class QuickRadialEvents {
        private QuickRadialEvents() {
        }

        @SubscribeEvent
        public static void onQuickRadialKeyInput(InputEvent.Key event) {
            if (event.getAction() != GLFW.GLFW_PRESS) {
                return;
            }
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null || minecraft.screen != null
                    || !minecraft.player.isAlive() || minecraft.player.isSpectator()) {
                return;
            }
            if (matchesKey(event.getKey(), event.getScanCode())) {
                while (RADIAL_KEY.consumeClick()) {
                }
                open(minecraft, event.getKey());
            }
        }

        @SubscribeEvent
        public static void onQuickRadialClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) {
                return;
            }
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null || minecraft.screen != null
                    || !minecraft.player.isAlive() || minecraft.player.isSpectator()) {
                while (RADIAL_KEY.consumeClick()) {
                }
                return;
            }
            if (RADIAL_KEY.consumeClick()) {
                while (RADIAL_KEY.consumeClick()) {
                }
                open(minecraft, -1);
            }
        }

        private static void open(Minecraft minecraft, int triggerKeyCode) {
            minecraft.setScreen(new QuickRadialScreen(triggerKeyCode));
        }
    }
}
