package com.raidpack.anomalies;

import com.raidpack.region.ZoneRegion;
import com.raidpack.network.SaveZonePacket;
import com.raidpack.network.SaveZoneObjectPacket;
import com.raidpack.network.ZoneEditorDataPacket;
import com.raidpack.infection.InfectionType;
import com.raidpack.infection.InfectionTier;
import net.minecraft.network.FriendlyByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.EnumMap;
import java.util.Set;
import java.util.Arrays;
import java.util.stream.Collectors;

/** Offline population-budget checks; no server or game world is started. */
public final class AnomalyZoneDensityTest {
    public static void main(String[] args) {
        if (AnomalyZoneSpawner.zoneAnomalyType("anomaly_zone_electra_dense") != AnomalyType.ELECTRA
                || AnomalyZoneSpawner.zoneAnomalyType(" ANOMALY_ZONE_ELECTRA_DENSE ") != AnomalyType.ELECTRA
                || AnomalyZoneSpawner.zoneAnomalyType("anomaly_zone_steam") != AnomalyType.STEAM
                || AnomalyZoneSpawner.zoneAnomalyType("anomaly_zone_unknown_dense") != null
                || AnomalyZoneSpawner.zoneAnomalyType("anomaly_electra_dense") != null
                || AnomalyZoneSpawner.zoneAnomalyType(null) != null) {
            throw new AssertionError("Dense zone types must resolve only supported anomalies");
        }
        ZoneRegion ordinary = box("anomaly_zone_electra", 130, 106);
        ZoneRegion dense = box("anomaly_zone_electra_dense", 130, 106);
        count(ordinary, 22);
        count(dense, 96);
        count(box("raid", 130, 106), 22);
        count(box("anomaly_zone_electra", 20, 20), 8);
        count(box("anomaly_zone_electra_dense", 20, 20), 24);
        count(box("anomaly_zone_electra_dense", 80, 80), 58);
        // A narrow diagonal strip has a large bounding box but only 2,000 square blocks.
        ZoneRegion strip = ZoneRegion.polygon("strip", "anomaly_zone_electra_dense",
                "minecraft:overworld", List.of(new BlockPos(0, 64, 0),
                        new BlockPos(200, 64, 100), new BlockPos(200, 64, 110),
                        new BlockPos(0, 64, 10)));
        count(strip, 24);
        count(ZoneRegion.polygon("reversed", strip.type(), strip.dimensionId(),
                List.of(strip.polygon().get(3), strip.polygon().get(2),
                        strip.polygon().get(1), strip.polygon().get(0))), 24);
        checkArchProfile();
        checkMixedZones();
        checkTierTokens();
        checkLongTypeRoundTrips();
        checkTreeFreeKisselPlacement();
        System.out.println("Anomaly zones: legacy/arch/dense budgets, mixed populations, refills, tree-free kissel placement and persistence/packet round-trips passed.");
    }

    private static void checkArchProfile() {
        if (AnomalyZoneSpawner.zoneAnomalyType("anomaly_zone_electra_arch") != AnomalyType.ELECTRA
                || AnomalyZoneSpawner.zoneAnomalyType(" ANOMALY_ZONE_ELECTRA_ARCH ") != AnomalyType.ELECTRA
                || AnomalyZoneSpawner.zoneAnomalyType("anomaly_zone_unknown_arch") != null
                || AnomalyZoneSpawner.zoneAnomalyType("anomaly_electra_arch") != null) {
            throw new AssertionError("Arch zone types must resolve only supported anomalies");
        }
        List<AnomalyType> thermalTypes = List.of(AnomalyType.STEAM, AnomalyType.LIGHTER);
        if (!AnomalyZoneSpawner.zoneAnomalyTypes("anomaly_zone_steam_lighter_arch").equals(thermalTypes)
                || !AnomalyZoneSpawner.zoneAnomalyTypes("anomaly_zone_steam_lighter_arch_t2").equals(thermalTypes)
                || !AnomalyZoneSpawner.zoneAnomalyTypes("anomaly_zone_steam_lighter_t2_arch").equals(thermalTypes)) {
            throw new AssertionError("Mixed arch profiles must preserve types and tier order");
        }
        for (String invalid : List.of("anomaly_zone_arch", "anomaly_zone_steam_dense_arch",
                "anomaly_zone_steam_arch_dense", "anomaly_zone_steam_dense_t2_arch")) {
            if (!AnomalyZoneSpawner.zoneAnomalyTypes(invalid).isEmpty()) {
                throw new AssertionError("Conflicting or empty arch profile must be rejected: " + invalid);
            }
        }
        if (!AnomalyZoneSpawner.isArchAnomalyZone("anomaly_zone_steam_lighter_arch")
                || AnomalyZoneSpawner.isDenseZone("anomaly_zone_steam_lighter_arch")
                || AnomalyZoneSpawner.isArchAnomalyZone("anomaly_zone_steam_lighter")
                || AnomalyZoneSpawner.zoneTier("anomaly_zone_steam_lighter_arch") != InfectionTier.DEFAULT
                || AnomalyZoneSpawner.zoneTier("anomaly_zone_steam_lighter_arch_t2") != InfectionTier.TIER_2
                || AnomalyZoneSpawner.zoneTier("anomaly_zone_steam_lighter_t2_arch") != InfectionTier.TIER_2) {
            throw new AssertionError("Arch anomaly status, dense flag and tier checks failed");
        }
        count(box("anomaly_zone_electra_arch", 20, 20), 12);
        count(box("anomaly_zone_electra_arch", 80, 80), 32);
        count(box("anomaly_zone_electra_arch", 130, 106), 48);
        // Polygon area (~3,200 sq blocks) yields 16 per type -> 32 total for a two-type _arch zone.
        ZoneRegion thermalPoly = ZoneRegion.polygon("thermal", "anomaly_zone_steam_lighter_arch",
                "minecraft:overworld", List.of(new BlockPos(0, 64, 0), new BlockPos(80, 64, 0),
                        new BlockPos(80, 64, 40), new BlockPos(0, 64, 40)));
        count(thermalPoly, 16);
        if (AnomalyZoneSpawner.totalTargetCount(thermalPoly) != 32) {
            throw new AssertionError("Expected 32 total fields for 3200 sq-block two-type _arch polygon");
        }
    }

    private static void checkTreeFreeKisselPlacement() {
        AnomalyZoneSpawner.SurfaceProbe flatGround = new AnomalyZoneSpawner.SurfaceProbe() {
            @Override
            public AnomalyZoneSpawner.SurfaceBlock block(int x, int y, int z) {
                return y < 64 ? AnomalyZoneSpawner.SurfaceBlock.SOLID : AnomalyZoneSpawner.SurfaceBlock.AIR;
            }

            @Override
            public int height(int x, int z) {
                return 64;
            }
        };
        if (!AnomalyZoneSpawner.isTreeFreeSpot(flatGround, 0, 64, 0, -64, 320, AnomalyType.KISSEL, 2)) {
            throw new AssertionError("Flat open ground must allow kissel");
        }

        // Shallow marsh water with solid bed underneath remains valid.
        AnomalyZoneSpawner.SurfaceProbe shallowWater = new AnomalyZoneSpawner.SurfaceProbe() {
            @Override
            public AnomalyZoneSpawner.SurfaceBlock block(int x, int y, int z) {
                if (y == 63) return AnomalyZoneSpawner.SurfaceBlock.FLUID;
                return y < 63 ? AnomalyZoneSpawner.SurfaceBlock.SOLID : AnomalyZoneSpawner.SurfaceBlock.AIR;
            }

            @Override
            public int height(int x, int z) {
                return 64;
            }
        };
        if (!AnomalyZoneSpawner.isTreeFreeSpot(shallowWater, 0, 64, 0, -64, 320, AnomalyType.KISSEL, 2)) {
            throw new AssertionError("Shallow marsh water must allow kissel");
        }

        // High tree canopy far above ground must still allow kissel on the ground below.
        AnomalyZoneSpawner.SurfaceProbe highCanopy = new AnomalyZoneSpawner.SurfaceProbe() {
            @Override
            public AnomalyZoneSpawner.SurfaceBlock block(int x, int y, int z) {
                if (y >= 70 && y <= 76) return AnomalyZoneSpawner.SurfaceBlock.TREE;
                return y < 64 ? AnomalyZoneSpawner.SurfaceBlock.SOLID : AnomalyZoneSpawner.SurfaceBlock.AIR;
            }

            @Override
            public int height(int x, int z) {
                return 64;
            }
        };
        if (!AnomalyZoneSpawner.isTreeFreeSpot(highCanopy, 0, 64, 0, -64, 320, AnomalyType.KISSEL, 2)) {
            throw new AssertionError("High canopy well above ground must not block ground kissel");
        }

        // Branch or trunk top at surface - 1 is rejected for every anomaly type, including kissel.
        AnomalyZoneSpawner.SurfaceProbe onBranch = new AnomalyZoneSpawner.SurfaceProbe() {
            @Override
            public AnomalyZoneSpawner.SurfaceBlock block(int x, int y, int z) {
                if (x == 0 && z == 0 && y == 74) return AnomalyZoneSpawner.SurfaceBlock.TREE;
                return y < 64 ? AnomalyZoneSpawner.SurfaceBlock.SOLID : AnomalyZoneSpawner.SurfaceBlock.AIR;
            }

            @Override
            public int height(int x, int z) {
                return (x == 0 && z == 0) ? 75 : 64;
            }
        };
        if (AnomalyZoneSpawner.isTreeFreeSpot(onBranch, 0, 75, 0, -64, 320, AnomalyType.KISSEL, 1)
                || AnomalyZoneSpawner.isTreeFreeSpot(onBranch, 0, 75, 0, -64, 320, AnomalyType.ELECTRA, 1)) {
            throw new AssertionError("Tree branch/trunk top must reject spawn for all types");
        }

        // Snow or non-log cap sitting on top of leaves/logs in canopy is rejected.
        AnomalyZoneSpawner.SurfaceProbe cappedBranch = new AnomalyZoneSpawner.SurfaceProbe() {
            @Override
            public AnomalyZoneSpawner.SurfaceBlock block(int x, int y, int z) {
                if (x == 0 && z == 0 && y == 74) return AnomalyZoneSpawner.SurfaceBlock.SOLID;
                if (x == 0 && z == 0 && y == 73) return AnomalyZoneSpawner.SurfaceBlock.TREE;
                return y < 64 ? AnomalyZoneSpawner.SurfaceBlock.SOLID : AnomalyZoneSpawner.SurfaceBlock.AIR;
            }

            @Override
            public int height(int x, int z) {
                return (x == 0 && z == 0) ? 75 : 64;
            }
        };
        if (AnomalyZoneSpawner.isTreeFreeSpot(cappedBranch, 0, 75, 0, -64, 320, AnomalyType.KISSEL, 1)) {
            throw new AssertionError("Cap over tree blocks must reject kissel");
        }

        // Thin non-log canopy/perch suspended in air is rejected for kissel.
        AnomalyZoneSpawner.SurfaceProbe suspendedPerch = new AnomalyZoneSpawner.SurfaceProbe() {
            @Override
            public AnomalyZoneSpawner.SurfaceBlock block(int x, int y, int z) {
                if (x == 0 && z == 0 && y == 74) return AnomalyZoneSpawner.SurfaceBlock.SOLID;
                return y < 64 ? AnomalyZoneSpawner.SurfaceBlock.SOLID : AnomalyZoneSpawner.SurfaceBlock.AIR;
            }

            @Override
            public int height(int x, int z) {
                return (x == 0 && z == 0) ? 75 : 64;
            }
        };
        if (AnomalyZoneSpawner.isTreeFreeSpot(suspendedPerch, 0, 75, 0, -64, 320, AnomalyType.KISSEL, 1)) {
            throw new AssertionError("Suspended canopy perch must reject kissel");
        }

        // Low spruce foliage or trunk inside the pool footprint rejects kissel.
        AnomalyZoneSpawner.SurfaceProbe lowFoliageInFootprint = new AnomalyZoneSpawner.SurfaceProbe() {
            @Override
            public AnomalyZoneSpawner.SurfaceBlock block(int x, int y, int z) {
                if (x == 2 && z == 0 && y == 65) return AnomalyZoneSpawner.SurfaceBlock.TREE;
                return y < 64 ? AnomalyZoneSpawner.SurfaceBlock.SOLID : AnomalyZoneSpawner.SurfaceBlock.AIR;
            }

            @Override
            public int height(int x, int z) {
                return 64;
            }
        };
        if (AnomalyZoneSpawner.isTreeFreeSpot(lowFoliageInFootprint, 0, 64, 0, -64, 320, AnomalyType.KISSEL, 2)) {
            throw new AssertionError("Low tree blocks inside footprint must reject kissel");
        }
    }

    private static void checkMixedZones() {
        List<AnomalyType> types = List.of(AnomalyType.KISSEL, AnomalyType.TRAMPOLINE);
        for (String token : List.of("anomaly_zone_kissel_trampoline", " ANOMALY_ZONE_KISSEL_TRAMPOLINE_DENSE ",
                "anomaly_zone_kissel_trampoline_kissel")) {
            if (!AnomalyZoneSpawner.zoneAnomalyTypes(token).equals(types)) throw new AssertionError(token);
        }
        for (String token : List.of("anomaly_zone_kissel_typo", "anomaly_zone_kissel_",
                "anomaly_zone__kissel", "anomaly_zone_", "anomaly_zone_dense")) {
            if (!AnomalyZoneSpawner.zoneAnomalyTypes(token).isEmpty()) throw new AssertionError(token);
        }
        if (AnomalyZoneSpawner.zoneAnomalyType("anomaly_zone_kissel_trampoline") != null) {
            throw new AssertionError("A mixed zone must not be reduced to one type");
        }
        ZoneRegion mixed = box("anomaly_zone_kissel_trampoline", 80, 160);
        if (AnomalyZoneSpawner.totalTargetCount(mixed) != 44
                || AnomalyZoneSpawner.totalTargetCount(box("anomaly_zone_kissel_trampoline_dense", 80, 160)) != 192) {
            throw new AssertionError("Each selected type must retain its population budget");
        }
        EnumMap<AnomalyType, Integer> counts = new EnumMap<>(AnomalyType.class);
        for (int i = 0; i < 44; i++) {
            AnomalyType next = AnomalyZoneSpawner.nextZoneType(types, t -> counts.getOrDefault(t, 0));
            counts.merge(next, 1, Integer::sum);
        }
        if (counts.get(AnomalyType.KISSEL) != 22 || counts.get(AnomalyType.TRAMPOLINE) != 22) {
            throw new AssertionError("One population starved the other: " + counts);
        }
        counts.put(AnomalyType.TRAMPOLINE, 12);
        for (int i = 0; i < 10; i++) {
            AnomalyType next = AnomalyZoneSpawner.nextZoneType(types, counts::get);
            if (next != AnomalyType.TRAMPOLINE) throw new AssertionError("Expired trampolines were replaced by kissel");
            counts.merge(next, 1, Integer::sum);
        }
        EnumMap<InfectionType, Integer> channels = new EnumMap<>(InfectionType.class);
        for (AnomalyType t : types) channels.merge(t.infectionType(), t.infectionPerTick(), Math::max);
        if (channels.size() != 2 || !channels.containsKey(InfectionType.BIO) || !channels.containsKey(InfectionType.RADIATION)) {
            throw new AssertionError("Mixed swamp needs both infection channels");
        }
    }

    /** Trailing {@code _t<1-4>} suffixes set the zone footprint tier. */
    private static void checkTierTokens() {
        List<AnomalyType> types = List.of(AnomalyType.KISSEL, AnomalyType.TRAMPOLINE);
        for (String token : List.of("anomaly_zone_kissel_trampoline_t2",
                "anomaly_zone_kissel_trampoline_dense_t2", "anomaly_zone_kissel_trampoline_t2_dense")) {
            if (!AnomalyZoneSpawner.zoneAnomalyTypes(token).equals(types)
                    || AnomalyZoneSpawner.zoneTier(token) != InfectionTier.TIER_2) {
                throw new AssertionError(token + " must keep types and carry tier 2");
            }
        }
        if (AnomalyZoneSpawner.zoneTier("anomaly_zone_kissel") != InfectionTier.DEFAULT
                || AnomalyZoneSpawner.zoneTier("anomaly_zone_electra_dense_t3") != InfectionTier.TIER_3
                || AnomalyZoneSpawner.zoneTier("anomaly_zone_steam_t4") != InfectionTier.TIER_4
                || AnomalyZoneSpawner.zoneTier("anomaly_zone_kissel_t9") != InfectionTier.DEFAULT
                || !AnomalyZoneSpawner.zoneAnomalyTypes("anomaly_zone_kissel_t9").isEmpty()
                || !AnomalyZoneSpawner.zoneAnomalyTypes("anomaly_zone_kissel_typo_t2").isEmpty()) {
            throw new AssertionError("tier suffix parsing broke");
        }
    }

    private static void checkLongTypeRoundTrips() {
        String type = "anomaly_zone_" + Arrays.stream(AnomalyType.values()).map(AnomalyType::id)
                .collect(Collectors.joining("_")) + "_dense";
        if (type.length() <= 32 || !ZoneRegion.isValidType(type)
                || AnomalyZoneSpawner.zoneAnomalyTypes(type).size() != AnomalyType.values().length
                || ZoneRegion.isValidType("x".repeat(129))) throw new AssertionError("Type length contract");
        ZoneRegion region = box(type, 80, 160);
        if (!ZoneRegion.load(region.save()).equals(region)) throw new AssertionError("Saved region lost mixed types");
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            ZoneEditorDataPacket snapshot = new ZoneEditorDataPacket(List.of(region), List.of(), List.of());
            ZoneEditorDataPacket.encode(snapshot, buffer);
            if (!ZoneEditorDataPacket.decode(buffer).equals(snapshot)) throw new AssertionError("Snapshot truncated types");
            buffer.clear();
            SaveZonePacket chunks = new SaveZonePacket("mixed", type, region.dimensionId(), Set.of(0L));
            SaveZonePacket.encode(chunks, buffer);
            if (!SaveZonePacket.decode(buffer).equals(chunks)) throw new AssertionError("Chunk save truncated types");
            buffer.clear();
            SaveZoneObjectPacket object = new SaveZoneObjectPacket("region", "mixed", type, "Mixed", region.dimensionId(),
                    region.min(), region.max(), 0, List.of());
            SaveZoneObjectPacket.encode(object, buffer);
            if (!SaveZoneObjectPacket.decode(buffer).equals(object)) throw new AssertionError("Editor save truncated types");
        } finally {
            buffer.release();
        }
    }

    private static ZoneRegion box(String type, int width, int depth) {
        return new ZoneRegion("test", type, "minecraft:overworld", new BlockPos(0, 64, 0),
                new BlockPos(width - 1, 120, depth - 1));
    }

    private static void count(ZoneRegion zone, int expected) {
        int actual = AnomalyZoneSpawner.targetCount(zone);
        if (actual != expected) {
            throw new AssertionError(zone.type() + ": expected " + expected + ", got " + actual);
        }
    }
}
