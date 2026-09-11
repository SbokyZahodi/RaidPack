package com.example.examplemod.client;

import com.example.examplemod.anomalies.AnomalyInstance;
import com.example.examplemod.anomalies.AnomalyType;
import com.example.examplemod.region.ZoneRegion;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Client-side snapshot of anomaly fields derived from the shared region
 * cache, plus transient discharge effects received from the server.
 */
public final class AnomalyClientStore {

    /** A one-shot anomaly event drawn and heard on the client. */
    public record Trigger(AnomalyType type, double x, double y, double z,
                           long expireGameTime, int ttlTicks, boolean windup) {
    }

    private static volatile List<AnomalyInstance> instances = List.of();
    private static final CopyOnWriteArrayList<Trigger> TRIGGERS = new CopyOnWriteArrayList<>();

    static {
        ZoneRegionClientCache.addListener(AnomalyClientStore::rebuild);
    }

    private AnomalyClientStore() {
    }

    private static void rebuild() {
        List<AnomalyInstance> derived = new ArrayList<>();
        for (ZoneRegion region : ZoneRegionClientCache.getRegions()) {
            AnomalyType type = AnomalyType.resolve(region.type(), region.id());
            if (type != null) {
                derived.add(new AnomalyInstance(region, type));
            }
        }
        instances = List.copyOf(derived);
    }

    public static List<AnomalyInstance> getInstances() {
        return instances;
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
