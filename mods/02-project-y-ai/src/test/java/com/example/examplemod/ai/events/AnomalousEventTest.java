package com.example.examplemod.ai.events;

import com.example.examplemod.anomalies.AnomalyType;
import com.example.examplemod.anomalies.AnomalyContact;
import com.example.examplemod.content.ArtefactCatalog;
import com.example.examplemod.infection.InfectionChannel;
import com.example.examplemod.infection.InfectionType;
import com.example.examplemod.world.RaidLocations;
import com.example.examplemod.world.RaidTier;

import java.util.Arrays;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Gameplay state and actual fractional contamination math, without a world or client. */
public final class AnomalousEventTest {
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    public static void main(String[] args) {
        Vec3 riftPoint = new Vec3(10.5, 64, 16.5);
        BlockPos riftMin = BlockPos.containing(riftPoint).offset(-2, 0, -2);
        for (AnomalyType type : AnomalyType.values()) {
            var field = AnomalousEventRules.riftAnomaly("test", "minecraft:overworld", riftPoint, type);
            check(field.type() == type && field.region().type().equals("anomaly_" + type.id()),
                    "rift creates the rolled anomaly type " + type.id());
            check(field.region().sizeX() == 6 && field.region().sizeZ() == 6 && field.region().sizeY() == 4,
                    "rift anomaly field is twice the usual size for " + type.id());
            check(field.region().min().equals(riftMin)
                            && field.center().equals(new Vec3(riftMin.getX() + 3.0,
                            riftMin.getY() + 2.0, riftMin.getZ() + 3.0)),
                    "rift anomaly has doubled ground-level field geometry for " + type.id());
            check(!AnomalyContact.horizontal(10.5, 10.5, field.center().x, field.center().z, 3.0, 3.0, .95),
                    "a field six blocks from the installation leaves the installation outside contact");
        }
        var rift = new AnomalousEventRules.Rift();
        check(!rift.claim() && !rift.start(0, false), "guarded device cannot start or pay out");
        check(!rift.waveDue(100000, true) && !rift.complete(100000), "idle event never advances itself");
        check(rift.start(100, true) && !rift.start(101, true), "cleared installation starts once");
        check(rift.progress(100) == 0 && rift.progress(109) == 0 && rift.progress(130) == 1,
                "progress moves exactly one percent per second");
        long first = 100 + AnomalousEventRules.RIFT_WAVE_FIRST;
        check(!rift.waveDue(first - 1, true) && rift.waveDue(first, true), "first wave strikes 20 seconds into the run");
        // A failed world placement does not call waveSpawned: no wave or reward is skipped.
        check(rift.waveDue(first + 100, true) && rift.waves() == 0, "placement failure stays retryable");
        rift.waveSpawned();
        check(!rift.waveDue(first + 100000, false), "living mutants block the next wave");
        long second = 100 + AnomalousEventRules.RIFT_WAVE_FIRST + AnomalousEventRules.RIFT_WAVE_SPACING;
        check(!rift.waveDue(second - 1, true) && rift.waveDue(second, true), "second wave has its own slot in the run");
        rift.waveSpawned();
        check(!rift.waveDue(second + 100000, true), "exactly two waves");
        long finish = 100 + AnomalousEventRules.RIFT_STABILIZATION_TICKS;
        check(!rift.complete(finish - 1) && rift.complete(finish), "stabilization finishes after exactly 100 seconds");
        check(!rift.complete(finish + 1) && rift.progress(finish) == 100, "the monitor reads 100 and completion fires once");
        check(rift.waves() == 2, "both waves count toward the run");
        check(rift.claim() && !rift.claim(), "reward cannot be claimed twice");
        check(AnomalousEventRules.unstableRaidTier(RaidLocations.AGROPROM) == RaidTier.SOUTH
                        && AnomalousEventRules.unstableRaidTier(RaidLocations.SVALKA) == RaidTier.MIDDLE
                        && AnomalousEventRules.unstableRaidTier(RaidLocations.DARK_VALLEY) == RaidTier.MIDDLE
                        && AnomalousEventRules.unstableRaidTier(RaidLocations.CORDON) == RaidTier.SOUTH,
                "unstable case uses the raid destination's tier, with T1 for unassigned locations");
        check(Arrays.equals(unstableRewardCounts(RaidTier.SOUTH), new int[]{94, 5, 1, 0}),
                "T1 is mostly common with scarce upgrades and no epic");
        check(Arrays.equals(unstableRewardCounts(RaidTier.MIDDLE), new int[]{30, 45, 22, 3}),
                "T2 increases the chances of better artefacts");
        check(AnomalousEventRules.UNSTABLE_ARTEFACTS == 3
                && AnomalousEventRules.UNSTABLE_ARTEFACTS <= AnomalousEventRules.CASE_SLOTS,
                "damaged case holds three artefacts");
        var denseField = AnomalousEventRules.anomalyField(42L);
        check(denseField.size() == AnomalousEventRules.ANOMALY_FIELD_COUNT,
                "the unstable case gets a full dense field");
        java.util.EnumSet<AnomalyType> fieldTypes = java.util.EnumSet.noneOf(AnomalyType.class);
        for (int i = 0; i < denseField.size(); i++) {
            var spot = denseField.get(i);
            double radius = Math.hypot(spot.x(), spot.z());
            check(radius >= AnomalousEventRules.ANOMALY_CLEARING_RADIUS
                            && radius <= AnomalousEventRules.ANOMALY_FIELD_RADIUS,
                    "dense field spots keep the center clearing and stay inside the outer radius");
            fieldTypes.add(spot.type());
            for (int j = 0; j < i; j++) {
                var other = denseField.get(j);
                check(Math.hypot(spot.x() - other.x(), spot.z() - other.z())
                                >= AnomalousEventRules.ANOMALY_MIN_SEPARATION,
                        "dense field spots keep their spacing");
            }
        }
        check(fieldTypes.size() >= 4, "dense field mixes several anomaly types");
        check(!fieldTypes.contains(AnomalyType.BLACKHOLE),
                "dense field leaves black holes outside the case approach");
        check(AnomalousEventRules.ANOMALY_MIN_PLACED > 4
                        && AnomalousEventRules.ANOMALY_MIN_PLACED * 2 >= AnomalousEventRules.ANOMALY_FIELD_COUNT,
                "world placement must retain most of the dense field");
        check(AnomalousEventRules.anomalyField(42L).equals(denseField)
                        && !AnomalousEventRules.anomalyField(43L).equals(denseField),
                "dense field layout is deterministic but varies by seed");
        check(AnomalousEventRules.RIFT_ARTEFACTS == 3
                        && AnomalousEventRules.RIFT_ARTEFACTS <= AnomalousEventRules.CASE_SLOTS,
                "rift case holds three artefacts");
        check(AnomalousEventRules.riftRewardTier(1) == ArtefactCatalog.Tier.COMMON,
                "the first-location rift pays common artefacts");
        check(AnomalousEventRules.riftRewardTier(2) == ArtefactCatalog.Tier.UNCOMMON,
                "the second-location rift pays uncommon artefacts");
        check(AnomalousEventRules.riftRewardTier(3) == ArtefactCatalog.Tier.UNCOMMON,
                "higher-level locations keep the uncommon rift reward");
        InfectionChannel trace = new InfectionChannel(0, 0);
        for (int tick = 0; tick < AnomalousEventRules.BACKGROUND_INTERVAL; tick++)
            trace = trace.expose(1, 1F / AnomalousEventRules.BACKGROUND_INTERVAL);
        check(trace.level() == 1, "weak background keeps a fractional dose and reaches one unit per four seconds");
        InfectionChannel field = new InfectionChannel(0, 0);
        for (int tick = 0; tick < 20; tick++) {
            field = field.expose(AnomalousEventRules.FIELD_DOSE, 1F / 20);
        }
        check(field.level() == 5, "close radiation is five units per second");
        InfectionChannel dose = new InfectionChannel(0, 0), filtered = dose;
        for (int tick = 0; tick < 20 * 60; tick++) {
            dose = dose.expose(AnomalousEventRules.CARRIED_DOSE, 1F / 20);
            filtered = filtered.expose(AnomalousEventRules.CARRIED_DOSE, .5F / 20);
        }
        check(dose.level() == 600 && filtered.level() == 300, "carried dose and suit filtration retain fractional doses");
        check(dose.advance(InfectionType.RADIATION, 0, 1, 20, 20).level() < dose.level(), "dropping the source allows recovery");
        System.out.println("Anomalous events: guard gate, timed 100-second stabilization, two scheduled waves, "
                + "placement retries, tiered rewards, dense mixed field and fractional radiation passed; no game started.");
    }

    private static int[] unstableRewardCounts(RaidTier raidTier) {
        ArtefactCatalog.Tier[] tiers = ArtefactCatalog.Tier.values();
        int[] counts = new int[tiers.length];
        for (int roll = 0; roll < 100; roll++) {
            counts[AnomalousEventRules.unstableRewardTier(raidTier, roll).ordinal()]++;
        }
        return counts;
    }
}
