package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.anomalies.AnomalyInstance;
import com.raidpack.anomalies.AnomalyType;
import com.raidpack.anomalies.AnomalyZoneSpawner;
import com.raidpack.infection.InfectionType;
import com.raidpack.region.ZoneRegion;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Client-side snapshot of anomaly fields and full zone footprints derived
 * from the shared region cache, plus transient discharge effects received
 * from the server.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class AnomalyClientStore {

    /** A one-shot anomaly event drawn and heard on the client. */
    public record Trigger(AnomalyType type, double x, double y, double z,
                           long expireGameTime, int ttlTicks, boolean windup) {
    }

    /** Dynamic circular contamination zone synced from the server (cluster or radiation pocket). */
    public record DynamicExposure(String dimensionId, int centerX, int centerZ, int radius,
                                  int minY, int maxY,
                                  InfectionType infectionType, AnomalyType anomalyType, int tierOrdinal) {
        public boolean isRadiationPocket() {
            return anomalyType == null && infectionType == InfectionType.RADIATION;
        }

        public boolean isStrong() {
            return tierOrdinal >= 1;
        }

        public boolean hasVerticalBounds() {
            return minY > Integer.MIN_VALUE || maxY < Integer.MAX_VALUE;
        }

        public boolean containsVertical(double y) {
            return y >= minY && y <= maxY;
        }

        public boolean contains(String currentDimensionId, double x, double z) {
            if (!dimensionId.equals(currentDimensionId)) {
                return false;
            }
            double dx = x - (centerX + 0.5D);
            double dz = z - (centerZ + 0.5D);
            return dx * dx + dz * dz <= (double) radius * radius;
        }

        public boolean contains(String currentDimensionId, double x, double y, double z) {
            return containsVertical(y) && contains(currentDimensionId, x, z);
        }

        public double horizontalDistanceWithin(String currentDimensionId, double x, double z, double maxDistance) {
            if (!dimensionId.equals(currentDimensionId) || maxDistance < 0.0D || Double.isNaN(maxDistance)) {
                return Double.POSITIVE_INFINITY;
            }
            double dist = Math.hypot(x - (centerX + 0.5D), z - (centerZ + 0.5D)) - radius;
            if (dist <= 0.0D) {
                return 0.0D;
            }
            return dist <= maxDistance ? dist : Double.POSITIVE_INFINITY;
        }

        public double distanceWithin(String currentDimensionId, double x, double y, double z, double maxDistance) {
            if (!containsVertical(y)) {
                return Double.POSITIVE_INFINITY;
            }
            return horizontalDistanceWithin(currentDimensionId, x, z, maxDistance);
        }
    }

    private static volatile List<AnomalyInstance> derived = List.of();
    private static volatile List<AnomalyInstance> spawned = List.of();
    private static volatile List<AnomalyInstance> exposureZones = List.of();
    private static volatile List<DynamicExposure> dynamicExposures = List.of();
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
            for (AnomalyType zoneType : AnomalyZoneSpawner.zoneAnomalyTypes(region.type())) {
                exposureList.add(new AnomalyInstance(region, zoneType));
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

    /** Replaces the snapshot of server-owned dynamic contamination footprints. */
    public static void setDynamicExposures(List<DynamicExposure> value) {
        dynamicExposures = List.copyOf(value);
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

    /** Dynamic anomaly-cluster and floating radiation footprints synced from the server. */
    public static List<DynamicExposure> getDynamicExposures() {
        return dynamicExposures;
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        derived = List.of();
        spawned = List.of();
        exposureZones = List.of();
        dynamicExposures = List.of();
        merged = List.of();
        TRIGGERS.clear();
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
