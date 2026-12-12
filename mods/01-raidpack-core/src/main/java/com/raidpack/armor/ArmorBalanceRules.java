package com.raidpack.armor;

import com.raidpack.pda.RatingProgression.Rank;

import java.util.Objects;

import static com.raidpack.armor.ArmorProfile.Breathing;
import static com.raidpack.armor.ArmorProfile.SuitClass;

/** Shared rank/role budgets and stat-only prices, independent of item registration. */
public final class ArmorBalanceRules {
    public static final int MIN_PRICE = 8_000;
    public static final int PRICE_STEP = 1_000;

    private ArmorBalanceRules() {
    }

    /** Maximum combined physical protection (suit + artefacts + sprint perks) by suit class. */
    public static float physicalProtectionCap(SuitClass role) {
        if (role == null) {
            return 0.25F;
        }
        return switch (role) {
            case COMBAT -> 0.80F;
            case COMBINED -> 0.65F;
            case SCIENTIFIC -> 0.50F;
            case CLOTHING -> 0.35F;
        };
    }

    /** Maximum stock stats. Workshop bonuses are applied afterwards, as before. */
    public static ArmorStats limits(Rank rank, SuitClass role, Breathing breathing) {
        Objects.requireNonNull(rank, "rank");
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(breathing, "breathing");
        int tier = switch (rank) {
            case NOVICE -> 0;
            case EXPERIENCED -> 1;
            case VETERAN -> 2;
            case MASTER, LEGEND -> 3; // No Legend suits; future ones cannot bypass the Master ceiling.
        };
        ArmorStats cap = switch (role) {
            case CLOTHING -> new ArmorStats(450, 0.15F, 0.25F,
                    0.25F, 0.25F, 0.25F, 0.15F);
            case COMBAT -> switch (tier) {
                case 0 -> new ArmorStats(450, 0.20F, 0.25F, 0.25F, 0.25F, 0.25F, 0.15F);
                case 1 -> new ArmorStats(750, 0.45F, 0.40F, 0.45F, 0.40F, 0.45F, 0.30F);
                case 2 -> new ArmorStats(1100, 0.58F, 0.54F, 0.52F, 0.48F, 0.52F, 0.35F);
                default -> new ArmorStats(1800, 0.65F, 0.60F, 0.55F, 0.50F, 0.55F, 0.40F);
            };
            case COMBINED -> switch (tier) {
                case 0 -> new ArmorStats(450, 0.20F, 0.25F, 0.25F, 0.35F, 0.25F, 0.20F);
                case 1 -> new ArmorStats(650, 0.35F, 0.32F, 0.65F, 0.55F, 0.65F, 0.45F);
                case 2 -> new ArmorStats(900, 0.48F, 0.44F, 0.82F, 0.70F, 0.82F, 0.62F);
                default -> new ArmorStats(1400, 0.58F, 0.52F, 0.85F, 0.82F, 0.85F, 0.76F);
            };
            case SCIENTIFIC -> switch (tier) {
                case 0 -> new ArmorStats(450, 0.10F, 0.15F, 0.25F, 0.35F, 0.25F, 0.20F);
                case 1 -> new ArmorStats(550, 0.18F, 0.22F, 0.80F, 0.60F, 0.80F, 0.50F);
                case 2 -> new ArmorStats(750, 0.25F, 0.28F, 0.92F, 0.85F, 0.92F, 0.75F);
                default -> new ArmorStats(1000, 0.34F, 0.36F, 0.95F, 0.95F, 0.95F, 0.95F);
            };
        };
        // A helmet/visor alone cannot seal breathing. Filters stop at level 2;
        // level 3 bio/radiation protection requires a closed circuit.
        float seal = switch (breathing) {
            case NONE -> 0.25F;
            case FILTER -> 0.85F;
            case CLOSED_CIRCUIT -> ArmorStats.MAX_PROTECTION;
        };
        return new ArmorStats(cap.durability(), cap.bullet(), cap.mutant(),
                Math.min(cap.bio(), seal), cap.thermal(), Math.min(cap.radiation(), seal), cap.psi());
    }

    /** Applies the same limits to original suits and imported variants. */
    public static ArmorStats constrain(ArmorStats stats, Rank rank, SuitClass role, Breathing breathing) {
        Objects.requireNonNull(stats, "stats");
        ArmorStats cap = limits(rank, role, breathing);
        return new ArmorStats(Math.min(stats.durability(), cap.durability()),
                Math.min(stats.bullet(), cap.bullet()), Math.min(stats.mutant(), cap.mutant()),
                Math.min(stats.bio(), cap.bio()), Math.min(stats.thermal(), cap.thermal()),
                Math.min(stats.radiation(), cap.radiation()), Math.min(stats.psi(), cap.psi()));
    }

    /**
     * Prices only the final stock stats: no rank, rarity or model surcharges.
     * Physical protection buys extra effective HP; contamination buys fractional
     * dose reduction plus the actual 30/60/90% neutralization steps. The anomaly
     * average is not billed again. Durability has diminishing returns.
     */
    public static int price(ArmorStats stats) {
        Objects.requireNonNull(stats, "stats");
        double protection = 70_000 * extraHits(stats.bullet()) + 30_000 * extraHits(stats.mutant())
                + 18_000 * hazardValue(stats.bio()) + 14_000 * hazardValue(stats.thermal())
                + 18_000 * hazardValue(stats.radiation()) + 14_000 * hazardValue(stats.psi());
        double service = 0.75 + 0.25 * Math.sqrt(stats.durability() / 250.0);
        long rounded = Math.round((4_000 + protection * service) / PRICE_STEP) * PRICE_STEP;
        return (int) Math.max(MIN_PRICE, rounded);
    }

    private static double extraHits(float protection) {
        return protection / (1.0 - protection);
    }

    private static double hazardValue(float protection) {
        int level = ArmorStats.protectionLevel(protection);
        return protection + 0.20 * level * level;
    }
}
