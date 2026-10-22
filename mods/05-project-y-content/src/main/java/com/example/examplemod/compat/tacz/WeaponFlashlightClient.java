package com.example.examplemod.compat.tacz;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.ModNetworking;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class WeaponFlashlightClient {
    private static final KeyMapping KEY = new KeyMapping("key.examplemod.weapon_flashlight", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_N, "key.categories.examplemod.weapon_lighting");
    private WeaponFlashlightClient() {}
    @SubscribeEvent public static void register(RegisterKeyMappingsEvent event) { event.register(KEY); }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
    public static final class Input {
        @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            Minecraft minecraft = Minecraft.getInstance();
            while (KEY.consumeClick()) {
                if (minecraft.player != null && minecraft.screen == null
                        && WeaponFlashlight.hasAttachment(minecraft.player.getMainHandItem()))
                    ModNetworking.sendToServer(new ToggleWeaponFlashlightPacket());
            }
        }
    }
}
