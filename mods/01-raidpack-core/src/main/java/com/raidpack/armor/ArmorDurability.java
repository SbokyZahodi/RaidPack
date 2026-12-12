package com.raidpack.armor;

import com.raidpack.combat.PlayerHitZone;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;

/**
 * Pure armor durability, stepped degradation, wear accumulation and repair pricing rules.
 * Suits never vanish at zero durability; instead they drop through five protection tiers.
 */
public final class ArmorDurability {
    public static final String WEAR_ACC_KEY = "project_y_armor_wear_acc";
    private static final float WEAR_PER_DAMAGE = 1.15F;
    private static final float FULL_REPAIR_PRICE_SHARE = 0.45F;
    private static final float UPGRADE_REPAIR_SURCHARGE = 0.02F;
    private static final float CRITICAL_REPAIR_PENALTY = 1.15F;
    private static final float CRITICAL_THRESHOLD = 0.15F;
    private static final int MIN_REPAIR_STEP = 100;
    private static final float STASH_MIN_CONDITION = 0.25F;

    public record RepairResult(ItemStack stack, int spentRoubles, int restoredPoints) { }

    private ArmorDurability() {
    }

    /** Remaining durability fraction in [0..1]; undamaged or non-damageable items return 1.0. */
    public static float conditionRatio(ItemStack armor) {
        if (armor == null || armor.isEmpty() || !armor.isDamageableItem()) {
            return 1.0F;
        }
        int max = armor.getMaxDamage();
        if (max <= 0) {
            return 1.0F;
        }
        int damage = Math.max(0, Math.min(max, armor.getDamageValue()));
        return 1.0F - (float) damage / max;
    }

    /**
     * Six-step gradual protection factor:
     * 100-80% -> 1.00, 79-60% -> 0.92, 59-40% -> 0.80,
     * 39-20% -> 0.62, 19-1% -> 0.35, 0% -> 0.00.
     */
    public static float protectionFactor(int damageValue, int maxDamage) {
        if (maxDamage <= 0 || damageValue <= 0) {
            return 1.0F;
        }
        if (damageValue >= maxDamage) {
            return 0.0F;
        }
        long remaining = (long) maxDamage - damageValue;
        long max = maxDamage;
        if (remaining * 100L >= 80L * max) {
            return 1.0F;
        }
        if (remaining * 100L >= 60L * max) {
            return 0.92F;
        }
        if (remaining * 100L >= 40L * max) {
            return 0.80F;
        }
        if (remaining * 100L >= 20L * max) {
            return 0.62F;
        }
        return 0.35F;
    }

    public static float protectionFactor(ItemStack armor) {
        if (armor == null || armor.isEmpty() || !armor.isDamageableItem()) {
            return 1.0F;
        }
        return protectionFactor(armor.getDamageValue(), armor.getMaxDamage());
    }

    /** Applies the durability step multiplier to every protection axis. */
    public static ArmorStats applyDurability(ArmorStats stats, float factor) {
        if (stats == null || factor >= 0.9999F) {
            return stats;
        }
        float f = Math.max(0.0F, Math.min(1.0F, factor));
        return new ArmorStats(
                stats.durability(),
                stats.bullet() * f,
                stats.mutant() * f,
                stats.bio() * f,
                stats.thermal() * f,
                stats.radiation() * f,
                stats.psi() * f);
    }

    /** Fractional durability wear for one raw incoming hit before armor reduction. */
    public static float wearForDamage(ArmorStats.DamageCategory category, PlayerHitZone zone, float rawDamage) {
        if (category == null || rawDamage <= 0.0F) {
            return 0.0F;
        }
        float categoryFactor = switch (category) {
            case BULLET -> 1.00F;
            case MUTANT -> 1.25F;
            case ANOMALY -> 1.10F;
            case FIRE -> 0.85F;
            case OTHER -> 0.00F;
        };
        if (categoryFactor <= 0.0F) {
            return 0.0F;
        }
        float zoneFactor = zone == null ? 1.00F : switch (zone) {
            case HEAD -> 1.10F;
            case BODY -> 1.00F;
            case ARM, LEG -> 0.65F;
        };
        return rawDamage * WEAR_PER_DAMAGE * categoryFactor * zoneFactor;
    }

    /**
     * Accumulates fractional wear on the stack without destroying it at zero durability.
     * Returns true when the integer damage value changed.
     */
    public static boolean applyWear(ItemStack armor, float wear) {
        if (armor == null || armor.isEmpty() || !armor.isDamageableItem() || wear <= 0.0F) {
            return false;
        }
        int max = armor.getMaxDamage();
        if (max <= 0) {
            return false;
        }
        int current = armor.getDamageValue();
        if (current >= max) {
            return false;
        }
        CompoundTag tag = armor.getOrCreateTag();
        float acc = Math.max(0.0F, tag.getFloat(WEAR_ACC_KEY)) + wear;
        int whole = (int) acc;
        if (whole <= 0) {
            tag.putFloat(WEAR_ACC_KEY, acc);
            return false;
        }
        int next = Math.min(max, current + whole);
        armor.setDamageValue(next);
        if (next >= max) {
            tag.remove(WEAR_ACC_KEY);
        } else {
            tag.putFloat(WEAR_ACC_KEY, acc - whole);
        }
        return next != current;
    }

    /** Damage for a stash-found suit: remaining condition rolls uniformly in [STASH_MIN_CONDITION, 1). */
    static int stashWearDamage(int maxDamage, double roll) {
        if (maxDamage <= 0) return 0;
        if (!Double.isFinite(roll) || roll < 0.0D || roll >= 1.0D) {
            throw new IllegalArgumentException("Loot roll must be in [0, 1)");
        }
        float condition = (float) (STASH_MIN_CONDITION + roll * (1.0D - STASH_MIN_CONDITION));
        int wear = Math.round(maxDamage * (1.0F - condition));
        return Math.min(maxDamage - 1, Math.max(1, wear));
    }

    /**
     * Random wear for a stash-found suit: remaining condition rolls uniformly in
     * [STASH_MIN_CONDITION, 1), so finds spread over the 1.00/0.75/0.50 protection
     * tiers, never arrive factory-new and never drop to the scrap tier. Applies
     * direct damage without the fractional wear accumulator: combat wear starts clean.
     */
    public static boolean applyStashWear(ItemStack armor, RandomSource random) {
        if (armor == null || armor.isEmpty() || !armor.isDamageableItem() || random == null) {
            return false;
        }
        int damage = stashWearDamage(armor.getMaxDamage(), random.nextDouble());
        if (damage <= 0) {
            return false;
        }
        armor.setDamageValue(damage);
        return true;
    }

    /** Baseline cost to restore a suit from 0% to 100%, before critical-wear penalty. */
    public static int fullRepairCost(ArmorProfile profile, ArmorProgression.State state) {
        if (profile == null) {
            return 10_000;
        }
        int upgrades = state == null ? 0 : state.count();
        double raw = profile.price() * FULL_REPAIR_PRICE_SHARE * (1.0 + UPGRADE_REPAIR_SURCHARGE * upgrades);
        return Math.max(MIN_REPAIR_STEP, (int) Math.round(raw / MIN_REPAIR_STEP) * MIN_REPAIR_STEP);
    }

    /** Full repair price for the current damage on this stack (0 if undamaged). */
    public static int repairCost(ItemStack armor) {
        if (armor == null || armor.isEmpty() || !armor.isDamageableItem() || !armor.isDamaged()) {
            return 0;
        }
        int max = Math.max(1, armor.getMaxDamage());
        int damage = Math.min(max, armor.getDamageValue());
        float damageRatio = (float) damage / max;
        float remainingRatio = 1.0F - damageRatio;
        float penalty = remainingRatio < CRITICAL_THRESHOLD ? CRITICAL_REPAIR_PENALTY : 1.0F;
        int baseFull = fullRepairCost(ArmorProgression.profile(armor), ArmorProgression.state(armor));
        int rounded = (int) Math.round(baseFull * damageRatio * penalty / MIN_REPAIR_STEP) * MIN_REPAIR_STEP;
        return Math.max(MIN_REPAIR_STEP, rounded);
    }

    /**
     * Repairs the suit up to {@code maxBudgetRoubles}, preserving all NBT upgrades and tags.
     * Supports both full and partial repair.
     */
    public static RepairResult repair(ItemStack armor, int maxBudgetRoubles) {
        if (armor == null || armor.isEmpty() || !armor.isDamageableItem() || !armor.isDamaged()
                || maxBudgetRoubles < MIN_REPAIR_STEP) {
            return new RepairResult(armor, 0, 0);
        }
        int damage = armor.getDamageValue();
        int fullCost = repairCost(armor);
        if (maxBudgetRoubles >= fullCost) {
            ItemStack copy = armor.copy();
            copy.setDamageValue(0);
            if (copy.hasTag()) {
                copy.getTag().remove(WEAR_ACC_KEY);
            }
            return new RepairResult(copy, fullCost, damage);
        }
        int restore = (int) Math.floor((double) damage * maxBudgetRoubles / fullCost);
        if (restore <= 0) {
            return new RepairResult(armor, 0, 0);
        }
        int spent = (int) Math.ceil((double) fullCost * restore / damage / MIN_REPAIR_STEP) * MIN_REPAIR_STEP;
        spent = Math.max(MIN_REPAIR_STEP, Math.min(maxBudgetRoubles, spent));
        ItemStack copy = armor.copy();
        copy.setDamageValue(Math.max(0, damage - restore));
        if (copy.hasTag()) {
            copy.getTag().remove(WEAR_ACC_KEY);
        }
        return new RepairResult(copy, spent, restore);
    }
}
