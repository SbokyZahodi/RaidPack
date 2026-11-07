package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.SyncMapMarkersPacket;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Client cache for temporary server world markers; no gameplay state is owned here. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class MapMarkerClient {
    private static final List<Runnable> listeners = new ArrayList<>();
    private static final Map<String, Feed> feeds = new LinkedHashMap<>();

    private record Feed(String dimension, List<SyncMapMarkersPacket.Marker> markers) {
    }

    private MapMarkerClient() {
    }

    /** Replaces one producer's feed; an empty list removes just that producer. */
    public static void accept(String source, String nextDimension,
                              List<SyncMapMarkersPacket.Marker> nextMarkers) {
        if (source == null || source.isBlank()) {
            return;
        }
        if (nextMarkers == null || nextMarkers.isEmpty()) {
            feeds.remove(source);
        } else {
            feeds.put(source, new Feed(nextDimension == null ? "" : nextDimension, List.copyOf(nextMarkers)));
        }
        notifyListeners();
    }

    /** Markers of every feed that belongs to the requested dimension. */
    public static List<SyncMapMarkersPacket.Marker> markers(String dimensionId) {
        if (dimensionId == null || dimensionId.isBlank()) {
            return List.of();
        }
        List<SyncMapMarkersPacket.Marker> merged = new ArrayList<>();
        for (Feed feed : feeds.values()) {
            if (feed.dimension().equals(dimensionId)) {
                merged.addAll(feed.markers());
            }
        }
        return List.copyOf(merged);
    }

    public static void clear() {
        if (feeds.isEmpty()) {
            return;
        }
        feeds.clear();
        notifyListeners();
    }

    public static void addListener(Runnable listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    private static void notifyListeners() {
        for (Runnable listener : List.copyOf(listeners)) {
            listener.run();
        }
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
    }
}
