package com.example.examplemod.armor;

import net.minecraft.util.RandomSource;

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
        check(ArmorModifications.title("").equals("Нет") && ArmorModifications.title(null).equals("Нет"),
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
        ArmorStats base = new ArmorStats(0.05F, 500, 0.40F, 0.30F, 0.25F, 0.20F, 0.50F, 0.10F);
        ArmorStats plated = ArmorModifications.adjusted("plates", base);
        check(plated != null && Math.abs(plated.bullet() - 0.45F) < 1e-4F,
                "plates must add 5% bullet protection");
        check(plated.mutant() == base.mutant() && plated.durability() == base.durability()
                        && plated.knockbackResistance() == base.knockbackResistance()
                        && plated.bio() == base.bio() && plated.thermal() == base.thermal()
                        && plated.radiation() == base.radiation() && plated.psi() == base.psi(),
                "plates must not touch other suit numbers");
        ArmorStats high = new ArmorStats(0.05F, 500, 0.93F, 0.30F, 0.25F, 0.20F, 0.50F, 0.10F);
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

        System.out.println("ArmorModifierTest OK: 4 modules, legacy migration, random pool and math hold.");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
