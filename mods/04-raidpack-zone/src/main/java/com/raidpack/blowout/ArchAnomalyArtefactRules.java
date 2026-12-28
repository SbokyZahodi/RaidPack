package com.raidpack.blowout;

import com.raidpack.content.ArtefactCatalog;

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

    /** Resolves an authored arch-anomaly zone's own tier (1..3) from its type or id suffix. */
    public static int zoneTier(String zoneType, String zoneId) {
        String combined = ((zoneType == null ? "" : zoneType) + " " + (zoneId == null ? "" : zoneId))
                .toLowerCase(java.util.Locale.ROOT);
        if (combined.contains("_t3") || combined.endsWith("t3")) return 3;
        if (combined.contains("_t2") || combined.endsWith("t2")) return 2;
        return 1;
    }

    /** Rolls 0..2 standing artefacts normally, or 1..4 during Anomaly Surge. */
    public static int rollCount(Random random, boolean anomalySurge) {
        return rollCount(random, anomalySurge, 1);
    }

    /** Tier-aware standing artefact count: T2+ arch-anomalies never roll empty (1..2 normal, 2..4 surge). */
    public static int rollCount(Random random, boolean anomalySurge, int zoneTier) {
        int ticket = random.nextInt(100);
        if (zoneTier >= 2) {
            if (anomalySurge) {
                if (ticket < 45) return 2;
                if (ticket < 85) return 3;
                return 4;
            }
            return ticket < 60 ? 1 : 2;
        }
        if (anomalySurge) {
            if (ticket < 35) return 1;
            if (ticket < 75) return 2;
            if (ticket < 95) return 3;
            return 4;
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
                                        boolean allowRareOnLocation, boolean anomalySurge) {
        return rollArtefactId(random, anomalyTypeIds, allowRareOnLocation, anomalySurge, 1);
    }

    /**
     * Tier-aware arch-anomaly roll: T2+ arch-anomalies unlock RARE artefacts
     * even on T1 locations and boost UNCOMMON (x2) / RARE (x3) weights so higher-tier
     * hazard pockets noticeably pay off.
     */
    public static String rollArtefactId(Random random, List<String> anomalyTypeIds,
                                        boolean allowRareOnLocation, boolean anomalySurge, int zoneTier) {
        boolean highTierZone = zoneTier >= 2;
        boolean allowRare = allowRareOnLocation || anomalySurge || highTierZone;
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
                    int weight = drop.weight();
                    if (highTierZone) {
                        if (entry.tier() == ArtefactCatalog.Tier.UNCOMMON) weight *= 2;
                        else if (entry.tier() == ArtefactCatalog.Tier.RARE) weight *= 3;
                    }
                    candidates.add(new ArtefactDropTable.WeightedDrop(drop.artefactId(), weight));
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

    /**
     * How many dynamic small anomaly clusters in a raid harbor a standing
     * artefact on a tier 1 location: 1..2 normally, or 2..4 during Anomaly Surge.
     */
    public static int rollDynamicClusterBudget(Random random, int clusterCount, boolean anomalySurge) {
        return rollDynamicClusterBudget(random, clusterCount, anomalySurge, 1);
    }

    /**
     * Tier-aware standing artefact budget for dynamic clusters:
     * T1 rolls 1..2 (2..4 surge); T2+ scales up to 2..3 (3..5 surge), capped by available clusters.
     */
    public static int rollDynamicClusterBudget(Random random, int clusterCount,
                                               boolean anomalySurge, int locationTier) {
        if (clusterCount <= 0) {
            return 0;
        }
        int ticket = random.nextInt(100);
        int rolled;
        if (locationTier >= 2) {
            rolled = anomalySurge
                    ? (ticket < 45 ? 3 : (ticket < 85 ? 4 : 5))
                    : (ticket < 60 ? 2 : 3);
        } else {
            rolled = anomalySurge
                    ? (ticket < 40 ? 2 : (ticket < 80 ? 3 : 4))
                    : (ticket < 60 ? 1 : 2);
        }
        return Math.min(clusterCount, rolled);
    }

    /**
     * Rolls one thematic artefact for a dynamic small cluster.
     * On tier 1 stays COMMON/UNCOMMON; on tier 2+ (location or cluster tier)
     * mirrors T2 arch-anomalies: unlocks RARE and boosts UNCOMMON (x2) / RARE (x3), never EPIC.
     */
    public static String rollDynamicClusterArtefactId(Random random, String anomalyTypeId,
                                                      boolean allowRareOnLocation, boolean anomalySurge) {
        return rollDynamicClusterArtefactId(random, anomalyTypeId, allowRareOnLocation, anomalySurge,
                allowRareOnLocation ? 2 : 1);
    }

    public static String rollDynamicClusterArtefactId(Random random, String anomalyTypeId,
                                                      boolean allowRareOnLocation, boolean anomalySurge,
                                                      int effectiveTier) {
        boolean highTier = effectiveTier >= 2 || allowRareOnLocation;
        return rollStandingFromSingleType(random, anomalyTypeId, highTier);
    }

    /**
     * Tier-aware standing artefact budget for solitary (wandering/placed) anomalies:
     * T1 rolls 0..1 (1..2 surge); T2+ never rolls empty — 1..2 normally (2..3 surge).
     */
    public static int rollSingleAnomalyBudget(Random random, int singleCount,
                                              boolean anomalySurge, int locationTier) {
        if (singleCount <= 0) {
            return 0;
        }
        int ticket = random.nextInt(100);
        int rolled;
        if (locationTier >= 2) {
            rolled = anomalySurge
                    ? (ticket < 55 ? 2 : 3)
                    : (ticket < 60 ? 1 : 2);
        } else {
            rolled = anomalySurge
                    ? (ticket < 65 ? 1 : 2)
                    : (ticket < 50 ? 0 : 1);
        }
        return Math.min(singleCount, rolled);
    }

    /**
     * Rolls one thematic standing artefact for a solitary anomaly.
     * On tier 1 stays COMMON/UNCOMMON; on tier 2+ mirrors T2 arch-anomalies:
     * unlocks RARE and boosts UNCOMMON (x2) / RARE (x3), preserving EPIC exclusivity.
     */
    public static String rollSingleAnomalyArtefactId(Random random, String anomalyTypeId,
                                                     boolean allowRareOnLocation, boolean anomalySurge,
                                                     int locationTier) {
        boolean highTier = locationTier >= 2 || allowRareOnLocation;
        return rollStandingFromSingleType(random, anomalyTypeId, highTier);
    }

    private static String rollStandingFromSingleType(Random random, String anomalyTypeId, boolean highTier) {
        List<ArtefactDropTable.WeightedDrop> candidates = new ArrayList<>();
        if (anomalyTypeId != null && !anomalyTypeId.isBlank()) {
            for (ArtefactDropTable.WeightedDrop drop : ArtefactDropTable.poolFor(anomalyTypeId)) {
                ArtefactCatalog.Entry entry = findEntry(drop.artefactId());
                if (entry == null || entry.tier() == ArtefactCatalog.Tier.EPIC) {
                    continue;
                }
                if (entry.tier() == ArtefactCatalog.Tier.RARE && !highTier) {
                    continue;
                }
                int weight = drop.weight();
                if (highTier) {
                    if (entry.tier() == ArtefactCatalog.Tier.UNCOMMON) weight *= 2;
                    else if (entry.tier() == ArtefactCatalog.Tier.RARE) weight *= 3;
                }
                candidates.add(new ArtefactDropTable.WeightedDrop(drop.artefactId(), weight));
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
