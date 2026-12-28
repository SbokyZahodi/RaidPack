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
        testSingleAnomalyArtefacts();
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
        if (ArchAnomalyArtefactRules.rollDynamicClusterBudget(rng, 1, true, 2) != 1) {
            throw new AssertionError("Dynamic cluster budget must be capped by available clusters");
        }
        int t1NormalSum = 0;
        int t1SurgeSum = 0;
        int t2NormalSum = 0;
        int t2SurgeSum = 0;
        for (int i = 0; i < 2000; i++) {
            int n1 = ArchAnomalyArtefactRules.rollDynamicClusterBudget(rng, 8, false, 1);
            if (n1 < 1 || n1 > 2) {
                throw new AssertionError("T1 normal dynamic cluster budget must be 1..2, got " + n1);
            }
            t1NormalSum += n1;
            int f1 = ArchAnomalyArtefactRules.rollDynamicClusterBudget(rng, 8, true, 1);
            if (f1 < 2 || f1 > 4) {
                throw new AssertionError("T1 surge dynamic cluster budget must be 2..4, got " + f1);
            }
            t1SurgeSum += f1;
            int n2 = ArchAnomalyArtefactRules.rollDynamicClusterBudget(rng, 8, false, 2);
            if (n2 < 2 || n2 > 3) {
                throw new AssertionError("T2 normal dynamic cluster budget must be 2..3, got " + n2);
            }
            t2NormalSum += n2;
            int f2 = ArchAnomalyArtefactRules.rollDynamicClusterBudget(rng, 8, true, 2);
            if (f2 < 3 || f2 > 5) {
                throw new AssertionError("T2 surge dynamic cluster budget must be 3..5, got " + f2);
            }
            t2SurgeSum += f2;
        }
        if (t1SurgeSum <= t1NormalSum || t2NormalSum <= t1NormalSum || t2SurgeSum <= t1SurgeSum) {
            throw new AssertionError("T2 and surge must scale dynamic cluster artefact budget upward");
        }

        int t1UncommonPlus = 0;
        int t2UncommonPlus = 0;
        int t2Rare = 0;
        for (int i = 0; i < 4000; i++) {
            ArtefactCatalog.Tier t1 = ArtefactCatalog.entry(
                    ArchAnomalyArtefactRules.rollDynamicClusterArtefactId(rng, "electra", false, false, 1)).tier();
            if (t1 == ArtefactCatalog.Tier.RARE || t1 == ArtefactCatalog.Tier.EPIC) {
                throw new AssertionError("T1 dynamic cluster must stay <= UNCOMMON, got " + t1);
            }
            if (t1.ordinal() >= ArtefactCatalog.Tier.UNCOMMON.ordinal()) t1UncommonPlus++;

            ArtefactCatalog.Tier t2 = ArtefactCatalog.entry(
                    ArchAnomalyArtefactRules.rollDynamicClusterArtefactId(rng, "electra", true, false, 2)).tier();
            if (t2 == ArtefactCatalog.Tier.EPIC) {
                throw new AssertionError("Dynamic cluster standing artefact must never be EPIC");
            }
            if (t2.ordinal() >= ArtefactCatalog.Tier.UNCOMMON.ordinal()) t2UncommonPlus++;
            if (t2 == ArtefactCatalog.Tier.RARE) t2Rare++;
        }
        if (t2Rare == 0) {
            throw new AssertionError("T2 dynamic clusters must unlock RARE artefacts even outside surge");
        }
        if (t2UncommonPlus <= t1UncommonPlus) {
            throw new AssertionError("T2 dynamic clusters must yield noticeably more UNCOMMON+ artefacts than T1");
        }
    }

    private static void testSingleAnomalyArtefacts() {
        Random rng = new Random(512L);
        if (ArchAnomalyArtefactRules.rollSingleAnomalyBudget(rng, 0, false, 2) != 0) {
            throw new AssertionError("Zero single anomalies must yield zero artefacts");
        }
        if (ArchAnomalyArtefactRules.rollSingleAnomalyBudget(rng, 1, true, 2) != 1) {
            throw new AssertionError("Single anomaly budget must be capped by available singles");
        }
        int t1NormalSum = 0;
        int t1SurgeSum = 0;
        int t2NormalSum = 0;
        int t2SurgeSum = 0;
        for (int i = 0; i < 2000; i++) {
            int n1 = ArchAnomalyArtefactRules.rollSingleAnomalyBudget(rng, 12, false, 1);
            if (n1 < 0 || n1 > 1) {
                throw new AssertionError("T1 normal single anomaly budget must be 0..1, got " + n1);
            }
            t1NormalSum += n1;
            int f1 = ArchAnomalyArtefactRules.rollSingleAnomalyBudget(rng, 12, true, 1);
            if (f1 < 1 || f1 > 2) {
                throw new AssertionError("T1 surge single anomaly budget must be 1..2, got " + f1);
            }
            t1SurgeSum += f1;
            int n2 = ArchAnomalyArtefactRules.rollSingleAnomalyBudget(rng, 12, false, 2);
            if (n2 < 1 || n2 > 2) {
                throw new AssertionError("T2 normal single anomaly budget must be 1..2, got " + n2);
            }
            t2NormalSum += n2;
            int f2 = ArchAnomalyArtefactRules.rollSingleAnomalyBudget(rng, 12, true, 2);
            if (f2 < 2 || f2 > 3) {
                throw new AssertionError("T2 surge single anomaly budget must be 2..3, got " + f2);
            }
            t2SurgeSum += f2;
        }
        if (t1SurgeSum <= t1NormalSum || t2NormalSum <= t1NormalSum || t2SurgeSum <= t1SurgeSum) {
            throw new AssertionError("T2 and surge must scale single anomaly artefact budget upward");
        }

        int t1UncommonPlus = 0;
        int t2UncommonPlus = 0;
        int t2Rare = 0;
        for (int i = 0; i < 4000; i++) {
            ArtefactCatalog.Tier t1 = ArtefactCatalog.entry(
                    ArchAnomalyArtefactRules.rollSingleAnomalyArtefactId(rng, "electra", false, false, 1)).tier();
            if (t1 == ArtefactCatalog.Tier.RARE || t1 == ArtefactCatalog.Tier.EPIC) {
                throw new AssertionError("T1 single anomaly must stay <= UNCOMMON, got " + t1);
            }
            if (t1.ordinal() >= ArtefactCatalog.Tier.UNCOMMON.ordinal()) t1UncommonPlus++;

            ArtefactCatalog.Tier t2 = ArtefactCatalog.entry(
                    ArchAnomalyArtefactRules.rollSingleAnomalyArtefactId(rng, "electra", true, false, 2)).tier();
            if (t2 == ArtefactCatalog.Tier.EPIC) {
                throw new AssertionError("Single anomaly standing artefact must never be EPIC");
            }
            if (t2.ordinal() >= ArtefactCatalog.Tier.UNCOMMON.ordinal()) t2UncommonPlus++;
            if (t2 == ArtefactCatalog.Tier.RARE) t2Rare++;
        }
        if (t2Rare == 0) {
            throw new AssertionError("T2 single anomalies must unlock RARE artefacts");
        }
        if (t2UncommonPlus <= t1UncommonPlus) {
            throw new AssertionError("T2 single anomalies must yield noticeably more UNCOMMON+ artefacts than T1");
        }
    }
}
