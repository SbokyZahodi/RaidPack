package com.raidpack.anomalies;

import com.raidpack.infection.InfectionTier;
import com.raidpack.region.ZoneRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Framework-free persistence and epoch checks for per-boundary raid anomaly layouts. */
public final class RaidAnomalyLayoutStoreTest {
    private static final String DIM = "minecraft:overworld";

    private RaidAnomalyLayoutStoreTest() {
    }

    public static void main(String[] args) {
        testCachingSerialAndSurgeSplit();
        testSaveLoadRoundTrip();
        testInvalidationAndStaleEpoch();
        System.out.println("RaidAnomalyLayoutStoreTest passed.");
    }

    private static void testCachingSerialAndSurgeSplit() {
        RaidAnomalyLayoutStore store = new RaidAnomalyLayoutStore();
        check(store.epoch() == 0L, "Fresh layout store starts at epoch 0");
        check(store.size() == 0, "Fresh layout store starts empty");

        AtomicInteger factoryCalls = new AtomicInteger();
        RaidAnomalyLayoutStore.LayoutFactory factory = (epoch, serial) -> {
            factoryCalls.incrementAndGet();
            return sampleLayout(DIM, "svalka_boundary", epoch, serial, 1);
        };
        RaidAnomalyLayoutStore.RaidLayout first = store.getOrCreate(DIM, "svalka_boundary", factory);
        RaidAnomalyLayoutStore.RaidLayout cached = store.getOrCreate(DIM, "svalka_boundary", factory);
        check(first == cached, "Existing boundary layout must be returned without rerolling");
        check(factoryCalls.get() == 1, "Factory must run once per boundary per epoch");
        check(first.epoch() == 0L && first.serial() == 1L, "First layout gets epoch 0 and serial 1");
        check(store.get(DIM, "svalka_boundary") == first, "Store lookup returns the cached layout");
        check(store.size() == 1, "Store tracks one layout");

        RaidAnomalyLayoutStore.RaidLayout second = store.getOrCreate(DIM, "agroprom_boundary",
                (epoch, serial) -> sampleLayout(DIM, "agroprom_boundary", epoch, serial, 2));
        check(second.serial() == 2L, "Second boundary must get the next serial");
        check(store.size() == 2, "Store tracks both layouts");

        check(first.clusters(false).size() == 1 && first.clusters(true).size() == 2,
                "Surge must extend base clusters without losing regular ones");
        check(first.pockets(false).size() == 1 && first.pockets(true).size() == 2,
                "Surge must extend base radiation pockets");
        check(first.singles(false).size() == 1 && first.singles(true).size() == 2,
                "Surge must extend base wandering anomalies");
        check(first.clusters(true).get(0) == first.clusters(false).get(0),
                "Base cluster entries must keep their order before surge entries");
    }

    private static void testSaveLoadRoundTrip() {
        RaidAnomalyLayoutStore store = new RaidAnomalyLayoutStore();
        RaidAnomalyLayoutStore.RaidLayout original = store.getOrCreate(DIM, "svalka_boundary",
                (epoch, serial) -> sampleLayout(DIM, "svalka_boundary", epoch, serial, 1));

        CompoundTag tag = store.save(new CompoundTag());
        RaidAnomalyLayoutStore loaded = RaidAnomalyLayoutStore.load(tag);
        check(loaded.epoch() == store.epoch(), "Epoch must survive save/load");
        check(loaded.size() == 1, "Layout count must survive save/load");

        RaidAnomalyLayoutStore.RaidLayout restored = loaded.get(DIM, "svalka_boundary");
        check(restored != null, "Saved layout must be found after load");
        check(restored.serial() == original.serial() && restored.epoch() == original.epoch(),
                "Layout epoch and serial must survive save/load");
        check(restored.clusters(false).size() == 1 && restored.clusters(true).size() == 2,
                "Cluster split must survive save/load");
        check(restored.pockets(false).size() == 1 && restored.pockets(true).size() == 2,
                "Pocket split must survive save/load");
        check(restored.singles(false).size() == 1 && restored.singles(true).size() == 2,
                "Single split must survive save/load");

        RaidAnomalyLayoutStore.ClusterPlan cluster = restored.clusters(false).get(0);
        check(cluster.zone().cluster() && cluster.zone().anomalyType() == AnomalyType.ELECTRA,
                "Cluster zone keeps its anomaly type after load");
        check(cluster.zone().radius() == 12 && cluster.zone().centerX() == 100 && cluster.zone().centerZ() == -200,
                "Cluster zone geometry must survive save/load");
        check(cluster.zone().minY() == 68 && cluster.zone().maxY() == 79,
                "Cluster vertical bounds must survive save/load");
        check(cluster.zone().tier() == InfectionTier.TIER_2, "Cluster tier must survive save/load");
        DynamicRaidHazards.ExposureZone basePocket = restored.pockets(false).get(0);
        check(basePocket.minY() == 66 && basePocket.maxY() == 78,
                "Radiation pocket vertical bounds must survive save/load");
        check(cluster.fields().size() == 1, "Cluster fields must survive save/load");
        RaidAnomalyLayoutStore.FieldPlan field = cluster.fields().get(0);
        check(field.type() == AnomalyType.KISSEL && field.tier() == InfectionTier.TIER_1 && field.clustered(),
                "Clustered field plan metadata must survive save/load");
        check(field.region().id().equals("field_base") && field.region().type().equals("anomaly_kissel")
                        && field.region().dimensionId().equals(DIM),
                "Field region identity must survive save/load");
        check(field.region().min().equals(new BlockPos(-4, 70, -6))
                        && field.region().max().equals(new BlockPos(0, 73, -2)),
                "Field region bounds must survive save/load");
        RaidAnomalyLayoutStore.FieldPlan surgeSingle = restored.singles(true).get(1);
        check(surgeSingle.type() == AnomalyType.LIGHTER && !surgeSingle.clustered(),
                "Surge wandering plan metadata must survive save/load");

        RaidAnomalyLayoutStore.RaidLayout next = loaded.getOrCreate(DIM, "new_boundary",
                (epoch, serial) -> sampleLayout(DIM, "new_boundary", epoch, serial, 9));
        check(next.serial() == 2L, "Loaded nextSerial must prevent reusing existing serials");
    }

    private static void testInvalidationAndStaleEpoch() {
        RaidAnomalyLayoutStore store = new RaidAnomalyLayoutStore();
        RaidAnomalyLayoutStore.RaidLayout oldLayout = store.getOrCreate(DIM, "svalka_boundary",
                (epoch, serial) -> sampleLayout(DIM, "svalka_boundary", epoch, serial, 1));
        CompoundTag oldSnapshot = store.save(new CompoundTag());

        store.invalidateAll();
        check(store.epoch() == 1L, "Invalidation must advance the blowout epoch");
        check(store.size() == 0, "Invalidation must drop cached layouts");
        check(store.get(DIM, "svalka_boundary") == null, "Old boundary layout must not be served after invalidation");

        AtomicInteger calls = new AtomicInteger();
        RaidAnomalyLayoutStore.RaidLayout fresh = store.getOrCreate(DIM, "svalka_boundary", (epoch, serial) -> {
            calls.incrementAndGet();
            return sampleLayout(DIM, "svalka_boundary", epoch, serial, 3);
        });
        check(calls.get() == 1, "New epoch must invoke the layout factory again");
        check(fresh.epoch() == 1L && fresh.serial() == 2L,
                "New epoch layout gets current epoch and a fresh serial");
        check(oldLayout.epoch() == 0L, "Previously returned layout snapshot stays immutable");

        CompoundTag staleSnapshot = oldSnapshot.copy();
        staleSnapshot.putLong("epoch", 1L);
        RaidAnomalyLayoutStore staleLoaded = RaidAnomalyLayoutStore.load(staleSnapshot);
        check(staleLoaded.epoch() == 1L, "Epoch key is read from saved data");
        check(staleLoaded.size() == 0 && staleLoaded.get(DIM, "svalka_boundary") == null,
                "Layout entries from an older epoch must be ignored on load");

        CompoundTag legacySnapshot = oldSnapshot.copy();
        legacySnapshot.remove("schemaVersion");
        RaidAnomalyLayoutStore legacyLoaded = RaidAnomalyLayoutStore.load(legacySnapshot);
        check(legacyLoaded.size() == 0 && legacyLoaded.get(DIM, "svalka_boundary") == null,
                "Legacy schema layouts must be dropped so pockets reroll clear of buildings");
        check(legacyLoaded.epoch() == 0L, "Legacy schema reset must preserve blowout epoch");
    }

    private static RaidAnomalyLayoutStore.RaidLayout sampleLayout(String dimensionId, String boundaryId,
                                                                  long epoch, long serial, int seed) {
        DynamicRaidHazards.ExposureZone baseClusterZone = DynamicRaidHazards.ExposureZone.cluster(
                "cluster_base_" + seed, dimensionId, boundaryId, 100, -200, 12, 68, 79,
                AnomalyType.ELECTRA, InfectionTier.TIER_2);
        DynamicRaidHazards.ExposureZone surgeClusterZone = DynamicRaidHazards.ExposureZone.cluster(
                "cluster_surge_" + seed, dimensionId, boundaryId, 300, -400, 10, 62, 74,
                AnomalyType.STEAM, InfectionTier.TIER_1);
        RaidAnomalyLayoutStore.FieldPlan baseField = new RaidAnomalyLayoutStore.FieldPlan(
                AnomalyType.KISSEL, InfectionTier.TIER_1,
                new ZoneRegion("field_base", "anomaly_kissel", dimensionId,
                        new BlockPos(-4, 70, -6), new BlockPos(0, 73, -2)), true);
        RaidAnomalyLayoutStore.FieldPlan surgeField = new RaidAnomalyLayoutStore.FieldPlan(
                AnomalyType.LIGHTER, InfectionTier.DEFAULT,
                new ZoneRegion("field_surge", "anomaly_lighter", dimensionId,
                        new BlockPos(290, 64, -410), new BlockPos(292, 67, -408)), true);
        RaidAnomalyLayoutStore.FieldPlan baseSingle = new RaidAnomalyLayoutStore.FieldPlan(
                AnomalyType.ELECTRA, InfectionTier.DEFAULT,
                new ZoneRegion("single_base_" + seed, "anomaly_electra", dimensionId,
                        new BlockPos(10, 70, 20), new BlockPos(12, 73, 22)), false);
        RaidAnomalyLayoutStore.FieldPlan surgeSingle = new RaidAnomalyLayoutStore.FieldPlan(
                AnomalyType.LIGHTER, InfectionTier.DEFAULT,
                new ZoneRegion("single_surge_" + seed, "anomaly_lighter", dimensionId,
                        new BlockPos(40, 70, 50), new BlockPos(42, 73, 52)), false);

        return new RaidAnomalyLayoutStore.RaidLayout(
                dimensionId, boundaryId, epoch, serial,
                List.of(new RaidAnomalyLayoutStore.ClusterPlan(baseClusterZone, List.of(baseField))),
                List.of(new RaidAnomalyLayoutStore.ClusterPlan(surgeClusterZone, List.of(surgeField))),
                List.of(DynamicRaidHazards.ExposureZone.radiationPocket(
                        "pocket_base_" + seed, dimensionId, boundaryId, 50, 60, 14, 66, 78, InfectionTier.TIER_1)),
                List.of(DynamicRaidHazards.ExposureZone.radiationPocket(
                        "pocket_surge_" + seed, dimensionId, boundaryId, 80, 90, 16, 68, 82, InfectionTier.TIER_2)),
                List.of(baseSingle),
                List.of(surgeSingle));
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
