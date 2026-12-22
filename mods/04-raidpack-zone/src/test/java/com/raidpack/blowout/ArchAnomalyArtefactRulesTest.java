package com.raidpack.blowout;

import com.raidpack.content.ArtefactCatalog;

import java.util.List;
import java.util.Random;

/** Framework-free checks for standing artefacts in arch-anomalies. */
public final class ArchAnomalyArtefactRulesTest {
    private ArchAnomalyArtefactRulesTest() {
    }

    public static void main(String[] args) {
        testCounts();
        testTierCaps();
        testTier2ArchAnomalyBoost();
        testDynamicClusterArtefacts();
    }

    private static void testCounts() {
        Random rng = new Random(17L);
        int normalZero = 0;
        int normalTotal = 0;
        for (int i = 0; i < 10_000; i++) {
            int count = ArchAnomalyArtefactRules.rollCount(rng, false);
            if (count < 0 || count > 2) {
                throw new AssertionError("Normal arch-anomaly count out of range: " + count);
            }
            if (count == 0) normalZero++;
            normalTotal += count;
        }
        if (normalZero < 700 || normalZero > 1300) {
            throw new AssertionError("Expected ~10% empty arch-anomalies, got " + normalZero);
        }
        int feverTotal = 0;
        for (int i = 0; i < 10_000; i++) {
            int count = ArchAnomalyArtefactRules.rollCount(rng, true);
            if (count < 1 || count > 4) {
                throw new AssertionError("Anomaly surge count must be 1..4, got " + count);
            }
            feverTotal += count;
        }
        if (feverTotal <= normalTotal) {
            throw new AssertionError("Anomaly surge must yield more standing artefacts than normal raids");
        }
    }

    private static void testTierCaps() {
        Random rng = new Random(99L);
        List<String> types = List.of("electra", "kissel", "lighter");
        for (int i = 0; i < 2_000; i++) {
            String t1Normal = ArchAnomalyArtefactRules.rollArtefactId(rng, types, false, false);
            ArtefactCatalog.Tier tier = ArtefactCatalog.entry(t1Normal).tier();
            if (tier == ArtefactCatalog.Tier.RARE || tier == ArtefactCatalog.Tier.EPIC) {
                throw new AssertionError("T1 normal standing artefact cannot be rare/epic: " + t1Normal);
            }
        }
        boolean sawRare = false;
        for (int i = 0; i < 4_000; i++) {
            String fever = ArchAnomalyArtefactRules.rollArtefactId(rng, types, false, true);
            ArtefactCatalog.Tier tier = ArtefactCatalog.entry(fever).tier();
            if (tier == ArtefactCatalog.Tier.EPIC) {
                throw new AssertionError("Standing artefacts must never drop EPIC tier: " + fever);
            }
            if (tier == ArtefactCatalog.Tier.RARE) {
                sawRare = true;
            }
        }
        if (!sawRare) {
            throw new AssertionError("Anomaly surge should occasionally unlock RARE standing artefacts");
        }
        String fallback = ArchAnomalyArtefactRules.rollArtefactId(rng, List.of(), false, false);
        if (ArtefactCatalog.entry(fallback).tier().ordinal() > ArtefactCatalog.Tier.UNCOMMON.ordinal()) {
            throw new AssertionError("Fallback standing artefact must stay <= UNCOMMON");
        }
    }

    private static void testTier2ArchAnomalyBoost() {
        if (ArchAnomalyArtefactRules.zoneTier("anomaly_zone_kissel_trampoline_t2", "agro_bio") != 2) {
            throw new AssertionError("T2 suffix must resolve to zone tier 2");
        }
        if (ArchAnomalyArtefactRules.zoneTier("anomaly_zone_electra", "agro_el") != 1) {
            throw new AssertionError("Plain arch-anomaly must resolve to zone tier 1");
        }
        Random rng = new Random(777L);
        for (int i = 0; i < 1_000; i++) {
            int c = ArchAnomalyArtefactRules.rollCount(rng, false, 2);
            if (c < 1 || c > 2) {
                throw new AssertionError("T2 arch-anomaly normal count must be 1..2, got " + c);
            }
            int cs = ArchAnomalyArtefactRules.rollCount(rng, true, 2);
            if (cs < 2 || cs > 4) {
                throw new AssertionError("T2 arch-anomaly surge count must be 2..4, got " + cs);
            }
        }
        List<String> types = List.of("electra", "kissel", "lighter");
        int t1UncommonPlus = 0;
        int t2UncommonPlus = 0;
        int t2Rare = 0;
        for (int i = 0; i < 4_000; i++) {
            ArtefactCatalog.Tier a = ArtefactCatalog.entry(
                    ArchAnomalyArtefactRules.rollArtefactId(rng, types, false, false, 1)).tier();
            if (a.ordinal() >= ArtefactCatalog.Tier.UNCOMMON.ordinal()) t1UncommonPlus++;
            ArtefactCatalog.Tier b = ArtefactCatalog.entry(
                    ArchAnomalyArtefactRules.rollArtefactId(rng, types, false, false, 2)).tier();
            if (b == ArtefactCatalog.Tier.EPIC) {
                throw new AssertionError("T2 arch-anomaly must still preserve EPIC exclusivity");
            }
            if (b.ordinal() >= ArtefactCatalog.Tier.UNCOMMON.ordinal()) t2UncommonPlus++;
            if (b == ArtefactCatalog.Tier.RARE) t2Rare++;
        }
        if (t2Rare == 0) {
            throw new AssertionError("T2 arch-anomaly must unlock RARE artefacts even on T1 locations");
        }
        if (t2UncommonPlus <= t1UncommonPlus) {
            throw new AssertionError("T2 arch-anomaly must yield noticeably more UNCOMMON+ artefacts than T1");
        }
    }

    private static void testDynamicClusterArtefacts() {
        Random rng = new Random(314L);
        if (ArchAnomalyArtefactRules.rollDynamicClusterBudget(rng, 0, false) != 0) {
            throw new AssertionError("Zero clusters must yield zero artefacts");
        }
        if (ArchAnomalyArtefactRules.rollDynamicClusterBudget(rng, 1, true) != 1) {
            throw new AssertionError("Dynamic cluster budget must be capped by available clusters");
        }
        int normalSum = 0;
        int feverSum = 0;
        for (int i = 0; i < 2000; i++) {
            int n = ArchAnomalyArtefactRules.rollDynamicClusterBudget(rng, 8, false);
            if (n < 1 || n > 2) {
                throw new AssertionError("Normal dynamic cluster budget must be 1..2, got " + n);
            }
            normalSum += n;
            int f = ArchAnomalyArtefactRules.rollDynamicClusterBudget(rng, 8, true);
            if (f < 2 || f > 4) {
                throw new AssertionError("Surge dynamic cluster budget must be 2..4, got " + f);
            }
            feverSum += f;
        }
        if (feverSum <= normalSum) {
            throw new AssertionError("Anomaly surge must yield more dynamic cluster artefacts");
        }
        for (int i = 0; i < 2000; i++) {
            String normalT2 = ArchAnomalyArtefactRules.rollDynamicClusterArtefactId(rng, "electra", true, false);
            ArtefactCatalog.Tier tier = ArtefactCatalog.entry(normalT2).tier();
            if (tier == ArtefactCatalog.Tier.RARE || tier == ArtefactCatalog.Tier.EPIC) {
                throw new AssertionError("Non-surge dynamic cluster must stay <= UNCOMMON: " + normalT2);
            }
        }
        boolean sawRareOnT2Fever = false;
        for (int i = 0; i < 4000; i++) {
            String feverT2 = ArchAnomalyArtefactRules.rollDynamicClusterArtefactId(rng, "electra", true, true);
            ArtefactCatalog.Tier tier = ArtefactCatalog.entry(feverT2).tier();
            if (tier == ArtefactCatalog.Tier.EPIC) {
                throw new AssertionError("Dynamic cluster standing artefact must never be EPIC: " + feverT2);
            }
            if (tier == ArtefactCatalog.Tier.RARE) {
                sawRareOnT2Fever = true;
            }
        }
        if (!sawRareOnT2Fever) {
            throw new AssertionError("T2 anomaly surge dynamic clusters should occasionally roll RARE");
        }
    }
}
