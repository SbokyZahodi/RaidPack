package com.example.examplemod.blowout;

import com.example.examplemod.content.ArtefactCatalog;

import java.util.List;
import java.util.Random;

/** Framework-free checks for standing artefacts in arch-anomalies. */
public final class ArchAnomalyArtefactRulesTest {
    private ArchAnomalyArtefactRulesTest() {
    }

    public static void main(String[] args) {
        testCounts();
        testTierCaps();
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
            if (count < 1 || count > 3) {
                throw new AssertionError("Anomaly fever count must be 1..3, got " + count);
            }
            feverTotal += count;
        }
        if (feverTotal <= normalTotal) {
            throw new AssertionError("Anomaly fever must yield more standing artefacts than normal raids");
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
            throw new AssertionError("Anomaly fever should occasionally unlock RARE standing artefacts");
        }
        String fallback = ArchAnomalyArtefactRules.rollArtefactId(rng, List.of(), false, false);
        if (ArtefactCatalog.entry(fallback).tier().ordinal() > ArtefactCatalog.Tier.UNCOMMON.ordinal()) {
            throw new AssertionError("Fallback standing artefact must stay <= UNCOMMON");
        }
    }
}
