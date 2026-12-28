package com.raidpack.anomalies;

import com.raidpack.armor.ArmorStats;
import com.raidpack.infection.InfectionChannel;
import com.raidpack.infection.InfectionDose;
import com.raidpack.infection.InfectionLevels;
import com.raidpack.infection.InfectionTier;
import com.raidpack.infection.InfectionType;
import com.raidpack.content.LegacyArmorBalance;
import com.raidpack.region.ZoneRegion;
import net.minecraft.core.BlockPos;

import java.util.List;

/** Framework-free regression check for the anomaly contamination balance. */
public final class AnomalyInfectionTest {
    /** Suit ladder used by the per-channel exposure budget checks. */
    private static final String[] LADDER = {"kyrtka", "ao2", "seva", "ao4", "tonga"};

    private AnomalyInfectionTest() {
    }

    public static void main(String[] args) {
        for (AnomalyType type : AnomalyType.values()) {
            if (type.infectionType() == null) {
                throw new AssertionError(type.id() + " has no infection channel");
            }
            if (type.infectionPerTick() != 5) {
                throw new AssertionError(type.id() + " must accumulate at uniform 5/tick (100/s): "
                        + type.infectionPerTick());
            }
        }
        // Thematic pins: acid contaminates bio, heat contaminates thermal.
        if (AnomalyType.KISSEL.infectionType() != InfectionType.BIO) {
            throw new AssertionError("kissel must contaminate bio");
        }
        if (AnomalyType.STEAM.infectionType() != InfectionType.THERMAL
                || AnomalyType.LIGHTER.infectionType() != InfectionType.THERMAL) {
            throw new AssertionError("steam and lighter must contaminate thermal");
        }
        checkTierLadder();
        checkDoseMerge();
        if (AnomalyType.resolve("anomaly_kissel", "anything") != AnomalyType.KISSEL
                || AnomalyType.resolve("anomaly_steam", "anything") != AnomalyType.STEAM) {
            throw new AssertionError("anomaly type resolution broke");
        }
        ZoneRegion zone = ZoneRegion.polygon("anomaly_zone_test", "anomaly_zone_kissel",
                "minecraft:overworld", List.of(
                        new BlockPos(0, 64, 0),
                        new BlockPos(8, 64, 0),
                        new BlockPos(8, 64, 8),
                        new BlockPos(0, 64, 8)));
        if (!zone.containsHorizontal("minecraft:overworld", new BlockPos(4, 70, 4))) {
            throw new AssertionError("anomaly-zone footprint must ignore player height");
        }
        ZoneRegion boundedZone = ZoneRegion.polygon("anomaly_zone_bounded", "anomaly_zone_kissel",
                "minecraft:overworld", new BlockPos(0, 64, 0), new BlockPos(8, 89, 8),
                List.of(new BlockPos(0, 64, 0), new BlockPos(8, 64, 0),
                        new BlockPos(8, 64, 8), new BlockPos(0, 64, 8)));
        if (!boundedZone.contains("minecraft:overworld", new BlockPos(4, 70, 4))
                || boundedZone.contains("minecraft:overworld", new BlockPos(4, 90, 4))) {
            throw new AssertionError("polygon vertical range was not preserved");
        }
        checkHorizontalDistance(zone);
        checkVerticalHazardBounds(zone);
        System.out.println("Anomaly infection table: "
                + AnomalyType.values().length + " types carry contamination.");
    }

    /**
     * Underground BOX zones (such as the Agroprom NII underground lab) must
     * never leak radiation or dosimeter proximity onto the surface above them,
     * while surface POLYGON footprints keep working at any ground height.
     */
    private static void checkVerticalHazardBounds(ZoneRegion polyZone) {
        String dim = "minecraft:overworld";
        // Surface polygon stays horizontal: feet above polygon Y are still inside.
        if (!polyZone.containsHazard(dim, new BlockPos(4, 70, 4))) {
            throw new AssertionError("surface polygon must remain vertically unbounded for hazards");
        }
        if (polyZone.hazardDistanceWithin(dim, 10.5D, 75.0D, 4.5D, 3.0D) != 2.0D) {
            throw new AssertionError("surface polygon proximity must remain horizontal");
        }

        ZoneRegion upperLab = new ZoneRegion("agroprom_nii_lab_rad", "anomaly_zone_electra", dim,
                new BlockPos(-5177, 58, 2335), new BlockPos(-5151, 69, 2377));
        ZoneRegion lowerLab = new ZoneRegion("agroprom_nii_lab_lower_rad", "anomaly_zone_electra", dim,
                new BlockPos(-5316, 48, 2452), new BlockPos(-5170, 62, 2595));

        // Inside the underground lab levels: both containment and proximity trigger.
        if (!upperLab.containsHazard(dim, new BlockPos(-5164, 62, 2355))
                || !lowerLab.containsHazard(dim, new BlockPos(-5250, 49, 2500))) {
            throw new AssertionError("underground lab BOX must contain players inside the lab");
        }
        if (upperLab.hazardDistanceWithin(dim, -5164.0D, 62.0D, 2355.0D, 3.0D) != 0.0D) {
            throw new AssertionError("inside underground BOX must report zero proximity distance");
        }
        double approach = upperLab.hazardDistanceWithin(dim, -5179.0D, 62.0D, 2355.0D, 3.0D);
        if (Math.abs(approach - 2.0D) > 1.0E-6D) {
            throw new AssertionError("horizontal approach inside lab corridor must warn at 2.0m, got " + approach);
        }

        // Directly on the surface above the lab: zero contamination and silent dosimeter.
        if (upperLab.containsHazard(dim, new BlockPos(-5164, 71, 2355))
                || upperLab.containsHazard(dim, new BlockPos(-5164, 70, 2355))
                || lowerLab.containsHazard(dim, new BlockPos(-5250, 71, 2500))) {
            throw new AssertionError("underground lab BOX must never reach surface players");
        }
        if (Double.isFinite(upperLab.hazardDistanceWithin(dim, -5164.0D, 71.0D, 2355.0D, 3.0D))
                || Double.isFinite(lowerLab.hazardDistanceWithin(dim, -5250.0D, 71.0D, 2500.0D, 3.0D))) {
            throw new AssertionError("underground lab BOX must not trigger surface dosimeter");
        }
        // Below the lab floor: also outside.
        if (upperLab.containsHazard(dim, new BlockPos(-5164, 57, 2355))
                || Double.isFinite(upperLab.hazardDistanceWithin(dim, -5164.0D, 57.0D, 2355.0D, 3.0D))) {
            throw new AssertionError("points below underground BOX must be outside");
        }
    }

    private static void checkHorizontalDistance(ZoneRegion polyZone) {
        String dim = "minecraft:overworld";
        // Polygon spans vertex centers (0.5, 0.5) .. (8.5, 8.5).
        if (polyZone.horizontalDistanceWithin(dim, 4.5D, 4.5D, 3.0D) != 0.0D) {
            throw new AssertionError("inside polygon must have zero distance");
        }
        double polyNear = polyZone.horizontalDistanceWithin(dim, 10.5D, 4.5D, 3.0D);
        if (Math.abs(polyNear - 2.0D) > 1.0E-6D) {
            throw new AssertionError("expected 2.0 blocks outside polygon edge, got " + polyNear);
        }
        double polyDiag = polyZone.horizontalDistanceWithin(dim, 9.5D, 9.5D, 3.0D);
        if (Math.abs(polyDiag - Math.sqrt(2.0D)) > 1.0E-6D) {
            throw new AssertionError("expected sqrt(2) outside polygon corner, got " + polyDiag);
        }
        if (Double.isFinite(polyZone.horizontalDistanceWithin(dim, 12.0D, 4.5D, 3.0D))) {
            throw new AssertionError("point beyond maxDistance must return infinity");
        }
        if (Double.isFinite(polyZone.horizontalDistanceWithin("minecraft:the_nether", 4.5D, 4.5D, 3.0D))) {
            throw new AssertionError("other dimension must return infinity");
        }

        ZoneRegion boxZone = new ZoneRegion("box_zone", "anomaly_zone_electra", dim,
                new BlockPos(10, 64, 20), new BlockPos(14, 70, 24));
        if (boxZone.horizontalDistanceWithin(dim, 12.5D, 22.5D, 3.0D) != 0.0D) {
            throw new AssertionError("inside box must have zero distance");
        }
        double boxNear = boxZone.horizontalDistanceWithin(dim, 17.0D, 22.0D, 3.0D);
        if (Math.abs(boxNear - 2.0D) > 1.0E-6D) {
            throw new AssertionError("expected 2.0 blocks outside box max+1 edge, got " + boxNear);
        }
        if (Double.isFinite(boxZone.horizontalDistanceWithin(dim, 18.5D, 22.0D, 3.0D))) {
            throw new AssertionError("point beyond box maxDistance must return infinity");
        }

        ZoneRegion chunkZone = ZoneRegion.chunks("chunk_zone", "anomaly_zone_kissel", dim,
                new BlockPos(0, 64, 0), new BlockPos(15, 70, 15),
                java.util.Set.of(net.minecraft.world.level.ChunkPos.asLong(0, 0)));
        if (chunkZone.horizontalDistanceWithin(dim, 8.0D, 8.0D, 3.0D) != 0.0D) {
            throw new AssertionError("inside chunk zone must have zero distance");
        }
        double chunkNear = chunkZone.horizontalDistanceWithin(dim, 18.5D, 8.0D, 3.0D);
        if (Math.abs(chunkNear - 2.5D) > 1.0E-6D) {
            throw new AssertionError("expected 2.5 blocks outside chunk edge, got " + chunkNear);
        }
        if (Double.isFinite(chunkZone.horizontalDistanceWithin(dim, 20.0D, 8.0D, 3.0D))) {
            throw new AssertionError("point beyond chunk maxDistance must return infinity");
        }
    }

    /**
     * Tier 1 fields hurt a rookie within seconds, but every suit level at or
     * above the tier shows exactly zero dose. Stricter tiers reopen the leak
     * for suits that only reach lower levels; below the threshold the old
     * strict "better suit, smaller dose" ladder still holds.
     */
    private static void checkTierLadder() {
        for (AnomalyType anomaly : AnomalyType.values()) {
            // Three seconds in a tier-1 field (100/s base) must still hurt a rookie in a starting jacket.
            if (anomaly.infectionPerTick() == 5
                    && doseAfter(anomaly, "kyrtka", 60, InfectionTier.DEFAULT)
                    < InfectionLevels.DAMAGE_THRESHOLD) {
                throw new AssertionError(anomaly.id() + ": short-entry budget is wrong");
            }
            for (InfectionTier tier : InfectionTier.values()) {
                checkLadder(anomaly, tier);
            }
        }
        // Full 100/s base on all tiers with sqrt near-threshold curve on T1-T3 and linear on T4.
        checkZoneRate(ArmorStats.none(), InfectionType.RADIATION, InfectionTier.TIER_1, 20, 100);
        checkZoneRate(ArmorStats.none(), InfectionType.RADIATION, InfectionTier.TIER_2, 20, 100);
        checkZoneRate(ArmorStats.none(), InfectionType.RADIATION, InfectionTier.TIER_3, 20, 100);
        checkZoneRate(ArmorStats.none(), InfectionType.RADIATION, InfectionTier.TIER_4, 20, 100);
        ArmorStats midT1 = new ArmorStats(500, 0.0F, 0.0F, 0.20F, 0.0F, 0.0F, 0.0F);
        checkZoneRate(midT1, InfectionType.BIO, InfectionTier.TIER_1, 200, 577);               // 57.7/s * 10s
        ArmorStats nearThreshold = new ArmorStats(500, 0.0F, 0.0F, 0.25F, 0.50F, 0.85F, 0.95F);
        checkZoneRate(nearThreshold, InfectionType.BIO, InfectionTier.TIER_1, 200, 408);       // 40.8/s * 10s
        checkZoneRate(nearThreshold, InfectionType.THERMAL, InfectionTier.TIER_2, 200, 408);   // 40.8/s * 10s
        checkZoneRate(nearThreshold, InfectionType.RADIATION, InfectionTier.TIER_3, 200, 235); // 23.6/s * 10s
        checkZoneRate(nearThreshold, InfectionType.PSI, InfectionTier.TIER_4, 200, 50);        // 5.0/s * 10s
        // Original ranks stay fixed: Experienced SEVA reaches bio level 2
        // and thermal level 1. Veteran Tonga reaches bio level 3 and thermal
        // level 2. Thresholds, not raw fractions, gate the dose.
        if (doseAfter(AnomalyType.KISSEL, "ao2", 200, InfectionTier.DEFAULT) != 0
                || doseAfter(AnomalyType.KISSEL, "ao2", 200, InfectionTier.TIER_2) == 0
                || doseAfter(AnomalyType.KISSEL, "ao3", 200, InfectionTier.TIER_2) != 0
                || doseAfter(AnomalyType.KISSEL, "seva", 200, InfectionTier.TIER_2) != 0
                || doseAfter(AnomalyType.KISSEL, "seva", 200, InfectionTier.TIER_3) == 0
                || doseAfter(AnomalyType.STEAM, "seva", 200, InfectionTier.TIER_1) != 0
                || doseAfter(AnomalyType.STEAM, "seva", 200, InfectionTier.TIER_2) == 0
                || doseAfter(AnomalyType.KISSEL, "seva", 200, InfectionTier.TIER_4) == 0
                || doseAfter(AnomalyType.KISSEL, "seva", 200, InfectionTier.DEFAULT) != 0
                || doseAfter(AnomalyType.KISSEL, "tonga", 200, InfectionTier.TIER_3) != 0
                || doseAfter(AnomalyType.KISSEL, "tonga", 200, InfectionTier.TIER_4) == 0
                || doseAfter(AnomalyType.STEAM, "tonga", 200, InfectionTier.TIER_3) == 0) {
            throw new AssertionError("tier thresholds must gate protection levels");
        }
    }

    /** Neutralized suits must be immune; below-threshold suits stay ordered. */
    private static void checkLadder(AnomalyType anomaly, InfectionTier tier) {
        int previous = Integer.MAX_VALUE;
        for (String suit : LADDER) {
            ArmorStats stats = LegacyArmorBalance.definition(suit).stats();
            int dose = doseAfter(anomaly, suit, 200, tier);
            boolean neutralized = stats.neutralizes(anomaly.infectionType(), tier);
            if (neutralized && dose != 0) {
                throw new AssertionError(anomaly.id() + "/" + suit + " at " + tier
                        + ": a sealed suit must show no dose");
            }
            if (!neutralized && dose == 0) {
                throw new AssertionError(anomaly.id() + "/" + suit + " at " + tier
                        + ": an unsealed suit must leak");
            }
            if (!neutralized) {
                if (previous != Integer.MAX_VALUE && previous <= dose) {
                    throw new AssertionError(anomaly.id() + " at " + tier
                            + ": suit progression broke after " + suit);
                }
                previous = dose;
            }
        }
    }

    /** Overlapping same-channel sources keep the strongest pressure and tier. */
    private static void checkDoseMerge() {
        InfectionDose weak = InfectionDose.of(3);
        InfectionDose strong = InfectionDose.of(5);
        InfectionDose strict = new InfectionDose(5, InfectionTier.TIER_3);
        if (!strong.merge(strict).equals(strict)
                || !strong.merge(weak).equals(strong)
                || !weak.merge(strong).equals(strong)) {
            throw new AssertionError("dose merge must keep the dominant pressure");
        }
        if (InfectionDose.of(5).merge(null) == null
                || InfectionTier.max(InfectionTier.TIER_2, null) != InfectionTier.TIER_2
                || InfectionTier.max(InfectionTier.TIER_2, InfectionTier.TIER_3) != InfectionTier.TIER_3) {
            throw new AssertionError("tier merge helpers broke");
        }
    }

    private static void checkZoneRate(ArmorStats stats, InfectionType channel, InfectionTier tier,
                                      int ticks, int expectedDose) {
        float multiplier = stats.infectionLeakMultiplier(channel, tier);
        int rate = stats.neutralizes(channel, tier) ? 0 : 5;
        InfectionChannel state = new InfectionChannel(0, 0);
        for (int tick = 4; tick <= ticks; tick += 4) {
            state = state.advance(channel, rate, multiplier, 4, tick);
        }
        if (state.level() != expectedDose) {
            throw new AssertionError(channel + "/" + tier + " over " + ticks
                    + " ticks: expected " + expectedDose + ", got " + state.level());
        }
    }

    private static int doseAfter(AnomalyType anomaly, String suit, int ticks, InfectionTier tier) {
        ArmorStats stats = LegacyArmorBalance.definition(suit).stats();
        InfectionType channel = anomaly.infectionType();
        float multiplier = stats.infectionLeakMultiplier(channel, tier);
        int rate = stats.neutralizes(channel, tier) ? 0 : anomaly.infectionPerTick();
        InfectionChannel state = new InfectionChannel(0, 0);
        for (int tick = 4; tick <= ticks; tick += 4) {
            state = state.advance(channel, rate, multiplier, 4, tick);
        }
        return state.level();
    }
}
