package com.raidpack.world;

import com.raidpack.infection.ToxicityRules;

import java.util.EnumMap;
import java.util.Map;
import java.util.Random;

/** Framework-free checks for raid modifiers and temporary tablet contamination protection. */
public final class RaidContentRulesTest {
    private RaidContentRulesTest() {
    }

    public static void main(String[] args) {
        testModifierDistribution();
        testModifierProperties();
        testToxicityAndDetoxRules();
    }

    private static void testModifierDistribution() {
        Random rng = new Random(42L);
        Map<RaidModifier, Integer> counts = new EnumMap<>(RaidModifier.class);
        for (RaidModifier m : RaidModifier.values()) {
            counts.put(m, 0);
        }
        int total = 20_000;
        for (int i = 0; i < total; i++) {
            RaidModifier rolled = RaidModifier.roll(rng::nextInt);
            counts.merge(rolled, 1, Integer::sum);
        }
        int noneCount = counts.get(RaidModifier.NONE);
        if (noneCount < 9_000 || noneCount > 10_200) {
            throw new AssertionError("Expected ~48% NONE raids, got " + noneCount);
        }
        for (RaidModifier m : RaidModifier.values()) {
            if (m == RaidModifier.NONE) {
                continue;
            }
            int c = counts.get(m);
            if (!m.isEnabled()) {
                if (c != 0) {
                    throw new AssertionError("Disabled modifier must never roll: " + m + ", got " + c);
                }
                if (RaidModifier.fromId(m.id()) != RaidModifier.NONE) {
                    throw new AssertionError("Disabled modifier id must resolve to NONE: " + m);
                }
                continue;
            }
            if (c < 2_300 || c > 2_900) {
                throw new AssertionError("Expected ~13% for " + m + ", got " + c);
            }
            if (!m.isActive() || m.summary().isBlank()
                    || m.titleKey().isBlank() || m.summaryKey().isBlank()) {
                throw new AssertionError("Active modifier must expose banner summary and localization keys: " + m);
            }
            if (RaidModifier.fromId(m.id()) != m) {
                throw new AssertionError("fromId roundtrip failed for " + m);
            }
        }
        if (RaidModifier.fromId("unknown_modifier") != RaidModifier.NONE) {
            throw new AssertionError("Unknown modifier id must fall back to NONE");
        }
    }

    private static void testModifierProperties() {
        if (RaidModifier.NONE.isActive() || !RaidModifier.NONE.summary().isEmpty()) {
            throw new AssertionError("NONE modifier must stay inactive without banner summary");
        }
        if (RaidModifier.ANOMALY_SURGE.unstableEventChanceBps() <= 3000
                || !RaidModifier.ANOMALY_SURGE.boostsStandingArtefacts()
                || RaidModifier.ANOMALY_SURGE.anomalyCooldownStepScale() <= 1.0D) {
            throw new AssertionError("Anomaly surge must boost anomaly tempo, unstable chance and artefacts");
        }
        if (RaidModifier.fromId("anomaly_fever") != RaidModifier.ANOMALY_SURGE) {
            throw new AssertionError("Legacy anomaly_fever id must migrate to ANOMALY_SURGE");
        }
        if (RaidModifier.TERRITORY_CLASH.airdropEventChanceBps() <= 3000
                || RaidModifier.TERRITORY_CLASH.bossChanceScale() <= 1.0D
                || RaidModifier.TERRITORY_CLASH.gunshotHearingScale() <= 1.0D) {
            throw new AssertionError("Territory clash must escalate gunfire range, airdrops and boss odds");
        }
        if (RaidModifier.MILITARY_SWEEP.pdaDropMultiplier(true) <= 1.0D
                || RaidModifier.MILITARY_SWEEP.pdaDropMultiplier(false) != 1.0D
                || RaidModifier.MILITARY_SWEEP.extraReinforcements() <= 0) {
            throw new AssertionError("Military sweep must reward professional NPC kills and add reserve");
        }
        if (RaidModifier.MUTANT_MIGRATION.mutantPackBonus() <= 0
                || RaidModifier.MUTANT_MIGRATION.extraMutantPartChance() <= 0.0D
                || RaidModifier.MUTANT_MIGRATION.reserveBias() <= 0) {
            throw new AssertionError("Mutant migration must enlarge packs and mutant trophy chance");
        }
    }

    private static void testToxicityAndDetoxRules() {
        if (ToxicityRules.clamp(-10) != 0 || ToxicityRules.clamp(1500) != ToxicityRules.MAX_VALUE) {
            throw new AssertionError("Toxicity clamp must bound values to 0..1000");
        }
        if (ToxicityRules.add(300, 300) != 600 || ToxicityRules.add(850, 300) != ToxicityRules.MAX_VALUE) {
            throw new AssertionError("Toxicity addition must accumulate and cap at MAX_VALUE");
        }
        if (ToxicityRules.clearanceFor(20, 20L) != 4 || ToxicityRules.clearanceFor(100, 100L) != 20) {
            throw new AssertionError("Toxicity passive clearance must decay 4 units per second");
        }
        if (ToxicityRules.damageFor(0) != 0.0F || ToxicityRules.damageFor(500) != 0.0F
                || ToxicityRules.damageFor(1000) != 0.0F
                || ToxicityRules.damagePerTick(1000, 20.0F) != 0.0F) {
            throw new AssertionError("Drug toxicity must not directly drain health or kill the player");
        }
        if (Math.abs(ToxicityRules.medicineEfficiencyMultiplier(0) - 1.0F) > 0.001F
                || Math.abs(ToxicityRules.medicineEfficiencyMultiplier(199) - 1.0F) > 0.001F
                || ToxicityRules.medicineEfficiencyMultiplier(500) >= 0.90F
                || ToxicityRules.medicineEfficiencyMultiplier(500) <= 0.65F
                || Math.abs(ToxicityRules.medicineEfficiencyMultiplier(1000) - ToxicityRules.MIN_MEDICINE_EFFICIENCY) > 0.001F) {
            throw new AssertionError("Toxicity must smoothly lower medicine efficiency from 1.0 at <200 to 0.35 at 1000");
        }
        if (!ToxicityRules.formatBloodPhDelta(150, false).equals("−0.09")
                || !ToxicityRules.formatBloodPhDelta(450, false).equals("−0.27")
                || !ToxicityRules.formatBloodPhDelta(600, true).equals("+0.36")) {
            throw new AssertionError("Blood pH hover delta formatting drifted from the watch scale");
        }
        if (ToxicityRules.scaleClearance(4, 240, false, 0).cleared() != 10
                || ToxicityRules.scaleClearance(4, 240, true, 0).cleared() != 20) {
            throw new AssertionError("Max artefact detoxification must accelerate passive pH clearance to 2.5x (5x with Cryogen)");
        }
        int detoxSum = 0;
        for (int step = 1; step <= 300; step++) {
            detoxSum += ToxicityRules.detoxStepUnits(step, 300, 300);
        }
        if (detoxSum != 300) {
            throw new AssertionError("Linear 15s detox must clear exact 300 units in total, got " + detoxSum);
        }
    }
}
