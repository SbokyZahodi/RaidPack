package com.raidpack.armor;

import com.raidpack.infection.InfectionTier;
import com.raidpack.infection.InfectionType;
import com.raidpack.inventory.ProjectYArmorStorage;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-suit gameplay protection numbers shared by every module.
 *
 * <p>A suit carries two independent axes requested by the armor balance
 * pass:</p>
 * <ul>
 *   <li>{@code bullet}/{@code mutant} — fractional reduction applied
 *   in {@link ArmorProtectionEvents} on the raw damage amount, so bulletproof
 *   vests and claw padding can differ;</li>
 *   <li>{@code bio}/{@code thermal}/{@code radiation}/{@code psi} —
 *   fractional reduction of the matching {@link InfectionType} channel in
 *   {@code PlayerInfections}. Every 30% of one channel equals one protection
 *   level; a level at or above the source's {@link InfectionTier} fully
 *   neutralizes the dose. Anomaly discharge ({@code magic} damage) is
 *   reduced by the average of bio/thermal/radiation, fire damage by thermal
 *   alone.</li>
 * </ul>
 *
 * <p>Suits carry no vanilla armor points: damage reduction comes only from
 * the fractions above, so the classic armor bar stays empty.</p>
 *
 * <p>All fractions are {@code 0..0.95}: direct hits always retain damage.
 * Contamination at or below the suit's level is neutralized; higher-tier
 * doses are reduced by the fraction. Values are
 * registered per suit id ({@code kyrtka}, {@code seva}, ...) by the content
 * module; lookup by item parses {@code raidpack:legacy_armor_<id>} without
 * depending on content classes.</p>
 */
public record ArmorStats(int durability,
                         float bullet, float mutant,
                         float bio, float thermal, float radiation, float psi) {
    /** Hard ceiling: even the best sealed suit leaks 5% through. */
    public static final float MAX_PROTECTION = 0.95F;
    public static final String SUIT_PREFIX = "raidpack:legacy_armor_";

    private static final Map<String, ArmorStats> BY_SUIT = new ConcurrentHashMap<>();

    public ArmorStats {
        if (durability <= 0) {
            throw new IllegalArgumentException("durability must be positive: " + durability);
        }
        checkFraction("bullet", bullet);
        checkFraction("mutant", mutant);
        checkFraction("bio", bio);
        checkFraction("thermal", thermal);
        checkFraction("radiation", radiation);
        checkFraction("psi", psi);
    }

    private static void checkFraction(String name, float value) {
        if (Float.isNaN(value) || value < 0.0F || value > MAX_PROTECTION) {
            throw new IllegalArgumentException(name + " protection out of range 0.." + MAX_PROTECTION + ": " + value);
        }
    }

    /** Zero-protection fallback for unknown or missing suits. */
    public static ArmorStats none() {
        return new ArmorStats(500, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F);
    }

    public static void register(String suitId, ArmorStats stats) {
        if (suitId == null || suitId.isBlank() || stats == null) {
            throw new IllegalArgumentException("suit registration needs an id and stats");
        }
        BY_SUIT.put(suitId, stats);
    }

    public static ArmorStats get(String suitId) {
        return suitId == null ? null : BY_SUIT.get(suitId);
    }

    public static Map<String, ArmorStats> all() {
        return Collections.unmodifiableMap(BY_SUIT);
    }

    /** Fractional protection against one contamination channel. */
    public float infectionProtection(InfectionType type) {
        if (type == null) {
            return 0.0F;
        }
        return switch (type) {
            case BIO -> bio;
            case THERMAL -> thermal;
            case RADIATION -> radiation;
            case PSI -> psi;
        };
    }

    /**
     * Suit protection ladder: level 1 at 30%, 2 at 60%, 3 at 90% and 4 at
     * exactly 100%. Bare fractions still scale doses; the ladder only decides
     * whether a dose is neutralized outright.
     */
    public static int protectionLevel(float fraction) {
        int percent = Float.isNaN(fraction) ? 0
                : Math.round(Math.min(1.0F, Math.max(0.0F, fraction)) * 100.0F);
        if (percent >= 100) {
            return 4;
        }
        if (percent >= 90) {
            return 3;
        }
        if (percent >= 60) {
            return 2;
        }
        if (percent >= 30) {
            return 1;
        }
        return 0;
    }

    /** Suit level in one contamination channel. */
    public int infectionProtectionLevel(InfectionType type) {
        return protectionLevel(infectionProtection(type));
    }

    /**
     * True when the suit level reaches the dose tier: the channel dose
     * cannot enter at all and recovery keeps running inside the field.
     */
    public boolean neutralizes(InfectionType type, InfectionTier tier) {
        return tier != null && infectionProtectionLevel(type) >= tier.requiredLevel();
    }

    /**
     * Fractional leak through suit protection against a source of {@code tier}:
     * 0.0 once the suit neutralizes the tier. For tiers 1-3, scales by
     * {@code sqrt((threshold - protection) / threshold)} so approaching
     * 30%/60%/90% visibly softens exposure without making unsealed zones
     * trivial; tier 4 keeps linear {@code 1 - protection} scaling.
     */
    public float infectionLeakMultiplier(InfectionType type, InfectionTier tier) {
        if (type == null) {
            return 1.0F;
        }
        InfectionTier resolved = tier == null ? InfectionTier.DEFAULT : tier;
        if (neutralizes(type, resolved)) {
            return 0.0F;
        }
        float protection = infectionProtection(type);
        if (resolved == InfectionTier.TIER_4) {
            return Math.max(0.0F, Math.min(1.0F, 1.0F - protection));
        }
        float threshold = resolved.neutralizeThreshold();
        if (threshold <= 0.0F) {
            return 0.0F;
        }
        float deficit = Math.max(0.0F, Math.min(1.0F, (threshold - protection) / threshold));
        return (float) Math.sqrt(deficit);
    }

    /**
     * Anomaly discharge reduction: average of the three environmental
     * channels. Psi is excluded — controllers are not anomalies.
     */
    public float anomalyProtection() {
        return (bio + thermal + radiation) / 3.0F;
    }

    /** Scales one contamination tick, rounded; 0 means fully resisted. */
    public int scaleInfection(InfectionType type, int amount) {
        if (type == null || amount <= 0) {
            return amount;
        }
        return Math.max(0, Math.round(amount * (1.0F - infectionProtection(type))));
    }

    /** Suit protection fraction for one damage category, 0 for OTHER. */
    public float protectionFor(DamageCategory category) {
        if (category == null) {
            return 0.0F;
        }
        return switch (category) {
            case BULLET -> bullet;
            case MUTANT -> mutant;
            case ANOMALY -> anomalyProtection();
            case FIRE -> thermal;
            case OTHER -> 0.0F;
        };
    }

    /** Scales direct damage of one category. */
    public float scaleDamage(DamageCategory category, float amount) {
        if (category == null || amount <= 0.0F) {
            return amount;
        }
        return Math.max(0.0F, amount * (1.0F - protectionFor(category)));
    }

    /** Suit id worn by a living entity, or {@code null} when unknown. */
    public static String wornSuitId(LivingEntity entity) {
        if (entity == null) {
            return null;
        }
        try {
            if (entity instanceof Player player) {
                ItemStack detached = ProjectYArmorStorage.loadFor(player).getArmor();
                String suit = suitIdOf(detached);
                if (suit != null) {
                    return suit;
                }
            }
            return suitIdOf(entity.getItemBySlot(EquipmentSlot.CHEST));
        } catch (Exception ignored) {
            // Registry/NBT not bootstrapped (unit tests): treat as no armor.
            return null;
        }
    }

    public static ArmorStats wornStats(LivingEntity entity) {
        String suitId = wornSuitId(entity);
        if (suitId == null) {
            return null;
        }
        return BY_SUIT.get(suitId);
    }

    /** Infection multiplier for a player after raw suit reduction (1.0 = none). */
    public static float infectionMultiplier(Player player, InfectionType type) {
        return infectionMultiplier(player, type, InfectionTier.TIER_4);
    }

    /** Tier-aware infection leak multiplier for a player (1.0 = unprotected, 0.0 = neutralized). */
    public static float infectionMultiplier(Player player, InfectionType type, InfectionTier tier) {
        ArmorStats stats = ArmorModifications.effectiveStats(player);
        if (stats == null || type == null) {
            return 1.0F;
        }
        return stats.infectionLeakMultiplier(type, tier);
    }

    /** Parses {@code raidpack:legacy_armor_<id>} item ids without content imports. */
    public static String suitIdOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        try {
            var key = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(stack.getItem());
            if (key == null || !"raidpack".equals(key.getNamespace())) {
                return null;
            }
            String path = key.getPath();
            if (!path.startsWith("legacy_armor_")) {
                return null;
            }
            String suitId = path.substring("legacy_armor_".length());
            return suitId.isEmpty() ? null : suitId;
        } catch (Exception ignored) {
            return null;
        }
    }

    /** Damage categories with per-suit reduction in {@link ArmorProtectionEvents}. */
    public enum DamageCategory {
        BULLET,
        MUTANT,
        ANOMALY,
        FIRE,
        OTHER
    }
}
