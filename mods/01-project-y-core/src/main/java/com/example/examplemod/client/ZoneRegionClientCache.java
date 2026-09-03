package com.example.examplemod.client;

import com.example.examplemod.region.ZoneMarker;
import com.example.examplemod.region.ZonePoint;
import com.example.examplemod.region.ZoneRegion;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.List;

/**
 * Client-only snapshot shared by the native editor and optional map integrations.
 * It intentionally contains no JourneyMap types, so the core client remains
 * safe to load when JourneyMap is not installed.
 */
public final class ZoneRegionClientCache {
    private static final CopyOnWriteArrayList<Runnable> LISTENERS = new CopyOnWriteArrayList<>();
    private static volatile List<ZoneRegion> regions = List.of();
    private static volatile List<ZonePoint> points = List.of();
    private static volatile List<ZoneMarker> markers = List.of();

    private ZoneRegionClientCache() {
    }

    public static List<ZoneRegion> getRegions() {
        return regions;
    }

    public static List<ZonePoint> getPoints() {
        return points;
    }

    public static List<ZoneMarker> getMarkers() {
        return markers;
    }

    public static void setRegions(List<ZoneRegion> value) {
        setData(value, points, markers);
    }

    public static void setData(List<ZoneRegion> newRegions, List<ZonePoint> newPoints,
                               List<ZoneMarker> newMarkers) {
        regions = List.copyOf(newRegions);
        points = List.copyOf(newPoints);
        markers = List.copyOf(newMarkers);
        for (Runnable listener : LISTENERS) {
            listener.run();
        }
    }

    public static void addListener(Runnable listener) {
        LISTENERS.addIfAbsent(listener);
    }
}
