package com.example.examplemod.extraction;

import com.example.examplemod.region.ZoneRegion;
import net.minecraft.core.BlockPos;

import java.util.Set;

/** Offline checks for the closed base rule; no level or server is created. */
public final class RaidSafeZoneGuardTest {
    private static final String OVERWORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";
    /** The real Agroprom base box from project_y_zones.json. */
    private static final ZoneRegion BASE = new ZoneRegion(
            "safe_zone", "safe", OVERWORLD,
            new BlockPos(-5419, -64, 2653), new BlockPos(-5303, 320, 2768));
    private static final int CENTER_X = -5361;
    private static final int CENTER_Z = 2710;
    private static int checks;

    public static void main(String[] args) {
        checkInside();
        checkOutside();
        checkNearestOutside();
        checkChunkFallback();
        System.out.println("RaidSafeZoneGuardTest: " + checks + " offline checks passed");
    }

    private static void checkInside() {
        check(RaidSafeZoneGuard.closedAt(BASE, OVERWORLD, new BlockPos(CENTER_X, 64, CENTER_Z)),
                "base center is inside the closed safe zone");
        check(RaidSafeZoneGuard.closedAt(BASE, OVERWORLD, new BlockPos(-5419, 64, 2653)),
                "min corner is inclusive");
        check(RaidSafeZoneGuard.closedAt(BASE, OVERWORLD, new BlockPos(-5303, 320, 2768)),
                "max corner is inclusive");
        check(RaidSafeZoneGuard.closedAt(BASE, OVERWORLD, new BlockPos(CENTER_X, -64, CENTER_Z)),
                "bottom of the vertical range is inside");
        check(!RaidSafeZoneGuard.closedAt(BASE, OVERWORLD, new BlockPos(CENTER_X, 321, CENTER_Z)),
                "above the vertical range is outside");
        check(!RaidSafeZoneGuard.closedAt(BASE, NETHER, new BlockPos(CENTER_X, 64, CENTER_Z)),
                "the same coordinates in another dimension are outside");
        check(!RaidSafeZoneGuard.closedAt(null, OVERWORLD, new BlockPos(CENTER_X, 64, CENTER_Z)),
                "a missing safe zone never blocks");
    }

    private static void checkOutside() {
        check(!RaidSafeZoneGuard.closedAt(BASE, OVERWORLD, new BlockPos(-5420, 65, CENTER_Z)),
                "one block west of the base is outside");
        check(!RaidSafeZoneGuard.closedAt(BASE, OVERWORLD, new BlockPos(-5302, 65, CENTER_Z)),
                "one block east of the base is outside");
        check(!RaidSafeZoneGuard.closedAt(BASE, OVERWORLD, new BlockPos(CENTER_X, 65, 2652)),
                "one block north of the base is outside");
        check(!RaidSafeZoneGuard.closedAt(BASE, OVERWORLD, new BlockPos(CENTER_X, 65, 2769)),
                "one block south of the base is outside");
    }

    private static void checkNearestOutside() {
        // The player walks in from the north: the smallest gap is the northern face.
        BlockPos fromNorth = RaidSafeZoneGuard.nearestOutside(BASE, OVERWORLD, new BlockPos(CENTER_X, 64, 2690));
        check(fromNorth.equals(new BlockPos(CENTER_X, 64, 2652)),
                "northern crossing is pushed back to the northern face, got " + fromNorth);

        BlockPos fromWest = RaidSafeZoneGuard.nearestOutside(BASE, OVERWORLD, new BlockPos(-5410, 77, CENTER_Z));
        check(fromWest.equals(new BlockPos(-5420, 77, CENTER_Z)),
                "western crossing is pushed back to the western face, got " + fromWest);

        BlockPos fromEast = RaidSafeZoneGuard.nearestOutside(BASE, OVERWORLD, new BlockPos(-5310, 70, CENTER_Z));
        check(fromEast.equals(new BlockPos(-5302, 70, CENTER_Z)),
                "eastern crossing is pushed back to the eastern face, got " + fromEast);

        BlockPos fromSouth = RaidSafeZoneGuard.nearestOutside(BASE, OVERWORLD, new BlockPos(CENTER_X, 66, 2755));
        check(fromSouth.equals(new BlockPos(CENTER_X, 66, 2769)),
                "southern crossing is pushed back to the southern face, got " + fromSouth);

        BlockPos center = RaidSafeZoneGuard.nearestOutside(BASE, OVERWORLD, new BlockPos(CENTER_X, 64, CENTER_Z));
        check(center.getY() == 64, "pushback keeps the height of the caught player");
        check(!RaidSafeZoneGuard.closedAt(BASE, OVERWORLD, center),
                "pushback from the center lands outside, got " + center);
        for (int x = -5419; x <= -5303; x += 17) {
            for (int z = 2653; z <= 2768; z += 15) {
                BlockPos inside = new BlockPos(x, 64, z);
                check(RaidSafeZoneGuard.closedAt(BASE, OVERWORLD, inside), "fixture point is inside");
                check(!RaidSafeZoneGuard.closedAt(BASE, OVERWORLD,
                                RaidSafeZoneGuard.nearestOutside(BASE, OVERWORLD, inside)),
                        "every pushback from the base lands outside");
            }
        }

        // A polygon uses the outer bounding box, so the pushback is outside the shape too.
        ZoneRegion polygon = ZoneRegion.polygon("poly_safe", "safe", OVERWORLD,
                new BlockPos(-100, -64, -100), new BlockPos(-60, 320, -60),
                java.util.List.of(
                        new BlockPos(-100, 64, -100), new BlockPos(-60, 64, -100),
                        new BlockPos(-80, 64, -60), new BlockPos(-100, 64, -80)));
        BlockPos fromPolygon = RaidSafeZoneGuard.nearestOutside(polygon, OVERWORLD, new BlockPos(-90, 64, -90));
        check(!RaidSafeZoneGuard.closedAt(polygon, OVERWORLD, fromPolygon),
                "polygon pushback leaves the polygon");
    }

    private static void checkChunkFallback() {
        // A chunk region is left through its block face; the loop covers a face
        // that is not aligned with the chunk grid.
        ZoneRegion chunks = ZoneRegion.chunks("chunk_safe", "safe", OVERWORLD,
                new BlockPos(5, -64, 5), new BlockPos(12, 320, 12),
                Set.of(net.minecraft.world.level.ChunkPos.asLong(0, 0)));
        BlockPos inside = new BlockPos(5, 64, 5);
        check(RaidSafeZoneGuard.closedAt(chunks, OVERWORLD, inside), "chunk fixture is inside");
        BlockPos outside = RaidSafeZoneGuard.nearestOutside(chunks, OVERWORLD, inside);
        check(!RaidSafeZoneGuard.closedAt(chunks, OVERWORLD, outside),
                "chunk pushback crosses the chunk boundary, got " + outside);
    }

    private static void check(boolean value, String name) {
        checks++;
        if (!value) {
            throw new AssertionError(name);
        }
    }
}
