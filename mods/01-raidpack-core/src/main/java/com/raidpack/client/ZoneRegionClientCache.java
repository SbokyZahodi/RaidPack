package com.raidpack.client;

import com.raidpack.region.ZoneMarker;
import com.raidpack.region.ZonePoint;
import com.raidpack.region.ZoneRegion;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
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
    private static volatile List<ZoneRegion> safeZones = List.of();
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

    public static boolean hasRegions() {
        return !regions.isEmpty();
    }

    public static boolean isInSafeZone(String dimensionId, BlockPos position) {
        if (dimensionId == null || position == null) {
            return false;
        }
        for (ZoneRegion region : safeZones) {
            if (region.contains(dimensionId, position)) {
                return true;
            }
        }
        return false;
    }

    public static void setData(List<ZoneRegion> newRegions, List<ZonePoint> newPoints,
                               List<ZoneMarker> newMarkers) {
        regions = List.copyOf(newRegions);
        List<ZoneRegion> safe = new ArrayList<>();
        for (ZoneRegion region : regions) {
            if ("safe".equals(region.type())) {
                safe.add(region);
            }
        }
        safeZones = safe.isEmpty() ? List.of() : List.copyOf(safe);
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
