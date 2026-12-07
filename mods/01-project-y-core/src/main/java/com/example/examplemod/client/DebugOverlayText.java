package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.CustomizeGuiOverlayEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Keeps continuously changing F3 values from forcing new text layouts every frame. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class DebugOverlayText {
    private static final long UPDATE_NANOS = 100_000_000L;
    private static final List<String> LEFT = new ArrayList<>();
    private static final List<String> RIGHT = new ArrayList<>();
    private static long updatedAt;

    private DebugOverlayText() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void refresh(CustomizeGuiOverlayEvent.DebugText event) {
        if (!Minecraft.getInstance().options.renderDebug) {
            LEFT.clear();
            RIGHT.clear();
            return;
        }

        var left = event.getLeft();
        var right = event.getRight();
        long now = System.nanoTime();
        if (now - updatedAt >= UPDATE_NANOS || left.size() != LEFT.size() || right.size() != RIGHT.size()) {
            LEFT.clear();
            LEFT.addAll(left);
            RIGHT.clear();
            RIGHT.addAll(right);
            updatedAt = now;
        } else {
            Collections.copy(left, LEFT);
            Collections.copy(right, RIGHT);
        }
    }
}
