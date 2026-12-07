package com.example.examplemod.blowout;

import com.example.examplemod.content.ArtefactCatalog;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Pure-Java rules for standing artefacts inside authored arch-anomalies,
 * independent of blowouts.
 */
public final class ArchAnomalyArtefactRules {
    private ArchAnomalyArtefactRules() {
    }

    /** Rolls 0..2 standing artefacts normally, or 1..3 during Anomaly Fever. */
    public static int rollCount(Random random, boolean anomalyFever) {
        int ticket = random.nextInt(100);
        if (anomalyFever) {
            if (ticket < 50) return 1;
            if (ticket < 95) return 2;
            return 3;
        }
        if (ticket < 10) return 0;
        if (ticket < 85) return 1;
        return 2;
    }

    /**
     * Chooses one thematic artefact id from the zone's anomaly types while
     * preserving Epic exclusivity for blowouts and unstable containers.
     */
    public static String rollArtefactId(Random random, List<String> anomalyTypeIds,
                                        boolean allowRareOnLocation, boolean anomalyFever) {
        boolean allowRare = allowRareOnLocation || anomalyFever;
        List<ArtefactDropTable.WeightedDrop> candidates = new ArrayList<>();
        if (anomalyTypeIds != null) {
            for (String typeId : anomalyTypeIds) {
                for (ArtefactDropTable.WeightedDrop drop : ArtefactDropTable.poolFor(typeId)) {
                    ArtefactCatalog.Entry entry = findEntry(drop.artefactId());
                    if (entry == null || entry.tier() == ArtefactCatalog.Tier.EPIC) {
                        continue;
                    }
                    if (entry.tier() == ArtefactCatalog.Tier.RARE && !allowRare) {
                        continue;
                    }
                    candidates.add(drop);
                }
            }
        }
        if (candidates.isEmpty()) {
            for (ArtefactCatalog.Entry entry : ArtefactCatalog.lootEntries()) {
                if (entry.tier() == ArtefactCatalog.Tier.COMMON || entry.tier() == ArtefactCatalog.Tier.UNCOMMON) {
                    candidates.add(new ArtefactDropTable.WeightedDrop(entry.id(), entry.weight()));
                }
            }
        }
        int total = ArtefactDropTable.totalWeight(candidates);
        int ticket = random.nextInt(Math.max(1, total));
        for (ArtefactDropTable.WeightedDrop drop : candidates) {
            ticket -= Math.max(1, drop.weight());
            if (ticket < 0) {
                return drop.artefactId();
            }
        }
        return candidates.get(candidates.size() - 1).artefactId();
    }

    private static ArtefactCatalog.Entry findEntry(String id) {
        for (ArtefactCatalog.Entry entry : ArtefactCatalog.lootEntries()) {
            if (entry.id().equals(id)) {
                return entry;
            }
        }
        return null;
    }
}
