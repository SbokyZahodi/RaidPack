package com.example.examplemod.anomalies;

import com.example.examplemod.region.ZoneRegion;
import com.example.examplemod.region.ZoneRegionStore;
import com.example.examplemod.region.ZoneRegionSync;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Single-anomaly placement policy for the in-world authoring wand.
 *
 * <p>A "single" is always a small fixed box centred on the clicked ground
 * block: 3 wide, 2 high, 3 deep. Large freeform anomaly fields stay in the
 * zone editor; this helper covers quick point placement only.</p>
 */
public final class AnomalySingles {
    /** Half-width of the single-anomaly footprint, in blocks. */
    public static final int HALF_FOOTPRINT = 1;
    /** Height above the clicked ground block, in blocks. */
    public static final int HEIGHT_ABOVE_GROUND = 1;

    private AnomalySingles() {
    }

    /** Minimum corner of the single box for the given ground block. */
    public static BlockPos minFor(BlockPos ground) {
        return ground.offset(-HALF_FOOTPRINT, 0, -HALF_FOOTPRINT);
    }

    /** Maximum corner of the single box for the given ground block. */
    public static BlockPos maxFor(BlockPos ground) {
        return ground.offset(HALF_FOOTPRINT, HEIGHT_ABOVE_GROUND, HALF_FOOTPRINT);
    }

    /** Stable unique id for a freshly placed single. */
    public static String makeId(AnomalyType type) {
        return "anomaly_" + type.id() + "_" + UUID.randomUUID().toString().substring(0, 8);
    }

    /**
     * Persists a single anomaly outside the region editor and syncs the fields.
     */
    public static ZoneRegion placeSingle(ServerLevel level, BlockPos ground, AnomalyType type) {
        String dimensionId = level.dimension().location().toString();
        AnomalyInstance instance = AnomalyPlacementStore.get(level).place(dimensionId, ground, type);
        AnomalyZoneSpawner.broadcast(level.getServer());
        return instance.region();
    }

    /** Finds the nearest anomaly field to {@code anchor} within {@code radiusBlocks}. */
    public static AnomalyInstance findNearest(ServerLevel level, Vec3 anchor, double radiusBlocks) {
        String dimensionId = level.dimension().location().toString();
        double radiusSqr = radiusBlocks * radiusBlocks;
        Stream<AnomalyInstance> legacyRegions = ZoneRegionStore.get(level).all().stream()
                .map(region -> new AnomalyInstance(region,
                        AnomalyType.resolve(region.type(), region.id())));
        return Stream.concat(AnomalyPlacementStore.get(level).all().stream(), legacyRegions)
                .filter(instance -> instance.type() != null
                        && instance.region().dimensionId().equals(dimensionId)
                        && instance.center().distanceToSqr(anchor) <= radiusSqr)
                .min(Comparator.comparingDouble(instance ->
                        instance.center().distanceToSqr(anchor)))
                .orElse(null);
    }

    /**
     * Removes the nearest anomaly field to {@code anchor} within
     * {@code radiusBlocks}. Returns the removed instance, or null.
     */
    public static AnomalyInstance removeNearest(ServerLevel level, Vec3 anchor, double radiusBlocks) {
        AnomalyInstance nearest = findNearest(level, anchor, radiusBlocks);
        return nearest != null && remove(level, nearest) ? nearest : null;
    }

    /** Removes a persistent point placement or a legacy editor field from its own store. */
    private static boolean remove(ServerLevel level, AnomalyInstance instance) {
        if (AnomalyPlacementStore.get(level).remove(instance.region().id())) {
            AnomalyZoneSpawner.broadcast(level.getServer());
            return true;
        }
        if (ZoneRegionStore.get(level).remove(instance.region().id())) {
            ZoneRegionSync.broadcast(level.getServer());
            return true;
        }
        return false;
    }
}
