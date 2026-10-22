package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.region.ZoneMarker;
import com.example.examplemod.region.ZonePoint;
import com.example.examplemod.region.ZoneRegion;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/** Client entry point kept separate from the common/server region code. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ZoneEditorClient {
    private static final KeyMapping OPEN_EDITOR = new KeyMapping(
            "key.examplemod.open_zone_editor",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_O,
            "key.categories.examplemod");

    private ZoneEditorClient() {
    }

    @SubscribeEvent
    public static void registerKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(OPEN_EDITOR);
    }

    public static void open() {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.setScreen(new ZoneEditorScreen(minecraft.screen));
    }

    public static void receive(List<ZoneRegion> regions, List<ZonePoint> points, List<ZoneMarker> markers) {
        ZoneRegionClientCache.setData(regions, points, markers);
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof ZoneEditorScreen screen) {
            screen.applyServerData(regions, points, markers);
        }
    }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
    public static final class ZoneEditorEvents {
        private ZoneEditorEvents() {
        }

        @SubscribeEvent
        public static void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END || !OPEN_EDITOR.consumeClick()) {
                return;
            }

            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player != null && minecraft.screen == null) {
                minecraft.player.connection.sendCommand("projecty zones editor");
            }
        }
    }
}
