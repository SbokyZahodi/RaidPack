package com.raidpack.ai.events;

import com.raidpack.anomalies.AnomalyType;
import com.raidpack.anomalies.AnomalyContact;
import com.raidpack.armor.ArmorStats;
import com.raidpack.content.ArtefactCatalog;
import com.raidpack.infection.InfectionChannel;
import com.raidpack.infection.InfectionTier;
import com.raidpack.infection.InfectionType;
import com.raidpack.world.RaidLocations;
import com.raidpack.world.RaidTier;

import java.util.Arrays;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Gameplay state and actual fractional contamination math, without a world or client. */
public final class AnomalousEventTest {
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    public static void main(String[] args) {
        Vec3 riftPoint = new Vec3(10.5, 64, 20.5);
        BlockPos riftMin = BlockPos.containing(riftPoint).offset(-5, 0, -5);
        for (AnomalyType type : AnomalyType.values()) {
            var field = AnomalousEventRules.riftAnomaly("test", "minecraft:overworld", riftPoint, type);
            check(field.type() == type && field.region().type().equals("anomaly_" + type.id()),
                    "rift creates the rolled anomaly type " + type.id());
            check(field.region().sizeX() == 12 && field.region().sizeZ() == 12 && field.region().sizeY() == 8,
                    "rift anomaly field is four times the usual size for " + type.id());
            check(field.region().min().equals(riftMin)
                            && field.center().equals(new Vec3(riftMin.getX() + 6.0,
                            riftMin.getY() + 4.0, riftMin.getZ() + 6.0)),
                    "rift anomaly has quadrupled ground-level field geometry for " + type.id());
            check(!AnomalyContact.horizontal(10.5, 10.5, field.center().x, field.center().z, 6.0, 6.0, .95),
                    "a field ten blocks from the installation leaves the installation outside contact");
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
        // Leaving an active installation undefended lets mutants destroy it and forfeit the reward.
        var abandoned = new AnomalousEventRules.Rift();
        check(!abandoned.abandonTick(100, false) && !abandoned.abandoned(), "idle device is never destroyed for leaving");
        check(abandoned.start(200, true), "second rift starts");
        check(!abandoned.abandonTick(220, false) && abandoned.abandoned(), "leaving starts the abandon grace timer");
        check(!abandoned.abandonTick(220 + AnomalousEventRules.RIFT_ABANDON_TICKS - 1, false), "grace timer has not expired yet");
        check(!abandoned.abandonTick(230, true) && !abandoned.abandoned(), "returning resets the abandon grace timer");
        check(!abandoned.abandonTick(300, false) && abandoned.abandoned(), "leaving again starts a fresh grace timer");
        check(abandoned.abandonTick(300 + AnomalousEventRules.RIFT_ABANDON_TICKS, false) && abandoned.destroyed(),
                "staying away past the grace timer destroys the installation");
        check(!abandoned.abandoned() && !abandoned.complete(100000) && !abandoned.claim()
                        && !abandoned.waveDue(100000, true) && abandoned.progress(100000) == 0,
                "destroyed installation cannot finish, spawn waves, advance progress or pay out");
        check(!abandoned.start(200000, true), "destroyed installation cannot be restarted");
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
        long rareT2Count = ArtefactCatalog.lootEntries().stream()
                .filter(e -> e.profile().tier() == AnomalousEventRules.RARE_PACK_TIER
                        && e.tier() == ArtefactCatalog.Tier.RARE)
                .count();
        check(rareT2Count >= AnomalousEventRules.RARE_PACK_ARTEFACTS,
                "rare T2 artefact pool has enough distinct entries for the barter pack");
        check(AnomalousEventRules.rarePackBrightness(0) == 3
                        && AnomalousEventRules.rarePackBrightness(74) == 3
                        && AnomalousEventRules.rarePackBrightness(75) == 4
                        && AnomalousEventRules.rarePackBrightness(99) == 4,
                "barter rare pack rolls high brightness 3..4 (75/25)");
        check(AnomalousEventRules.carriedDose(RaidTier.SOUTH) == 10
                        && AnomalousEventRules.carriedDose(RaidTier.MIDDLE) == 20
                        && AnomalousEventRules.carriedDose(null) == 10
                        && AnomalousEventRules.carriedTier(RaidTier.SOUTH) == InfectionTier.TIER_4
                        && AnomalousEventRules.carriedTier(RaidTier.MIDDLE) == InfectionTier.TIER_4,
                "carried unstable radiation doubles on T2 and stays tier 4");
        check(AnomalousEventRules.fieldDose(RaidTier.SOUTH) == 5
                        && AnomalousEventRules.fieldDose(RaidTier.MIDDLE) == 10
                        && AnomalousEventRules.fieldDose(null) == 5
                        && AnomalousEventRules.fieldTier(RaidTier.SOUTH) == InfectionTier.TIER_2
                        && AnomalousEventRules.fieldTier(RaidTier.MIDDLE) == InfectionTier.TIER_3,
                "close unstable field doubles dose and raises protection tier from 2 to 3 on T2");
        check(AnomalousEventRules.backgroundDose(RaidTier.SOUTH) == 1
                        && AnomalousEventRules.backgroundDose(RaidTier.MIDDLE) == 2
                        && AnomalousEventRules.backgroundDose(null) == 1
                        && AnomalousEventRules.backgroundTier(RaidTier.SOUTH) == InfectionTier.TIER_1
                        && AnomalousEventRules.backgroundTier(RaidTier.MIDDLE) == InfectionTier.TIER_2,
                "wide unstable background doubles dose and raises protection tier from 1 to 2 on T2");
        check(AnomalousEventRules.strongerTier(null, RaidTier.SOUTH) == RaidTier.SOUTH
                        && AnomalousEventRules.strongerTier(RaidTier.SOUTH, null) == RaidTier.SOUTH
                        && AnomalousEventRules.strongerTier(RaidTier.SOUTH, RaidTier.MIDDLE) == RaidTier.MIDDLE
                        && AnomalousEventRules.strongerTier(RaidTier.MIDDLE, RaidTier.SOUTH) == RaidTier.MIDDLE,
                "carrying multiple cases always applies the strongest tier");
        ArmorStats sevaLevel = new ArmorStats(550, 0.18F, 0.22F, 0.60F, 0.50F, 0.60F, 0.45F);
        ArmorStats tongaLevel = new ArmorStats(600, 0.22F, 0.24F, 0.90F, 0.80F, 0.90F, 0.65F);
        check(sevaLevel.neutralizes(InfectionType.RADIATION, AnomalousEventRules.fieldTier(RaidTier.SOUTH))
                        && !sevaLevel.neutralizes(InfectionType.RADIATION, AnomalousEventRules.fieldTier(RaidTier.MIDDLE))
                        && tongaLevel.neutralizes(InfectionType.RADIATION, AnomalousEventRules.fieldTier(RaidTier.MIDDLE))
                        && !tongaLevel.neutralizes(InfectionType.RADIATION, AnomalousEventRules.carriedTier(RaidTier.MIDDLE)),
                "60% radiation suit neutralizes T1 close field only; 90% neutralizes T2 close field; neither blocks carried tier 4");
        InfectionChannel trace = new InfectionChannel(0, 0), traceT2 = trace;
        for (int tick = 0; tick < AnomalousEventRules.BACKGROUND_INTERVAL; tick++) {
            trace = trace.expose(AnomalousEventRules.backgroundDose(RaidTier.SOUTH),
                    1F / AnomalousEventRules.BACKGROUND_INTERVAL);
            traceT2 = traceT2.expose(AnomalousEventRules.backgroundDose(RaidTier.MIDDLE),
                    1F / AnomalousEventRules.BACKGROUND_INTERVAL);
        }
        check(trace.level() == 1 && traceT2.level() == 2,
                "weak background keeps fractional doses: 1/4s on T1 and 2/4s on T2");
        InfectionChannel field = new InfectionChannel(0, 0), fieldT2 = field;
        for (int tick = 0; tick < 20; tick++) {
            field = field.expose(AnomalousEventRules.fieldDose(RaidTier.SOUTH), 1F / 20);
            fieldT2 = fieldT2.expose(AnomalousEventRules.fieldDose(RaidTier.MIDDLE), 1F / 20);
        }
        check(field.level() == 5 && fieldT2.level() == 10,
                "close radiation is 5/s on T1 and 10/s on T2");
        InfectionChannel dose = new InfectionChannel(0, 0), filtered = dose, doseT2 = dose, filteredT2 = dose;
        for (int tick = 0; tick < 20 * 60; tick++) {
            dose = dose.expose(AnomalousEventRules.carriedDose(RaidTier.SOUTH), 1F / 20);
            filtered = filtered.expose(AnomalousEventRules.carriedDose(RaidTier.SOUTH), .5F / 20);
            doseT2 = doseT2.expose(AnomalousEventRules.carriedDose(RaidTier.MIDDLE), 1F / 20);
            filteredT2 = filteredT2.expose(AnomalousEventRules.carriedDose(RaidTier.MIDDLE), .25F / 20);
        }
        check(dose.level() == 600 && filtered.level() == 300
                        && doseT2.level() == 1000 && filteredT2.level() == 300,
                "carried dose scales cleanly on T2 while suit filtration preserves fractional doses");
        check(dose.advance(InfectionType.RADIATION, 0, 1, 20, 20).level() < dose.level(), "dropping the source allows recovery");
        System.out.println("Anomalous events: guard gate, timed 100-second stabilization, two scheduled waves, "
                + "placement retries, tiered rewards, tiered radiation, dense mixed field and fractional math passed; no game started.");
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
