package com.example.examplemod.blowout;

import java.util.ArrayList;
import java.util.Collections;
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

    public record WeightedDrop(String artefactId, int weight) {
    }

    private static final Map<String, List<WeightedDrop>> POOLS = new HashMap<>();

    static {
        // Electra core (common) + one rare jackpot.
        POOLS.put("electra", List.of(
                new WeightedDrop("batareyka", 10),
                new WeightedDrop("bengal", 10),
                new WeightedDrop("moonlight", 10),
                new WeightedDrop("snejinka", 10),
                new WeightedDrop("vspyshka_electra", 10),
                new WeightedDrop("night_star", 1)));
        // Lighter/Burner core (common) + amber splash.
        POOLS.put("lighter", List.of(
                new WeightedDrop("kaplya", 10),
                new WeightedDrop("mamybusi", 10),
                new WeightedDrop("ogneny_shar", 10),
                new WeightedDrop("plamya", 10),
                new WeightedDrop("solnce", 10),
                new WeightedDrop("vslezy", 10),
                new WeightedDrop("yantar", 1)));
        // Carousel core (uncommon) + gravity splash.
        POOLS.put("carousel", List.of(
                new WeightedDrop("dusha", 4),
                new WeightedDrop("gnilec", 4),
                new WeightedDrop("jelch_kamnya", 4),
                new WeightedDrop("krov_kamnya", 4),
                new WeightedDrop("lomot_masa", 4),
                new WeightedDrop("prujina", 4),
                new WeightedDrop("goldfish", 1)));
        // Kissel core (uncommon) + funnel splash.
        POOLS.put("kissel", List.of(
                new WeightedDrop("plenka", 4),
                new WeightedDrop("puzir", 4),
                new WeightedDrop("sliz", 4),
                new WeightedDrop("sliznyak", 4),
                new WeightedDrop("slyda", 4),
                new WeightedDrop("studen", 4),
                new WeightedDrop("svetlyak", 4),
                new WeightedDrop("ulitka", 4),
                new WeightedDrop("vivert", 1)));
        // Trampoline has no native group: mixed jump/gravity pool.
        POOLS.put("trampoline", List.of(
                new WeightedDrop("koluchka", 10),
                new WeightedDrop("prujina", 4),
                new WeightedDrop("lomot_masa", 4),
                new WeightedDrop("meduza", 1),
                new WeightedDrop("kametsvet", 1),
                new WeightedDrop("night_star", 1)));
        // Steam/thermal mix.
        POOLS.put("steam", List.of(
                new WeightedDrop("kaplya", 10),
                new WeightedDrop("ogneny_shar", 10),
                new WeightedDrop("plamya", 10),
                new WeightedDrop("solnce", 10),
                new WeightedDrop("plenka", 4),
                new WeightedDrop("ulitka", 4)));
        // Funnel/Voronka: lucrative rare pool + epic jackpot.
        POOLS.put("funnel", List.of(
                new WeightedDrop("goldfish", 3),
                new WeightedDrop("gravi", 3),
                new WeightedDrop("vivert", 3),
                new WeightedDrop("yantar", 3),
                new WeightedDrop("kristal", 1)));
        // Blackhole: pure jackpot pool.
        POOLS.put("blackhole", List.of(
                new WeightedDrop("night_star", 2),
                new WeightedDrop("gravi", 2),
                new WeightedDrop("meduza", 2),
                new WeightedDrop("kristal", 1)));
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

    /** Global fallback: every artefact weighted by rarity tier. */
    public static List<WeightedDrop> globalPool() {
        List<WeightedDrop> pool = new ArrayList<>();
        // 12 common x10.
        for (String id : new String[]{"batareyka", "bengal", "moonlight", "snejinka",
                "vspyshka_electra", "kaplya", "mamybusi", "ogneny_shar",
                "plamya", "solnce", "vslezy", "koluchka"}) {
            pool.add(new WeightedDrop(id, 10));
        }
        // 14 uncommon x4.
        for (String id : new String[]{"dusha", "gnilec", "jelch_kamnya", "krov_kamnya",
                "lomot_masa", "prujina", "plenka", "puzir", "sliz", "sliznyak",
                "slyda", "studen", "svetlyak", "ulitka"}) {
            pool.add(new WeightedDrop(id, 4));
        }
        // 7 rare x2, 1 epic x1.
        for (String id : new String[]{"kametsvet", "meduza", "night_star",
                "goldfish", "gravi", "vivert", "yantar"}) {
            pool.add(new WeightedDrop(id, 2));
        }
        pool.add(new WeightedDrop("kristal", 1));
        return Collections.unmodifiableList(pool);
    }

    public static int totalWeight(List<WeightedDrop> pool) {
        int total = 0;
        for (WeightedDrop drop : pool) {
            total += Math.max(1, drop.weight());
        }
        return total;
    }

    /** Weighted roll of one artefact id inside the anomaly pool. */
    public static String rollArtefactId(Random random, String anomalyId) {
        List<WeightedDrop> pool = poolFor(anomalyId);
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

    private static double clampChance(double chance) {
        if (Double.isNaN(chance)) {
            return 0.0D;
        }
        return Math.min(1.0D, Math.max(0.0D, chance));
    }
}
