package com.raidpack.anomalies;

import com.raidpack.region.ZoneRegion;
import net.minecraft.core.BlockPos;

import java.util.List;

/** Offline geometry checks for anomaly hazard containment, margins, segments and escape search. */
public final class AnomalyHazardIndexTest {
    private static final String DIM = "minecraft:overworld";

    public static void main(String[] args) {
        ZoneRegion polyZone = ZoneRegion.polygon("zone_poly", "anomaly_zone_electra_dense", DIM, List.of(
                new BlockPos(0, 64, 0),
                new BlockPos(20, 64, 0),
                new BlockPos(20, 64, 20),
                new BlockPos(0, 64, 20)
        ));
        ZoneRegion singleField = new ZoneRegion("field_single", "anomaly_electra", DIM,
                new BlockPos(40, 64, 10), new BlockPos(42, 65, 12));

        AnomalyHazardIndex index = new AnomalyHazardIndex(DIM, List.of(polyZone), List.of(singleField));

        // Interior and margin checks on polygon zone
        require(index.containsZone(10, 10, 0), "polygon interior counts as zone hazard");
        require(index.containsAny(10, 10, 0), "polygon interior counts as any hazard");
        require(!index.containsZone(22, 10, 0), "outside polygon with zero margin is clear");
        require(index.containsZone(22, 10, 2), "2-block margin catches edge neighbor of polygon");
        require(!index.containsZone(24, 10, 2), "4 blocks outside polygon clears 2-block margin");

        // Single field stays distinct from authored anomaly zones
        require(index.containsAny(41, 11, 0), "single anomaly interior counts as any hazard");
        require(index.containsField(41, 11, 0), "single anomaly interior counts as individual field");
        require(!index.containsField(10, 10, 0), "authored zone is not reported as a single field");
        require(index.containsAny(43, 11, 1), "single anomaly 1-block margin catches adjacent block");
        require(!index.containsZone(41, 11, 2), "single anomaly is not treated as a full anomaly zone");

        // Segment checks: crossing a zone vs bypassing vs crossing only a single field
        require(index.segmentCrossesZone(-5, 10, 25, 10, 0, 1.0), "straight line through polygon crosses zone");
        require(!index.segmentCrossesZone(-5, 26, 25, 26, 1, 1.0), "bypass line stays clear of polygon");
        require(index.segmentCrossesAny(36, 11, 46, 11, 0, 1.0), "charge/lunge line through single anomaly is blocked");
        require(!index.segmentCrossesZone(36, 11, 46, 11, 0, 1.0), "virtual route ignores tiny single anomaly");

        // Escape / POI nudge search finds the nearest safe point outside the zone with requested margin
        int[] safe = index.nearestSafePoint(10, 10, 4, 48, 2, false, (x, z) -> x >= 0);
        require(safe != null, "escape search finds a safe point outside the polygon");
        require(!index.containsAny(safe[0], safe[1], 4), "chosen escape point respects safety margin");
        require(safe[0] >= 0, "escape search honors caller acceptance predicate");

        // Already safe point returns immediately
        int[] already = index.nearestSafePoint(60, 60, 2, 24, 2, false, null);
        require(already != null && already[0] == 60 && already[1] == 60, "already safe column is returned unchanged");

        System.out.println("AnomalyHazardIndex tests passed: polygon/box margins, zone vs field separation, segment checks and escape search.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
