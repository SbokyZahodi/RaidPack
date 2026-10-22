package com.example.examplemod.compat.journeymap;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.client.PdaTaskMap;
import com.example.examplemod.client.PdaClient;
import com.example.examplemod.client.ProjectYPdaScreen;
import com.example.examplemod.network.SyncPdaRatingPacket.PointView;
import com.mojang.blaze3d.platform.NativeImage;
import journeymap.api.v2.client.IClientAPI;
import journeymap.api.v2.common.Context;
import journeymap.client.ui.UIManager;
import journeymap.client.ui.fullscreen.Fullscreen;
import journeymap.client.event.handlers.KeybindingHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.eventbus.api.EventPriority;

import java.util.function.Consumer;

/** Uses saved JourneyMap terrain only; opening the inspector never explores or modifies the world. */
final class PdaJourneyMap implements PdaTaskMap.Provider {
    private final IClientAPI api;

    PdaJourneyMap(IClientAPI api) { this.api = api; }

    @Override
    public PdaTaskMap.Terrain createTerrain() {
        return new PdaJourneyMapTerrain();
    }

    static void initializeInput() {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, PdaJourneyMap::onPdaKey);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, PdaJourneyMap::onPdaMouse);
    }

    private static boolean pdaOwnsShortcut() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && (mc.screen == null || mc.screen instanceof ProjectYPdaScreen);
    }

    /** Drain shared JourneyMap clicks even while the held weapon is still being lowered. */
    private static void onPdaKey(InputEvent.Key event) {
        if (!pdaOwnsShortcut() || !PdaClient.matchesOpenKey(event.getKey(), event.getScanCode())) return;
        for (var wrapper : KeybindingHandler.getInstance().getKeyBindings().values()) {
            var binding = wrapper.getKeyBinding();
            if (binding != null && binding.matches(event.getKey(), event.getScanCode())) {
                while (binding.consumeClick()) { }
            }
        }
    }

    private static void onPdaMouse(InputEvent.MouseButton.Post event) {
        if (!pdaOwnsShortcut() || !PdaClient.matchesOpenMouse(event.getButton())) return;
        for (var wrapper : KeybindingHandler.getInstance().getKeyBindings().values()) {
            var binding = wrapper.getKeyBinding();
            if (binding != null && binding.matchesMouse(event.getButton())) {
                while (binding.consumeClick()) { }
            }
        }
    }

    @Override
    public void request(ResourceKey<Level> dimension, PdaTaskMap.Bounds bounds, Consumer<NativeImage> callback) {
        api.requestMapTile(ExampleMod.MODID, dimension, Context.MapType.Day,
                new ChunkPos(bounds.minChunkX(), bounds.minChunkZ()),
                new ChunkPos(bounds.maxChunkX(), bounds.maxChunkZ()), null, 0, false, callback);
    }

    @Override
    public boolean open(ResourceKey<Level> dimension, PointView point) {
        var map = UIManager.INSTANCE.open(Fullscreen.class, Minecraft.getInstance().screen);
        if (map == null) return false;
        map.updateMapType(Context.MapType.Day, null, dimension);
        map.setFollow(false);
        map.centerOn(point.x(), point.z());
        return true;
    }
}
