package com.raidpack.blowout;

import com.raidpack.content.ArtefactCatalog;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Pure-Java artefact economy for the post-blowout fertile window.
 *
 * <p>No Minecraft types: covered by plain {@code main()}-style tests.
 * The server side ({@code BlowoutAftermath}) passes the live config values
 * in; the defaults below are the agreed balance (P0 10%, retick base 2.5%,
 * window 10 min, retick every 2 min, cap 10 per blowout, 30 min lifetime).
 */
public final class ArtefactDropTable {
    /** Agreed fertile window: 10 minutes, in seconds. */
    public static final int DEFAULT_FERTILE_SEC = 600;
    /** Agreed retick cadence: every 2 minutes, in seconds. */
    public static final int DEFAULT_RETICK_SEC = 120;
    /** Agreed starter roll per field right after the strike. */
    public static final double DEFAULT_INITIAL_CHANCE = 0.10D;
    /** Agreed retick base before the linear decay. */
    public static final double DEFAULT_RETICK_BASE_CHANCE = 0.025D;
    /** Agreed server-wide cap of artefacts per blowout. */
    public static final int DEFAULT_MAX_PER_BLOWOUT = 10;
    /** Agreed ground lifetime of a surfaced artefact, in seconds. */
    public static final int DEFAULT_LIFETIME_SEC = 1800;
    /** Maximum blowout artefacts allowed in one authored dense/arch anomaly zone. */
    public static final int MAX_PER_ARCH_ZONE = 3;
    /** Maximum blowout artefacts allowed in one ordinary authored anomaly zone. */
    public static final int MAX_PER_ORDINARY_ZONE = 2;
    /** Minimum candidate roll pool on a raid location lacking authored anomaly zones. */
    public static final int MIN_LOCATION_ROLL_POOL = 60;

    public record WeightedDrop(String artefactId, int weight) {
    }

    private static final Map<String, List<WeightedDrop>> POOLS = new HashMap<>();

    static {
        // Electra core with rare and epic electric artefacts.
        POOLS.put("electra", List.of(
                weighted("batareyka"),
                weighted("bengal"),
                weighted("moonlight"),
                weighted("snejinka"),
                weighted("vspyshka_electra"),
                weighted("sc2019_11000"),
                weighted("sc2019_11005"),
                weighted("sc2019_11006"),
                weighted("sc2019_11008"),
                weighted("night_star")));
        // Lighter/Burner core (common) + amber splash.
        POOLS.put("lighter", List.of(
                weighted("kaplya"),
                weighted("mamybusi"),
                weighted("ogneny_shar"),
                weighted("plamya"),
                weighted("solnce"),
                weighted("vslezy"),
                weighted("sc2019_11055"),
                weighted("yantar")));
        // Carousel core (uncommon) + gravity splash.
        POOLS.put("carousel", List.of(
                weighted("dusha"),
                weighted("gnilec"),
                weighted("jelch_kamnya"),
                weighted("krov_kamnya"),
                weighted("lomot_masa"),
                weighted("prujina"),
                weighted("sc2019_11350"),
                weighted("sc2019_11352"),
                weighted("goldfish")));
        // Kissel core (uncommon) + funnel splash.
        POOLS.put("kissel", List.of(
                weighted("plenka"),
                weighted("puzir"),
                weighted("sliz"),
                weighted("sliznyak"),
                weighted("slyda"),
                weighted("studen"),
                weighted("svetlyak"),
                weighted("ulitka"),
                weighted("sc2019_11150"),
                weighted("sc2019_11151"),
                weighted("vivert")));
        // Trampoline includes its original group and the Puh analogues.
        POOLS.put("trampoline", List.of(
                weighted("koluchka"),
                weighted("sc2019_11201"),
                weighted("sc2019_11202"),
                weighted("sc2019_11203"),
                weighted("prujina"),
                weighted("lomot_masa"),
                weighted("meduza"),
                weighted("kametsvet"),
                weighted("sc2019_11252"),
                weighted("sc2019_11253"),
                weighted("sc2019_11255"),
                weighted("sc2019_11303"),
                weighted("sc2019_11305"),
                weighted("sc2019_11351"),
                weighted("sc2019_11353"),
                weighted("sc2019_11354"),
                weighted("night_star")));

        // Steam/thermal mix.
        POOLS.put("steam", List.of(
                weighted("kaplya"),
                weighted("ogneny_shar"),
                weighted("plamya"),
                weighted("solnce"),
                weighted("sc2019_11055"),
                weighted("plenka"),
                weighted("ulitka")));
        // Mirror/bubble artefacts also occur in black holes;
        // compatible existing fields keep them reachable on the current map.
        POOLS.put("blackhole", List.of(
                weighted("koluchka"),
                weighted("lomot_masa"),
                weighted("prujina"),
                weighted("night_star"),
                weighted("gravi"),
                weighted("meduza"),
                weighted("sc2019_11350"),
                weighted("sc2019_11351"),
                weighted("sc2019_11352"),
                weighted("sc2019_11353"),
                weighted("sc2019_11354"),
                weighted("kristal")));
    }

    private ArtefactDropTable() {
    }

    /** Thematic pool for one anomaly id; unknown ids fall back to the global pool. */
    public static List<WeightedDrop> poolFor(String anomalyId) {
        if (anomalyId != null) {
            List<WeightedDrop> pool = POOLS.get(anomalyId.trim().toLowerCase(java.util.Locale.ROOT));
            if (pool != null) {
                return pool;
            }
        }
        return globalPool();
    }

    /** Global fallback: every obtainable artefact weighted by its sale price. */
    public static List<WeightedDrop> globalPool() {
        return ArtefactCatalog.lootEntries().stream()
                .map(entry -> new WeightedDrop(entry.id(), entry.weight()))
                .toList();
    }

    private static WeightedDrop weighted(String id) {
        return new WeightedDrop(id, ArtefactCatalog.entry(id).weight());
    }

    public static int totalWeight(List<WeightedDrop> pool) {
        int total = 0;
        for (WeightedDrop drop : pool) {
            total += Math.max(1, drop.weight());
        }
        return total;
    }

    /** Weighted roll of one artefact id inside the anomaly pool (tier 1 baseline). */
    public static String rollArtefactId(Random random, String anomalyId) {
        return rollArtefactId(random, anomalyId, 1);
    }

    /**
     * Tier-aware blowout roll: tier 2+ fields boost UNCOMMON (x2), RARE (x3) and
     * EPIC (x3) weights so higher-tier locations reward post-blowout hunting
     * while keeping COMMON artefacts as the baseline find.
     */
    public static String rollArtefactId(Random random, String anomalyId, int tier) {
        List<WeightedDrop> pool = poolFor(anomalyId);
        if (tier >= 2) {
            pool = pool.stream().map(drop -> {
                ArtefactCatalog.Tier rarity = ArtefactCatalog.entry(drop.artefactId()).tier();
                int weight = drop.weight();
                if (rarity == ArtefactCatalog.Tier.UNCOMMON) {
                    weight *= 2;
                } else if (rarity == ArtefactCatalog.Tier.RARE || rarity == ArtefactCatalog.Tier.EPIC) {
                    weight *= 3;
                }
                return new WeightedDrop(drop.artefactId(), weight);
            }).toList();
        }
        int total = totalWeight(pool);
        int ticket = random.nextInt(Math.max(1, total));
        for (WeightedDrop drop : pool) {
            ticket -= Math.max(1, drop.weight());
            if (ticket < 0) {
                return drop.artefactId();
            }
        }
        return pool.get(pool.size() - 1).artefactId();
    }

    /** Starter roll: one independent dice per field right after the strike. */
    public static boolean rollInitial(Random random, double initialChance) {
        return random.nextDouble() < clampChance(initialChance);
    }

    /**
     * Retick chance with linear decay: full base right after the strike,
     * fading to zero when the window closes.
     */
    public static double retickChance(long remainingTicks, long totalTicks, double baseChance) {
        if (totalTicks <= 0L || remainingTicks <= 0L) {
            return 0.0D;
        }
        double fraction = Math.min(1.0D, Math.max(0.0D, remainingTicks / (double) totalTicks));
        return clampChance(baseChance) * fraction;
    }

    public static boolean rollRetick(Random random, long remainingTicks, long totalTicks, double baseChance) {
        return random.nextDouble() < retickChance(remainingTicks, totalTicks, baseChance);
    }

    public static boolean shouldRetick(long nowGameTime, long lastRetickGameTime, long intervalTicks) {
        return nowGameTime - lastRetickGameTime >= Math.max(20L, intervalTicks);
    }

    public static boolean isFertile(long nowGameTime, long fertileUntilGameTime) {
        return fertileUntilGameTime > 0L && nowGameTime < fertileUntilGameTime;
    }

    public static boolean capReached(int spawnedThisCycle, int maxPerBlowout) {
        return spawnedThisCycle >= Math.max(1, maxPerBlowout);
    }

    public static boolean isExpired(long nowGameTime, long bornGameTime, long lifetimeTicks) {
        return nowGameTime - bornGameTime > Math.max(20L, lifetimeTicks);
    }

    /**
     * True when a blowout that finished while players were at the base can still
     * populate a newly started raid. Guarded against rewound clocks and stale cycles.
     */
    public static boolean canTriggerPendingRaidAftermath(boolean pending, long nowGameTime,
                                                         long lastStrikeEndGameTime,
                                                         long lifetimeTicks) {
        if (!pending || lastStrikeEndGameTime <= 0L || nowGameTime < lastStrikeEndGameTime) {
            return false;
        }
        return !isExpired(nowGameTime, lastStrikeEndGameTime, lifetimeTicks);
    }

    /** Per-zone cap so a single huge dense zone cannot consume the whole blowout budget. */
    public static int zoneArtefactCap(boolean denseOrArch) {
        return denseOrArch ? MAX_PER_ARCH_ZONE : MAX_PER_ORDINARY_ZONE;
    }

    /** Extra random-field candidates needed so locations without authored zones still feel fertile. */
    public static int extraRandomPoolCandidates(int existingCandidates, int minLocationPool) {
        return Math.max(0, Math.max(0, minLocationPool) - Math.max(0, existingCandidates));
    }

    private static double clampChance(double chance) {
        if (Double.isNaN(chance)) {
            return 0.0D;
        }
        return Math.min(1.0D, Math.max(0.0D, chance));
    }
}
