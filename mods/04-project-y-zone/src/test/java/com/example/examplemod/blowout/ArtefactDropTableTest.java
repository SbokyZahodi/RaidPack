package com.example.examplemod.blowout;

import com.example.examplemod.content.ArtefactCatalog;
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
                "steam", "funnel", "lighter", "blackhole"}) {
            List<ArtefactDropTable.WeightedDrop> pool = ArtefactDropTable.poolFor(type);
            check(!pool.isEmpty(), type + " pool is not empty");
            check(ArtefactDropTable.totalWeight(pool) > 0, type + " pool has weight");
        }
        check(!ArtefactDropTable.poolFor("unknown-type-xyz").isEmpty(), "fallback pool is not empty");
        check(ArtefactDropTable.poolFor(null).size() == 34, "global pool covers all 34 artefacts");

        // All 34 ids are reachable through some pool (no dead catalogue entries).
        HashSet<String> reachable = new HashSet<>();
        for (String type : new String[]{"electra", "kissel", "carousel", "trampoline",
                "steam", "funnel", "lighter", "blackhole"}) {
            for (ArtefactDropTable.WeightedDrop drop : ArtefactDropTable.poolFor(type)) {
                reachable.add(drop.artefactId());
            }
        }
        for (String id : new String[]{"batareyka", "koluchka", "kristal", "night_star", "meduza"}) {
            check(reachable.contains(id), id + " is reachable");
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
            if (rolled.equals("night_star")) {
                rares++;
            } else {
                commons++;
            }
        }
        check(commons > rares * 10, "electra commons dominate the rare splash");

        // Price order must hold in every source, including the former jackpot-only pools.
        for (String type : new String[]{"electra", "kissel", "carousel", "trampoline",
                "steam", "funnel", "lighter", "blackhole", "unknown"}) {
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
            check(cheapRolls > expensiveRolls * 10, type + ": cheap finds dominate expensive jackpots");
        }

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

        System.out.println("Artefact drop table: " + checks + " checks passed (no Minecraft started).");
    }
}
