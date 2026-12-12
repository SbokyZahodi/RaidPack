package com.raidpack.builder.client;

import com.raidpack.ExampleMod;
import com.raidpack.builder.BuilderNetwork;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.*;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
// import net.minecraftforge.fml.common.Mod; // временно отключено вместе с подписками выше
import org.lwjgl.glfw.GLFW;
import java.util.List;

// TEMPORARILY DISABLED (2026-12-09): строительный модуль отключён по просьбе пользователя.
// Раскомментировать строки ниже, вернуть импорт Mod и убрать комментарий у вложенного Events.
// @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class BuilderClient {
    private static final KeyMapping OPEN = new KeyMapping("key.raidpack.builder", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_B, "key.categories.raidpack");
    private static List<BuilderNetwork.Row> rows = List.of();
    private BuilderClient() { }
    @SubscribeEvent public static void keys(RegisterKeyMappingsEvent event) { event.register(OPEN); }
    public static void receive(List<BuilderNetwork.Row> value) { rows = List.copyOf(value); }
    static List<BuilderNetwork.Row> rows() { return rows; }
    static boolean isShortcut(int keyCode, int scanCode) { return OPEN.matches(keyCode, scanCode); }
    // @Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
    public static final class Events {
        @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null) { rows = List.of(); while (OPEN.consumeClick()) { } return; }
            while (OPEN.consumeClick()) {
                if (mc.screen instanceof BuilderScreen) mc.setScreen(null);
                else if (mc.screen == null && mc.player.hasPermissions(2)) mc.setScreen(new BuilderScreen());
            }
        }
    }
}
