package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.SyncMapMarkersPacket;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/** Client cache for temporary server world markers; no gameplay state is owned here. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class MapMarkerClient {
    private static final List<Runnable> listeners = new ArrayList<>();
    private static String dimension = "";
    private static List<SyncMapMarkersPacket.Marker> markers = List.of();

    private MapMarkerClient() {
    }

    public static void accept(String nextDimension, List<SyncMapMarkersPacket.Marker> nextMarkers) {
        dimension = nextDimension == null ? "" : nextDimension;
        markers = List.copyOf(nextMarkers == null ? List.of() : nextMarkers);
        for (Runnable listener : List.copyOf(listeners)) {
            listener.run();
        }
    }

    public static String dimension() {
        return dimension;
    }

    public static List<SyncMapMarkersPacket.Marker> markers() {
        return markers;
    }

    public static void clear() {
        if (markers.isEmpty() && dimension.isEmpty()) {
            return;
        }
        dimension = "";
        markers = List.of();
        for (Runnable listener : List.copyOf(listeners)) {
            listener.run();
        }
    }

    public static void addListener(Runnable listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
    }
}
