package com.example.examplemod.client;

import com.example.examplemod.anomalies.AnomalyInstance;
import com.example.examplemod.anomalies.AnomalyType;
import com.example.examplemod.anomalies.AnomalyZoneSpawner;
import com.example.examplemod.region.ZoneRegion;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Client-side snapshot of anomaly fields and full zone footprints derived
 * from the shared region cache, plus transient discharge effects received
 * from the server.
 */
public final class AnomalyClientStore {

    /** A one-shot anomaly event drawn and heard on the client. */
    public record Trigger(AnomalyType type, double x, double y, double z,
                           long expireGameTime, int ttlTicks, boolean windup) {
    }

    private static volatile List<AnomalyInstance> derived = List.of();
    private static volatile List<AnomalyInstance> spawned = List.of();
    private static volatile List<AnomalyInstance> exposureZones = List.of();
    private static volatile List<AnomalyInstance> merged = List.of();
    private static final CopyOnWriteArrayList<Trigger> TRIGGERS = new CopyOnWriteArrayList<>();

    static {
        ZoneRegionClientCache.addListener(AnomalyClientStore::rebuild);
        rebuild();
    }

    private AnomalyClientStore() {
    }

    private static void rebuild() {
        List<AnomalyInstance> derivedList = new ArrayList<>();
        List<AnomalyInstance> exposureList = new ArrayList<>();
        for (ZoneRegion region : ZoneRegionClientCache.getRegions()) {
            AnomalyType type = AnomalyType.resolve(region.type(), region.id());
            if (type != null) {
                derivedList.add(new AnomalyInstance(region, type));
                continue;
            }
            type = AnomalyZoneSpawner.zoneAnomalyType(region.type());
            if (type != null) {
                exposureList.add(new AnomalyInstance(region, type));
            }
        }
        derived = List.copyOf(derivedList);
        exposureZones = List.copyOf(exposureList);
        updateMerged();
    }

    /** Replaces the snapshot of point placements and server-spawned fields. */
    public static void setSpawnedInstances(List<AnomalyInstance> value) {
        spawned = List.copyOf(value);
        updateMerged();
    }

    private static void updateMerged() {
        List<AnomalyInstance> all = new ArrayList<>(derived.size() + spawned.size());
        all.addAll(derived);
        all.addAll(spawned);
        merged = List.copyOf(all);
    }

    public static List<AnomalyInstance> getInstances() {
        return merged;
    }

    /** Authored anomaly-zone footprints used for the screen effect and exposure. */
    public static List<AnomalyInstance> getExposureZones() {
        return exposureZones;
    }

    public static void addTrigger(AnomalyType type, double x, double y, double z, long gameTime, int ttlTicks, boolean windup) {
        TRIGGERS.add(new Trigger(type, x, y, z, gameTime + ttlTicks, ttlTicks, windup));
    }

    public static List<Trigger> getTriggers() {
        return TRIGGERS;
    }

    public static void removeTrigger(Trigger trigger) {
        TRIGGERS.remove(trigger);
    }
}
