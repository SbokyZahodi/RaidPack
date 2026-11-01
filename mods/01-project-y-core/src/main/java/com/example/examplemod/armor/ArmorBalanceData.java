package com.example.examplemod.armor;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Reference stat blocks for the 25 original suits, balanced against the rank
 * and role budgets in ArmorBalanceRules. Imported models specialize these
 * references; ArmorProfile owns their final constrained stats and prices.
 */
public final class ArmorBalanceData {
    // knockback, durability, bullet, mutant, bio, thermal, radiation, psi
    private static final Map<String, ArmorStats> BASE_STATS = List.of(
            new Reference("alba_h", new ArmorStats(0.10F, 800, 0.60F, 0.54F, 0.50F, 0.45F, 0.50F, 0.30F)),
            new Reference("alba_l", new ArmorStats(0.05F, 520, 0.40F, 0.36F, 0.15F, 0.30F, 0.15F, 0.10F)),
            new Reference("alba_m", new ArmorStats(0.08F, 650, 0.50F, 0.46F, 0.45F, 0.40F, 0.45F, 0.25F)),
            new Reference("albatros_scout", new ArmorStats(0.05F, 650, 0.44F, 0.40F, 0.75F, 0.65F, 0.75F, 0.55F)),
            // Heavy helmet and plates, without a gas mask.
            new Reference("altyn", new ArmorStats(0.12F, 900, 0.58F, 0.54F, 0.15F, 0.25F, 0.15F, 0.10F)),
            // Artifact hunters: modest plates, progressively better environmental protection.
            new Reference("ao1", new ArmorStats(0.00F, 380, 0.20F, 0.24F, 0.25F, 0.25F, 0.25F, 0.10F)),
            new Reference("ao2", new ArmorStats(0.03F, 450, 0.30F, 0.28F, 0.45F, 0.35F, 0.45F, 0.25F)),
            new Reference("ao3", new ArmorStats(0.05F, 550, 0.38F, 0.34F, 0.60F, 0.50F, 0.60F, 0.40F)),
            new Reference("ao4", new ArmorStats(0.06F, 650, 0.42F, 0.38F, 0.75F, 0.65F, 0.75F, 0.50F)),
            new Reference("ao5", new ArmorStats(0.08F, 750, 0.48F, 0.44F, 0.85F, 0.75F, 0.85F, 0.65F)),
            new Reference("atlas", new ArmorStats(0.04F, 500, 0.22F, 0.24F, 0.75F, 0.65F, 0.75F, 0.60F)),
            new Reference("berill", new ArmorStats(0.08F, 550, 0.45F, 0.38F, 0.15F, 0.25F, 0.15F, 0.05F)),
            // Open protective overalls; the tank version adds a sealed mask and hoses.
            new Reference("bover", new ArmorStats(0.00F, 400, 0.18F, 0.26F, 0.25F, 0.35F, 0.25F, 0.10F)),
            new Reference("bover_balon", new ArmorStats(0.02F, 550, 0.18F, 0.22F, 0.90F, 0.65F, 0.90F, 0.45F)),
            // Pure bullet vest: stops lead, seals nothing.
            new Reference("bronj", new ArmorStats(0.05F, 420, 0.38F, 0.20F, 0.0F, 0.0F, 0.0F, 0.0F)),
            // Heavy filtered assault suit; environmental protection stays below combined suits.
            new Reference("bulat", new ArmorStats(0.12F, 950, 0.56F, 0.52F, 0.50F, 0.45F, 0.50F, 0.30F)),
            new Reference("gorka", new ArmorStats(0.00F, 300, 0.08F, 0.15F, 0.05F, 0.10F, 0.05F, 0.00F)),
            // Rookie jacket: weakest overall, still better than naked vs claws.
            new Reference("kyrtka", new ArmorStats(0.00F, 250, 0.05F, 0.10F, 0.00F, 0.05F, 0.00F, 0.00F)),
            // Master combat armor: the heaviest plate coverage in the line-up.
            new Reference("legion", new ArmorStats(0.15F, 1100, 0.65F, 0.60F, 0.55F, 0.50F, 0.55F, 0.40F)),
            // Chem cloak: seals bio/radiation, cardboard vs bullets.
            new Reference("ozk", new ArmorStats(0.00F, 350, 0.05F, 0.12F, 0.60F, 0.45F, 0.60F, 0.10F)),
            // Armored combined suit: high combat and anomaly protection, below science sealing.
            new Reference("rigel", new ArmorStats(0.10F, 850, 0.55F, 0.50F, 0.75F, 0.70F, 0.75F, 0.65F)),
            // Original Experienced rank: stronger sealing than AO-2, weaker plates.
            new Reference("seva", new ArmorStats(0.03F, 550, 0.18F, 0.22F, 0.60F, 0.50F, 0.60F, 0.45F)),
            // Sealed visor suit, not a novice cloth jacket.
            new Reference("tonga", new ArmorStats(0.02F, 600, 0.22F, 0.24F, 0.90F, 0.80F, 0.90F, 0.65F)),
            new Reference("zarya", new ArmorStats(0.02F, 400, 0.26F, 0.28F, 0.20F, 0.25F, 0.20F, 0.10F)),
            // Armored sealed system: costly Master combined suit.
            new Reference("zivcas", new ArmorStats(0.10F, 900, 0.58F, 0.52F, 0.85F, 0.75F, 0.85F, 0.70F))
    ).stream().collect(Collectors.toUnmodifiableMap(Reference::id, Reference::stats));

    private record Reference(String id, ArmorStats stats) {
    }

    private ArmorBalanceData() {
    }

    /** Reference stat block of a balance-reference suit id, or {@code null}. */
    public static ArmorStats stats(String baseId) {
        return baseId == null ? null : BASE_STATS.get(baseId);
    }

    static {
        for (Stalcraft2019ArmorData.Addition addition : Stalcraft2019ArmorData.ADDITIONS) {
            Objects.requireNonNull(stats(addition.baseId()),
                    "Unknown balance reference: " + addition.baseId());
        }
    }
}
