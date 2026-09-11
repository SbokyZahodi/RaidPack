package com.example.examplemod.anomalies;

import com.example.examplemod.region.ZoneRegion;
import com.example.examplemod.region.ZoneRegionStore;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.UUID;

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

    /** Stable unique region id for a freshly placed single. */
    public static String makeId(AnomalyType type) {
        return "anomaly_" + type.id() + "_" + UUID.randomUUID().toString().substring(0, 8);
    }

    /**
     * Places one single anomaly centred on {@code ground} and stores it.
     * The caller is responsible for broadcasting the sync.
     */
    public static ZoneRegion placeSingle(ServerLevel level, BlockPos ground, AnomalyType type) {
        String dimensionId = level.dimension().location().toString();
        ZoneRegion region = new ZoneRegion(makeId(type), "anomaly_" + type.id(),
                dimensionId, minFor(ground), maxFor(ground));
        ZoneRegionStore.get(level).put(region);
        return region;
    }

    /** Finds the nearest anomaly field to {@code anchor} within {@code radiusBlocks}. */
    public static AnomalyInstance findNearest(ServerLevel level, Vec3 anchor, double radiusBlocks) {
        String dimensionId = level.dimension().location().toString();
        double radiusSqr = radiusBlocks * radiusBlocks;
        return ZoneRegionStore.get(level).all().stream()
                .map(region -> new AnomalyInstance(region,
                        AnomalyType.resolve(region.type(), region.id())))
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
     * The caller is responsible for broadcasting the sync.
     */
    public static AnomalyInstance removeNearest(ServerLevel level, Vec3 anchor, double radiusBlocks) {
        AnomalyInstance nearest = findNearest(level, anchor, radiusBlocks);
        if (nearest != null) {
            ZoneRegionStore.get(level).remove(nearest.region().id());
        }
        return nearest;
    }
}
