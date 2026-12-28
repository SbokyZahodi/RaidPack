package com.raidpack.blowout;

import com.raidpack.content.ArtefactCatalog;
import com.raidpack.content.Stalcraft2019Artefacts;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

/** Standalone artefact-economy checks. Deliberately does not start Minecraft. */
public final class ArtefactDropTableTest {
    private static int checks;

    private ArtefactDropTableTest() {
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    public static void main(String[] args) {
        // Every anomaly type resolves to a non-empty pool with positive weights.
        for (String type : new String[]{"electra", "kissel", "carousel", "trampoline",
                "steam", "lighter", "blackhole"}) {
            List<ArtefactDropTable.WeightedDrop> pool = ArtefactDropTable.poolFor(type);
            check(!pool.isEmpty(), type + " pool is not empty");
            check(ArtefactDropTable.totalWeight(pool) > 0, type + " pool has weight");
        }
        check(!ArtefactDropTable.poolFor("unknown-type-xyz").isEmpty(), "fallback pool is not empty");
        check(ArtefactDropTable.poolFor(null).size() == ArtefactCatalog.lootEntries().size(),
                "global pool covers the active loot catalogue");

        // Every active loot entry must occur in a real anomaly pool.
        HashSet<String> reachable = new HashSet<>();
        for (String type : new String[]{"electra", "kissel", "carousel", "trampoline",
                "steam", "lighter", "blackhole"}) {
            for (ArtefactDropTable.WeightedDrop drop : ArtefactDropTable.poolFor(type)) {
                reachable.add(drop.artefactId());
            }
        }
        for (String id : new String[]{"batareyka", "koluchka", "kristal", "night_star", "meduza"}) {
            check(reachable.contains(id), id + " is reachable");
        }
        for (ArtefactCatalog.Entry entry : ArtefactCatalog.lootEntries()) {
            check(entry.price() > 0, entry.id() + " has a sell price");
            check(reachable.contains(entry.id()), entry.id() + " is reachable in an anomaly");
        }
        check(ArtefactDropTable.poolFor("electra").stream().anyMatch(d -> d.artefactId().equals("sc2019_11008")), "helium belongs to electra");
        check(ArtefactDropTable.poolFor("kissel").stream().anyMatch(d -> d.artefactId().equals("sc2019_11151")), "jelly belongs to kissel");
        check(ArtefactDropTable.poolFor("trampoline").stream().anyMatch(d -> d.artefactId().equals("sc2019_11252")), "dark jellyfish belongs to trampoline");
        check(ArtefactDropTable.poolFor("trampoline").stream().anyMatch(d -> d.artefactId().equals("sc2019_11303")), "golden gravi belongs to trampoline");
        check(ArtefactDropTable.poolFor("blackhole").stream().anyMatch(d -> d.artefactId().equals("sc2019_11354")), "atom uses blackhole until bubble exists");
        var currentMapReachable = new HashSet<String>();
        for (String type : new String[]{"electra", "kissel", "carousel", "trampoline", "steam"}) {
            ArtefactDropTable.poolFor(type).forEach(drop -> currentMapReachable.add(drop.artefactId()));
        }
        for (String id : Stalcraft2019Artefacts.IDS) {
            if (ArtefactCatalog.availableAsLoot(id)) {
                check(currentMapReachable.contains(id), id + " has a pool in the current map's anomaly types");
            }
        }
        for (String id : List.of("sc2019_11400", "sc2019_11401")) {
            check(!reachable.contains(id), id + " is absent from thematic pools");
            check(ArtefactDropTable.globalPool().stream().noneMatch(drop -> drop.artefactId().equals(id)),
                    id + " is absent from fallback loot");
            check(ArtefactCatalog.entry(id).price() > 0, id + " retains metadata for saved inventories");
        }

        // Weighted rolls stay inside the pool and respect rarity: commons dominate.
        Random random = new Random(42L);
        int commons = 0;
        int rares = 0;
        for (int index = 0; index < 2000; index++) {
            String rolled = ArtefactDropTable.rollArtefactId(random, "electra");
            check(rolled != null && !rolled.isEmpty(), "electra roll resolves");
        }
        random = new Random(7L);
        for (int index = 0; index < 2000; index++) {
            String rolled = ArtefactDropTable.rollArtefactId(random, "electra");
            var tier = ArtefactCatalog.entry(rolled).tier();
            if (tier == ArtefactCatalog.Tier.RARE || tier == ArtefactCatalog.Tier.EPIC) {
                rares++;
            } else {
                commons++;
            }
        }
        // Rarity no longer tracks price: cheap rare artefacts (moonlight) keep the non-rare share near 5:1.
        check(commons > rares * 4, "electra commons dominate the rare splash");

        // Price order must hold in every source, including the former jackpot-only pools.
        for (String type : new String[]{"electra", "kissel", "carousel", "trampoline",
                "steam", "lighter", "blackhole", "unknown"}) {
            var pool = ArtefactDropTable.poolFor(type);
            for (var cheaper : pool) {
                check(cheaper.weight() > 0, "every artefact remains obtainable");
                for (var dearer : pool) {
                    if (ArtefactCatalog.entry(cheaper.artefactId()).price()
                            < ArtefactCatalog.entry(dearer.artefactId()).price()) {
                        check(cheaper.weight() > dearer.weight(), type + ": cheaper artefact has more tickets");
                    }
                }
            }
            random = new Random(91L);
            int cheapRolls = 0;
            int expensiveRolls = 0;
            var allowedIds = new HashSet<String>();
            pool.forEach(drop -> allowedIds.add(drop.artefactId()));
            for (int index = 0; index < 20_000; index++) {
                String id = ArtefactDropTable.rollArtefactId(random, type);
                check(allowedIds.contains(id), type + ": roll stays in thematic pool");
                var tier = ArtefactCatalog.entry(id).tier();
                if (tier == ArtefactCatalog.Tier.RARE || tier == ArtefactCatalog.Tier.EPIC) {
                    expensiveRolls++;
                } else {
                    cheapRolls++;
                }
            }
            // Cheap-but-rare artefacts mean non-rare tiers hold a majority, not a tenfold lead.
            check(cheapRolls > expensiveRolls, type + ": cheap finds outnumber expensive jackpots");
        }

        // Tier 2 blowout scaling boosts UNCOMMON/RARE/EPIC odds while keeping COMMON as baseline.
        Random t1Rng = new Random(2026L);
        Random t2Rng = new Random(2026L);
        int t1UncommonPlus = 0;
        int t2UncommonPlus = 0;
        int t1RarePlus = 0;
        int t2RarePlus = 0;
        int t2Common = 0;
        var electraIds = new HashSet<String>();
        ArtefactDropTable.poolFor("electra").forEach(drop -> electraIds.add(drop.artefactId()));
        for (int index = 0; index < 20_000; index++) {
            String id1 = ArtefactDropTable.rollArtefactId(t1Rng, "electra", 1);
            String id2 = ArtefactDropTable.rollArtefactId(t2Rng, "electra", 2);
            check(electraIds.contains(id2), "T2 blowout roll stays inside thematic pool");
            var tier1 = ArtefactCatalog.entry(id1).tier();
            var tier2 = ArtefactCatalog.entry(id2).tier();
            if (tier1.ordinal() >= ArtefactCatalog.Tier.UNCOMMON.ordinal()) t1UncommonPlus++;
            if (tier2.ordinal() >= ArtefactCatalog.Tier.UNCOMMON.ordinal()) t2UncommonPlus++;
            if (tier1 == ArtefactCatalog.Tier.RARE || tier1 == ArtefactCatalog.Tier.EPIC) t1RarePlus++;
            if (tier2 == ArtefactCatalog.Tier.RARE || tier2 == ArtefactCatalog.Tier.EPIC) t2RarePlus++;
            if (tier2 == ArtefactCatalog.Tier.COMMON) t2Common++;
        }
        check(t2UncommonPlus > t1UncommonPlus, "T2 blowout boosts UNCOMMON+ drop share");
        check(t2RarePlus > t1RarePlus * 2, "T2 blowout substantially boosts RARE/EPIC drop share");
        check(t2Common > 10_000, "T2 blowout keeps COMMON artefacts as the majority baseline");

        // Agreed schedule: 10% start, 2.5% base decaying linearly to zero.
        check(Math.abs(ArtefactDropTable.DEFAULT_INITIAL_CHANCE - 0.10D) < 1e-9, "P0 is 10%");
        check(ArtefactDropTable.DEFAULT_FERTILE_SEC == 600, "fertile window is 10 min");
        check(ArtefactDropTable.DEFAULT_RETICK_SEC == 120, "retick every 2 min");
        check(ArtefactDropTable.DEFAULT_MAX_PER_BLOWOUT == 10, "cap is 10");
        check(ArtefactDropTable.DEFAULT_LIFETIME_SEC == 1800, "lifetime is 30 min");
        long total = 600L * 20L;
        double start = ArtefactDropTable.retickChance(total, total, 0.025D);
        double mid = ArtefactDropTable.retickChance(total / 2L, total, 0.025D);
        double twoMin = ArtefactDropTable.retickChance(480L * 20L, total, 0.025D);
        check(Math.abs(start - 0.025D) < 1e-9, "retick starts at base");
        check(mid < start && mid > 0.0D, "retick decays");
        check(Math.abs(twoMin - 0.02D) < 1e-9, "T+2min retick is 2%");
        check(ArtefactDropTable.retickChance(0L, total, 0.025D) == 0.0D, "closed window rolls nothing");
        check(!ArtefactDropTable.isFertile(1000L, 1000L), "window edge is not fertile");
        check(ArtefactDropTable.isFertile(999L, 1000L), "window holds before the edge");

        // Retick cadence and cap guards.
        check(ArtefactDropTable.shouldRetick(2400L, 0L, 2400L), "retick fires on cadence");
        check(!ArtefactDropTable.shouldRetick(2399L, 0L, 2400L), "retick waits for cadence");
        check(ArtefactDropTable.capReached(10, 10), "cap stops at the limit");
        check(!ArtefactDropTable.capReached(9, 10), "below cap keeps rolling");

        // Ground decay: 30-minute lifetime from the born game-time.
        check(ArtefactDropTable.isExpired(36001L, 0L, 36000L), "artefact decays after lifetime");
        check(!ArtefactDropTable.isExpired(36000L, 0L, 36000L), "artefact holds until lifetime");

        // Sheltered blowout deferred until raid deploy.
        check(ArtefactDropTable.canTriggerPendingRaidAftermath(true, 1000L, 1000L, 36000L),
                "immediate deploy after base blowout triggers aftermath");
        check(ArtefactDropTable.canTriggerPendingRaidAftermath(true, 37000L, 1000L, 36000L),
                "deploy inside lifetime still triggers aftermath");
        check(!ArtefactDropTable.canTriggerPendingRaidAftermath(true, 37001L, 1000L, 36000L),
                "stale blowout past artefact lifetime does not trigger");
        check(!ArtefactDropTable.canTriggerPendingRaidAftermath(false, 2000L, 1000L, 36000L),
                "already-consumed blowout cannot be re-farmed on a second raid");
        check(!ArtefactDropTable.canTriggerPendingRaidAftermath(true, 999L, 1000L, 36000L),
                "rewound clock never triggers pending aftermath");
        check(!ArtefactDropTable.canTriggerPendingRaidAftermath(true, 2000L, 0L, 36000L),
                "missing strike timestamp never triggers pending aftermath");
        check(ArtefactDropTable.zoneArtefactCap(true) > ArtefactDropTable.zoneArtefactCap(false),
                "dense/arch zones allow slightly more blowout artefacts than ordinary zones");
        check(ArtefactDropTable.extraRandomPoolCandidates(22, ArtefactDropTable.MIN_LOCATION_ROLL_POOL)
                        == ArtefactDropTable.MIN_LOCATION_ROLL_POOL - 22,
                "zone-less raid locations top up their random roll pool");
        check(ArtefactDropTable.extraRandomPoolCandidates(150, ArtefactDropTable.MIN_LOCATION_ROLL_POOL) == 0,
                "rich anomaly locations need no extra random pool");

        System.out.println("Artefact drop table: " + checks + " checks passed (no Minecraft started).");
    }
}
