package com.raidpack.armor;

import net.minecraft.util.RandomSource;
import net.minecraft.client.resources.language.I18n;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Framework-free regression check for the suit modification pass.
 * Pure Java: does not bootstrap Forge or launch Minecraft.
 * Run via {@code armorModifierTest} (wired into {@code check}).
 */
public final class ArmorModifierTest {
    private ArmorModifierTest() {
    }

    public static void main(String[] args) {
        ArmorProgressionTest.run();
        // --- Module table ---
        List<String> ids = ArmorModifications.IDS;
        check(ids.size() == 4, "expected 4 modules, got " + ids.size());
        check(new HashSet<>(ids).size() == ids.size(), "module ids must be unique");
        check(ids.equals(ArmorModifications.pool()), "pool() must mirror IDS");
        Set<String> titles = new HashSet<>();
        Set<String> descriptions = new HashSet<>();
        for (String id : ids) {
            check(ArmorModifications.valid(id), "module must be valid: " + id);
            String title = ArmorModifications.title(id);
            String description = ArmorModifications.description(id);
            check(title != null && !title.isBlank(), id + ": missing title");
            check(description != null && !description.isBlank(), id + ": missing description");
            check(titles.add(title), id + ": duplicate title");
            check(descriptions.add(description), id + ": duplicate description");
        }
        check(!ArmorModifications.valid(null) && !ArmorModifications.valid("mobility")
                        && !ArmorModifications.valid("regeneration") && !ArmorModifications.valid("unknown"),
                "legacy and unknown ids must not be installable");

        // --- Legacy id migration (pure string mapping: no item registry needed) ---
        check(ArmorModifications.canonical("mobility").equals("lightweight"),
                "mobility must map to lightweight");
        check(ArmorModifications.canonical("regeneration").equals("life_support"),
                "regeneration must map to life_support");
        check(ArmorModifications.canonical("plates").equals("plates"),
                "current ids must stay unchanged");
        check(ArmorModifications.canonical("garbage").isEmpty(), "unknown ids must map to empty");
        check(ArmorModifications.canonical(null).isEmpty() && ArmorModifications.canonical("").isEmpty(),
                "missing ids must map to empty");
        check(ArmorModifications.title("").equals(I18n.get("g5.armor.mod.none")) && ArmorModifications.title(null).equals(I18n.get("g5.armor.mod.none")),
                "an empty slot must read as no module");
        check(!ArmorModifications.description("").isBlank(),
                "an empty slot must still describe its absence");

        // --- Random pool: never repeats the installed module ---
        RandomSource random = RandomSource.create(1L);
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            String picked = ArmorModifications.randomId("plates", random);
            check(!picked.equals("plates"), "randomId must not repeat the current module");
            check(ArmorModifications.valid(picked), "randomId returned an unknown module: " + picked);
            seen.add(picked);
        }
        check(seen.size() == 3, "all three alternatives must be reachable, saw " + seen);
        seen.clear();
        for (int i = 0; i < 200; i++) {
            seen.add(ArmorModifications.randomId("", random));
        }
        check(seen.size() == 4, "an empty slot must offer every module, saw " + seen);
        seen.clear();
        for (int i = 0; i < 200; i++) {
            seen.add(ArmorModifications.randomId(null, random));
        }
        check(seen.size() == 4, "a missing module must offer every module, saw " + seen);

        // --- Protection math ---
        ArmorStats base = new ArmorStats(500, 0.40F, 0.30F, 0.25F, 0.20F, 0.50F, 0.10F);
        ArmorStats plated = ArmorModifications.adjusted("plates", base);
        check(plated != null && Math.abs(plated.bullet() - 0.45F) < 1e-4F,
                "plates must add 5% bullet protection");
        check(plated.mutant() == base.mutant() && plated.durability() == base.durability()
                        && plated.bio() == base.bio() && plated.thermal() == base.thermal()
                        && plated.radiation() == base.radiation() && plated.psi() == base.psi(),
                "plates must not touch other suit numbers");
        ArmorStats high = new ArmorStats(500, 0.93F, 0.30F, 0.25F, 0.20F, 0.50F, 0.10F);
        check(ArmorModifications.adjusted("plates", high).bullet() == ArmorStats.MAX_PROTECTION,
                "plates must be capped at MAX_PROTECTION");
        check(ArmorModifications.adjusted("lightweight", base).equals(base)
                        && ArmorModifications.adjusted("life_support", base).equals(base)
                        && ArmorModifications.adjusted("ion", base).equals(base),
                "non-plate modules must not change protection");
        check(ArmorModifications.adjusted("x", null) == null, "missing stats must stay null");

        // --- Effect constants document the requested rates ---
        check(Math.abs(ArmorModifications.REGEN_PER_SECOND - 0.2F) < 1e-4F,
                "regen rate must be 0.2 HP/s");
        check(ArmorModifications.ION_UNITS_PER_SECOND == 2,
                "ion scrub must remove 2 units/s per channel");
        check(Math.abs(ArmorModifications.PLATE_BONUS - 0.05F) < 1e-4F
                        && Math.abs(ArmorModifications.SPEED_BONUS - 0.05F) < 1e-4F,
                "plate and speed bonuses must both be 5%");

        // --- Durability steps, degradation and wear math ---
        check(ArmorDurability.protectionFactor(0, 400) == 1.0F
                        && ArmorDurability.protectionFactor(80, 400) == 1.0F
                        && Math.abs(ArmorDurability.protectionFactor(81, 400) - 0.92F) < 1e-4F
                        && Math.abs(ArmorDurability.protectionFactor(160, 400) - 0.92F) < 1e-4F
                        && Math.abs(ArmorDurability.protectionFactor(161, 400) - 0.80F) < 1e-4F
                        && Math.abs(ArmorDurability.protectionFactor(240, 400) - 0.80F) < 1e-4F
                        && Math.abs(ArmorDurability.protectionFactor(241, 400) - 0.62F) < 1e-4F
                        && Math.abs(ArmorDurability.protectionFactor(320, 400) - 0.62F) < 1e-4F
                        && Math.abs(ArmorDurability.protectionFactor(321, 400) - 0.35F) < 1e-4F
                        && Math.abs(ArmorDurability.protectionFactor(399, 400) - 0.35F) < 1e-4F
                        && ArmorDurability.protectionFactor(400, 400) == 0.0F,
                "durability steps must follow 100/92/80/62/35/0");
        ArmorStats degraded = ArmorDurability.applyDurability(base, 0.50F);
        check(Math.abs(degraded.bullet() - 0.20F) < 1e-4F
                        && Math.abs(degraded.radiation() - 0.25F) < 1e-4F,
                "degradation must scale all protection axes");
        ArmorStats broken = ArmorDurability.applyDurability(base, 0.0F);
        check(broken.bullet() == 0.0F && broken.bio() == 0.0F,
                "broken armor must provide zero protection");
        check(ArmorDurability.wearForDamage(ArmorStats.DamageCategory.MUTANT, com.raidpack.combat.PlayerHitZone.BODY, 10.0F)
                        > ArmorDurability.wearForDamage(ArmorStats.DamageCategory.BULLET, com.raidpack.combat.PlayerHitZone.BODY, 10.0F),
                "mutant claws must wear armor faster than bullets");
        check(ArmorDurability.wearForDamage(ArmorStats.DamageCategory.BULLET, com.raidpack.combat.PlayerHitZone.HEAD, 10.0F)
                        > ArmorDurability.wearForDamage(ArmorStats.DamageCategory.BULLET, com.raidpack.combat.PlayerHitZone.LEG, 10.0F),
                "head hits must wear armor faster than limb hits");

        // --- Stash-found suit condition ---
        check(ArmorDurability.stashWearDamage(400, 0.0D) == 300,
                "lowest stash condition must be 25% remaining");
        check(ArmorDurability.stashWearDamage(400, 0.9999D) == 1,
                "top roll must leave only a scratch instead of a factory-new suit");
        check(ArmorDurability.stashWearDamage(400, 0.5D) == 150,
                "mid roll must land mid condition");
        check(ArmorDurability.stashWearDamage(0, 0.5D) == 0 && ArmorDurability.stashWearDamage(-7, 0.5D) == 0,
                "non-damageable suits must not gain damage");
        for (double invalid : new double[]{-0.1D, 1.0D, Double.NaN, Double.POSITIVE_INFINITY}) {
            try {
                ArmorDurability.stashWearDamage(400, invalid);
                throw new AssertionError("Invalid loot roll accepted: " + invalid);
            } catch (IllegalArgumentException expected) { }
        }
        RandomSource wearRandom = RandomSource.create(20261205L);
        int[] tiers = new int[4];
        for (int i = 0; i < 100_000; i++) {
            int damage = ArmorDurability.stashWearDamage(400, wearRandom.nextDouble());
            check(damage >= 1 && damage <= 300, "stash wear escaped its range: " + damage);
            float factor = ArmorDurability.protectionFactor(damage, 400);
            check(factor == 1.0F || Math.abs(factor - 0.92F) < 1e-4F
                            || Math.abs(factor - 0.80F) < 1e-4F || Math.abs(factor - 0.62F) < 1e-4F,
                    "stash armor must stay above the scrap protection tier: " + damage);
            int bucket = factor == 1.0F ? 0 : Math.abs(factor - 0.92F) < 1e-4F ? 1
                    : Math.abs(factor - 0.80F) < 1e-4F ? 2 : 3;
            tiers[bucket]++;
        }
        check(tiers[0] > 18_000 && tiers[1] > 18_000 && tiers[2] > 18_000 && tiers[3] > 18_000,
                "all four usable protection tiers must be reachable: " + java.util.Arrays.toString(tiers));
        check(tiers[0] < 35_000 && tiers[1] < 35_000 && tiers[2] < 35_000 && tiers[3] < 35_000,
                "stash condition must stay uniform, not pile on one tier: " + java.util.Arrays.toString(tiers));

        System.out.println("ArmorModifierTest OK: 4 modules, legacy migration, random pool, durability, stash condition and math hold.");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
