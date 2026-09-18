package com.example.examplemod.armor;

import com.example.examplemod.content.LegacyArmorBalance;
import com.example.examplemod.content.LegacyArmorDefinition;
import com.example.examplemod.infection.InfectionType;

/**
 * Framework-free regression check for the armor balance pass.
 * Pure Java: does not bootstrap Forge or launch Minecraft.
 * Run via {@code armorBalanceTest} (wired into {@code check}).
 */
public final class ArmorBalanceTest {
    private ArmorBalanceTest() {
    }

    public static void main(String[] args) {
        // --- Pure ArmorStats math ---
        ArmorStats stats = new ArmorStats(6, 1.5F, 0.05F, 500, 0.40F, 0.30F, 0.25F, 0.20F, 0.50F, 0.10F);
        check(Math.abs(stats.scaleDamage(ArmorStats.DamageCategory.BULLET, 10.0F) - 6.0F) < 1e-4F,
                "bullet scaling is wrong");
        check(Math.abs(stats.scaleDamage(ArmorStats.DamageCategory.MUTANT, 10.0F) - 7.0F) < 1e-4F,
                "mutant scaling is wrong");
        check(stats.scaleInfection(InfectionType.RADIATION, 20) == 10,
                "radiation scaling is wrong");
        check(stats.scaleInfection(InfectionType.BIO, 1) == 1,
                "small ticks must still leak at 25% protection");
        ArmorStats sealed = new ArmorStats(6, 2.0F, 0.05F, 650, 0.35F, 0.30F, 0.85F, 0.80F, 0.85F, 0.75F);
        check(sealed.scaleInfection(InfectionType.RADIATION, 1) == 0,
                "85% protection must fully resist a 1-point tick");
        float anomaly = sealed.anomalyProtection();
        check(Math.abs(anomaly - (0.85F + 0.80F + 0.85F) / 3.0F) < 1e-4F,
                "anomaly protection must average bio/thermal/radiation");
        expectIllegal(() -> new ArmorStats(6, 1.0F, 0.0F, 500, 1.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F),
                "full immunity must be rejected");

        // --- Full 28-suit table (pure data, no Forge bootstrap) ---
        var definitions = LegacyArmorBalance.DEFINITIONS;
        check(definitions.size() == 28, "expected 28 armor definitions, got " + definitions.size());
        long distinct = definitions.stream().map(LegacyArmorDefinition::id).distinct().count();
        check(distinct == 28, "armor ids must be unique");
        for (LegacyArmorDefinition def : definitions) {
            ArmorStats suit = def.stats();
            check(suit.defense() >= 2 && suit.defense() <= 10, def.id() + ": defense out of band");
            check(suit.bullet() <= 0.65F, def.id() + ": bullet over cap");
            check(suit.mutant() <= 0.60F, def.id() + ": mutant over cap");
            check(suit.radiation() <= ArmorStats.MAX_PROTECTION, def.id() + ": radiation over ceiling");
        }

        // --- Spot checks: triangle anchors must hold their roles ---
        check(stat("kyrtka").defense() == 2, "kyrtka must stay the weakest jacket");
        check(stat("bronj").bio() == 0.0F && stat("bronj").radiation() == 0.0F,
                "bronj vest must seal nothing");
        check(stat("bronj").bullet() >= 0.45F, "bronj vest must stop bullets");
        check(stat("ozk").bullet() <= 0.10F && stat("ozk").bio() >= 0.70F,
                "ozk must trade bullets for chem sealing");
        check(stat("bulat").mutant() >= 0.60F, "bulat must be the top anti-mutant tank");
        check(stat("altyn").bullet() >= stat("bulat").bullet(), "altyn must outshoot bulat");
        check(stat("altyn").radiation() < stat("bulat").radiation(),
                "altyn must leak chem vs bulat (tradeoff)");
        check(stat("zseva").radiation() >= 0.85F && stat("zseva").psi() >= 0.70F,
                "z-seva must be the top sealer");
        check(stat("zseva").mutant() < stat("bulat").mutant(),
                "z-seva must yield claws to bulat (tradeoff)");
        check(stat("zivcas").bullet() > stat("zivcas").bio(),
                "zivcas plate must favor lead over sealing");
        check(stat("bover_balon").bio() > stat("bover").bio()
                && stat("bover_balon").bullet() <= stat("bover").bullet(),
                "tank upgrade must trade physics for chem");

        // AO ladder must rise monotonically.
        check(stat("ao1").bullet() < stat("ao2").bullet()
                && stat("ao2").bullet() < stat("ao3").bullet()
                && stat("ao3").bullet() < stat("ao4").bullet()
                && stat("ao4").bullet() < stat("ao5").bullet(),
                "AO family must ladder up in bullet protection");
        check(stat("alba_l").defense() < stat("alba_m").defense()
                && stat("alba_m").defense() < stat("alba_h").defense(),
                "Alba family must ladder up in defense");

        System.out.println("ArmorBalanceTest OK: 28 suits, math and triangle anchors hold.");
    }

    private static ArmorStats stat(String suitId) {
        LegacyArmorDefinition def = LegacyArmorBalance.definition(suitId);
        if (def == null) {
            throw new AssertionError("missing armor definition: " + suitId);
        }
        return def.stats();
    }

    private static void expectIllegal(Runnable runnable, String message) {
        try {
            runnable.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError(message);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
