package com.raidpack.anomalies;

import com.raidpack.infection.InfectionTier;
import com.raidpack.infection.InfectionType;
import com.raidpack.network.DynamicExposureSyncPacket;
import com.raidpack.region.ZoneRegion;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;

import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** Framework-free regression checks for dynamic anomaly clusters and floating radiation pockets. */
public final class DynamicRaidHazardsTest {
    private static final String DIM = "minecraft:overworld";

    private DynamicRaidHazardsTest() {
    }

    public static void main(String[] args) {
        testRadiationPocketsAreStrictlyRadiation();
        testClustersCarryProfileContaminationAndNoBlackholes();
        testAreaScalingAndFeverBonus();
        testTierDistribution();
        testCircleGeometryAndPolygon();
        testVerticalBoundsIsolation();
        testPocketFootprintBuildingExclusion();
        testPacketRoundTrip();
        System.out.println("DynamicRaidHazardsTest passed.");
    }

    private static void testRadiationPocketsAreStrictlyRadiation() {
        DynamicRaidHazards.ExposureZone pocket = DynamicRaidHazards.ExposureZone.radiationPocket(
                "dyn_rad_1", DIM, "svalka_boundary", 100, -200, 16, InfectionTier.TIER_2);
        check(!pocket.cluster(), "Radiation pocket must not be marked as a cluster");
        check(pocket.anomalyType() == null, "Radiation pocket must have no anomaly type");
        check(pocket.infectionType() == InfectionType.RADIATION, "Floating pocket must be strictly RADIATION");
        check(pocket.infectionPerTick() == DynamicRaidHazards.RADIATION_POCKET_DOSE,
                "Radiation pocket must carry standard continuous dose");
        check(pocket.tier() == InfectionTier.TIER_2, "Radiation pocket must retain its contamination tier");
    }

    private static void testClustersCarryProfileContaminationAndNoBlackholes() {
        check(!DynamicRaidHazards.CLUSTER_TYPES.contains(AnomalyType.BLACKHOLE),
                "Black holes must stay excluded from dense dynamic clusters");
        for (AnomalyType type : DynamicRaidHazards.CLUSTER_TYPES) {
            DynamicRaidHazards.ExposureZone cluster = DynamicRaidHazards.ExposureZone.cluster(
                    "dyn_cluster_" + type.id(), DIM, "raid_boundary", 0, 0, 12, type, InfectionTier.TIER_1);
            check(cluster.cluster(), "Cluster flag must be true");
            check(cluster.anomalyType() == type, "Cluster must retain anomaly type");
            check(cluster.infectionType() == type.infectionType(),
                    "Cluster must carry profile contamination of " + type.id());
            check(cluster.infectionPerTick() == type.infectionPerTick(),
                    "Cluster must use profile dose rate");
        }
        // Specific profile pins matching design agreement.
        check(DynamicRaidHazards.ExposureZone.cluster("k", DIM, "b", 0, 0, 10,
                AnomalyType.KISSEL, InfectionTier.TIER_1).infectionType() == InfectionType.BIO,
                "Dynamic Kissel cluster must give BIO contamination");
        check(DynamicRaidHazards.ExposureZone.cluster("s", DIM, "b", 0, 0, 10,
                AnomalyType.STEAM, InfectionTier.TIER_1).infectionType() == InfectionType.THERMAL,
                "Dynamic Steam cluster must give THERMAL contamination");
        check(DynamicRaidHazards.ExposureZone.cluster("l", DIM, "b", 0, 0, 10,
                AnomalyType.LIGHTER, InfectionTier.TIER_1).infectionType() == InfectionType.THERMAL,
                "Dynamic Lighter cluster must give THERMAL contamination");
        check(DynamicRaidHazards.ExposureZone.cluster("e", DIM, "b", 0, 0, 10,
                AnomalyType.ELECTRA, InfectionTier.TIER_1).infectionType() == InfectionType.RADIATION,
                "Dynamic Electra cluster must give RADIATION contamination");

        boolean rejectedBlackhole = false;
        try {
            DynamicRaidHazards.ExposureZone.cluster("bh", DIM, "b", 0, 0, 12,
                    AnomalyType.BLACKHOLE, InfectionTier.TIER_1);
        } catch (IllegalArgumentException expected) {
            rejectedBlackhole = true;
        }
        check(rejectedBlackhole, "Blackhole clusters must be rejected");

        // Deck cycling must cover all 6 traversable types before repeating.
        Random rng = new Random(42L);
        List<AnomalyType> deck = DynamicRaidHazards.pickClusterTypes(rng, DynamicRaidHazards.CLUSTER_TYPES.size());
        Set<AnomalyType> seen = EnumSet.copyOf(deck);
        check(seen.size() == DynamicRaidHazards.CLUSTER_TYPES.size(),
                "Balanced cluster deck must cover all traversable anomaly types");
    }

    private static void testAreaScalingAndFeverBonus() {
        double smallArea = 50_000.0D;
        double agropromArea = 480_000.0D;
        double svalkaArea = 680_000.0D;

        int smallClusters = DynamicRaidHazards.clusterCount(smallArea, false);
        int agroClusters = DynamicRaidHazards.clusterCount(agropromArea, false);
        int svalkaClusters = DynamicRaidHazards.clusterCount(svalkaArea, false);
        int feverClusters = DynamicRaidHazards.clusterCount(svalkaArea, true);
        check(smallClusters >= 4 && agroClusters > smallClusters && svalkaClusters >= agroClusters,
                "Cluster count must scale monotonically with raid area");
        check(feverClusters == svalkaClusters + 2,
                "Anomaly surge must add extra dynamic clusters");

        int smallPockets = DynamicRaidHazards.radiationPocketCount(smallArea);
        int svalkaPockets = DynamicRaidHazards.radiationPocketCount(svalkaArea);
        check(smallPockets >= 5 && svalkaPockets > smallPockets && svalkaPockets <= 18,
                "Radiation pocket count must scale cleanly within bounds");
        int surgePocketBonus = DynamicRaidHazards.surgeExtraRadiationPocketCount(svalkaArea);
        check(surgePocketBonus >= 3 && surgePocketBonus <= 8,
                "Anomaly surge must add 3..8 extra radiation pockets, got " + surgePocketBonus);
        check(DynamicRaidHazards.radiationPocketCount(svalkaArea, true) == svalkaPockets + surgePocketBonus,
                "Anomaly surge radiation pocket total must equal base plus bonus");
        int baseSingles = DynamicRaidHazards.wanderingSingleCount(svalkaArea);
        int surgeSingleBonus = DynamicRaidHazards.surgeExtraWanderingSingleCount(svalkaArea);
        check(surgeSingleBonus >= 4 && surgeSingleBonus <= 8,
                "Anomaly surge must add 4..8 extra wandering anomalies, got " + surgeSingleBonus);
        check(DynamicRaidHazards.wanderingSingleCount(svalkaArea, true) == baseSingles + surgeSingleBonus,
                "Anomaly surge wandering total must equal base plus bonus");

        Random rng = new Random(7L);
        for (int i = 0; i < 200; i++) {
            int cr = DynamicRaidHazards.rollClusterRadius(rng);
            check(cr >= 10 && cr <= 14, "Cluster radius out of range: " + cr);
            int targetFields = DynamicRaidHazards.rollClusterFieldTarget(rng, cr);
            check(targetFields >= 6 && targetFields <= 10, "Cluster field target out of range: " + targetFields);
            int pr = DynamicRaidHazards.rollPocketRadius(rng);
            check(pr >= 12 && pr <= 20, "Radiation pocket radius out of range: " + pr);
        }
    }

    private static void testTierDistribution() {
        Random rng = new Random(123L);
        for (int i = 0; i < 500; i++) {
            check(DynamicRaidHazards.rollTier(rng, 1) == InfectionTier.TIER_1,
                    "Tier 1 location must stay at TIER_1");
        }
        int t1 = 0;
        int t2 = 0;
        for (int i = 0; i < 2000; i++) {
            InfectionTier rolled = DynamicRaidHazards.rollTier(rng, 2);
            if (rolled == InfectionTier.TIER_1) t1++;
            else if (rolled == InfectionTier.TIER_2) t2++;
            else throw new AssertionError("Unexpected tier on T2 location: " + rolled);
        }
        check(t1 > 1000 && t2 > 500 && t2 < 900,
                "T2 location should mix ~65% T1 and ~35% T2 hotspots, got t1=" + t1 + " t2=" + t2);
    }

    private static void testCircleGeometryAndPolygon() {
        DynamicRaidHazards.ExposureZone pocket = DynamicRaidHazards.ExposureZone.radiationPocket(
                "rad_geo", DIM, "b", 10, 20, 12, InfectionTier.TIER_1);
        check(pocket.contains(DIM, 10.5D, 20.5D), "Center must be inside circle");
        check(pocket.contains(DIM, 22.5D, 20.5D), "Edge must be inside circle");
        check(!pocket.contains(DIM, 23.0D, 20.5D), "Outside circle must not match");
        check(!pocket.contains("minecraft:the_nether", 10.5D, 20.5D), "Wrong dimension must not match");

        check(pocket.horizontalDistanceWithin(DIM, 15.5D, 20.5D, 3.0D) == 0.0D,
                "Inside point must have zero proximity distance");
        double near = pocket.horizontalDistanceWithin(DIM, 24.5D, 20.5D, 3.0D);
        check(Math.abs(near - 2.0D) < 1.0E-6D, "Expected 2.0 blocks outside radius, got " + near);
        check(!Double.isFinite(pocket.horizontalDistanceWithin(DIM, 26.0D, 20.5D, 3.0D)),
                "Beyond warning range must return infinity");

        ZoneRegion polygon = pocket.toPolygonRegion();
        check(polygon.shape() == ZoneRegion.Shape.POLYGON, "Approximation must be a polygon");
        check(polygon.containsHorizontal(DIM, new BlockPos(10, 70, 20)), "Polygon must contain center");
        check(!polygon.containsHorizontal(DIM, new BlockPos(30, 70, 20)), "Polygon must reject distant point");
    }

    private static void testVerticalBoundsIsolation() {
        DynamicRaidHazards.ExposureZone surfacePocket = DynamicRaidHazards.ExposureZone.radiationPocket(
                "rad_surface", DIM, "b", 10, 20, 14, 68, 80, InfectionTier.TIER_1);
        check(surfacePocket.hasVerticalBounds(), "Bounded pocket must advertise vertical bounds");
        check(surfacePocket.contains(DIM, 10.5D, 72.0D, 20.5D), "Surface player inside pocket must match");
        check(!surfacePocket.contains(DIM, 10.5D, 56.0D, 20.5D),
                "Underground lab player beneath surface pocket must not match");
        check(!surfacePocket.contains(DIM, 10.5D, 92.0D, 20.5D),
                "Player far above surface pocket must not match");
        check(surfacePocket.distanceWithin(DIM, 26.5D, 72.0D, 20.5D, 6.0D) == 2.0D,
                "Surface approach must report horizontal edge distance");
        check(!Double.isFinite(surfacePocket.distanceWithin(DIM, 10.5D, 56.0D, 20.5D, 6.0D)),
                "Underground player must never receive dosimeter warning from surface pocket");
    }

    private static void testPocketFootprintBuildingExclusion() {
        AnomalyZoneSpawner.PocketVerticalBounds open = AnomalyZoneSpawner.evaluatePocketFootprint(
                (x, z) -> new AnomalyZoneSpawner.PocketColumnSample(70 + (x > 0 ? 3 : 0),
                        AnomalyZoneSpawner.PocketColumnKind.NATURAL_GROUND),
                0, 0, 14);
        check(open != null, "Open natural ground must be accepted");
        check(open.minY() == 70 - DynamicRaidHazards.SURFACE_BELOW_PAD
                        && open.maxY() == 73 + DynamicRaidHazards.SURFACE_ABOVE_PAD,
                "Vertical bounds must wrap sampled surface range cleanly");

        // Bus-stop roof touching the edge of the pocket must reject the candidate.
        AnomalyZoneSpawner.PocketVerticalBounds roofAtEdge = AnomalyZoneSpawner.evaluatePocketFootprint(
                (x, z) -> (x >= 10 && Math.abs(z) <= 4)
                        ? new AnomalyZoneSpawner.PocketColumnSample(74, AnomalyZoneSpawner.PocketColumnKind.BUILDING_OR_ROOF)
                        : new AnomalyZoneSpawner.PocketColumnSample(70, AnomalyZoneSpawner.PocketColumnKind.NATURAL_GROUND),
                0, 0, 14);
        check(roofAtEdge == null, "Building or roof inside pocket footprint must be rejected");

        // Building in the 2-block outer clearance ring must also be rejected.
        AnomalyZoneSpawner.PocketVerticalBounds wallNearEdge = AnomalyZoneSpawner.evaluatePocketFootprint(
                (x, z) -> (x >= 15)
                        ? new AnomalyZoneSpawner.PocketColumnSample(72, AnomalyZoneSpawner.PocketColumnKind.BUILDING_OR_ROOF)
                        : new AnomalyZoneSpawner.PocketColumnSample(70, AnomalyZoneSpawner.PocketColumnKind.NATURAL_GROUND),
                0, 0, 14);
        check(wallNearEdge == null, "Building in outer clearance ring must be rejected");

        // Open water inside the footprint must be rejected.
        AnomalyZoneSpawner.PocketVerticalBounds pond = AnomalyZoneSpawner.evaluatePocketFootprint(
                (x, z) -> (x * x + z * z >= 36 && x > 0)
                        ? new AnomalyZoneSpawner.PocketColumnSample(63, AnomalyZoneSpawner.PocketColumnKind.FLUID)
                        : new AnomalyZoneSpawner.PocketColumnSample(70, AnomalyZoneSpawner.PocketColumnKind.NATURAL_GROUND),
                0, 0, 14);
        check(pond == null, "Water inside pocket footprint must be rejected");

        // Steep cliff (> 10 blocks elevation drop) must be rejected.
        AnomalyZoneSpawner.PocketVerticalBounds cliff = AnomalyZoneSpawner.evaluatePocketFootprint(
                (x, z) -> new AnomalyZoneSpawner.PocketColumnSample(x > 4 ? 84 : 70,
                        AnomalyZoneSpawner.PocketColumnKind.NATURAL_GROUND),
                0, 0, 14);
        check(cliff == null, "Steep cliff inside pocket must be rejected");

        check(AnomalyZoneSpawner.isManMadeBlockId("framedblocks:framed_slab"), "FramedBlocks must count as man-made");
        check(AnomalyZoneSpawner.isManMadeBlockId("zcraft_decorations:concrete_barrier"), "ZCraft props must count as man-made");
        check(AnomalyZoneSpawner.isManMadeBlockId("raidpack:bunker_cable"), "RaidPack cables must count as man-made");
        check(AnomalyZoneSpawner.isManMadeBlockId("minecraft:gray_concrete"), "Concrete must count as man-made");
        check(AnomalyZoneSpawner.isManMadeBlockId("minecraft:cobblestone"), "Cobblestone platforms must count as man-made");
        check(AnomalyZoneSpawner.isManMadeBlockId("minecraft:snow_block"), "Retextured asphalt (snow_block) must count as man-made");
        check(AnomalyZoneSpawner.isManMadeBlockId("minecraft:clay"), "Retextured wet concrete (clay) must count as man-made");
        check(!AnomalyZoneSpawner.isManMadeBlockId("minecraft:grass_block"), "Grass must remain natural");
        check(!AnomalyZoneSpawner.isManMadeBlockId("minecraft:podzol"), "Podzol must remain natural");
        check(!AnomalyZoneSpawner.isManMadeBlockId("minecraft:gravel"), "Gravel must remain natural");
    }

    private static void testPacketRoundTrip() {
        List<DynamicExposureSyncPacket.Entry> entries = List.of(
                new DynamicExposureSyncPacket.Entry("radiation", "", DIM, -4200, 2200, 16, 66, 79, InfectionTier.TIER_2.ordinal()),
                new DynamicExposureSyncPacket.Entry("bio", "kissel", DIM, -4100, 2300, 12, 62, 74, InfectionTier.TIER_1.ordinal()),
                new DynamicExposureSyncPacket.Entry("thermal", "lighter", DIM, -4300, 2100, 10, InfectionTier.TIER_2.ordinal()));
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            DynamicExposureSyncPacket.encode(new DynamicExposureSyncPacket(entries), buffer);
            DynamicExposureSyncPacket decoded = DynamicExposureSyncPacket.decode(buffer);
            check(decoded.entries().equals(entries), "Dynamic exposure packet round-trip mismatch");
            check(!buffer.isReadable(), "Packet buffer must be completely consumed");
        } finally {
            buffer.release();
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
