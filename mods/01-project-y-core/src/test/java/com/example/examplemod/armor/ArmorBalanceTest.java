package com.example.examplemod.armor;

import com.example.examplemod.content.LegacyArmorBalance;
import com.example.examplemod.content.LegacyArmorDefinition;
import com.example.examplemod.infection.InfectionTier;
import com.example.examplemod.infection.InfectionType;
import com.example.examplemod.pda.RatingProgression.Rank;

import static com.example.examplemod.armor.ArmorProfile.Breathing;
import static com.example.examplemod.armor.ArmorProfile.SuitClass;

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
        ArmorStats stats = new ArmorStats(0.05F, 500, 0.40F, 0.30F, 0.25F, 0.20F, 0.50F, 0.10F);
        check(Math.abs(stats.scaleDamage(ArmorStats.DamageCategory.BULLET, 10.0F) - 6.0F) < 1e-4F,
                "bullet scaling is wrong");
        check(Math.abs(stats.scaleDamage(ArmorStats.DamageCategory.MUTANT, 10.0F) - 7.0F) < 1e-4F,
                "mutant scaling is wrong");
        check(stats.scaleInfection(InfectionType.RADIATION, 20) == 10,
                "radiation scaling is wrong");
        check(stats.scaleInfection(InfectionType.BIO, 1) == 1,
                "small ticks must still leak at 25% protection");
        ArmorStats sealed = new ArmorStats(0.05F, 650, 0.35F, 0.30F, 0.85F, 0.80F, 0.85F, 0.75F);
        check(sealed.scaleInfection(InfectionType.RADIATION, 1) == 0,
                "85% protection must fully resist a 1-point tick");
        float anomaly = sealed.anomalyProtection();
        check(Math.abs(anomaly - (0.85F + 0.80F + 0.85F) / 3.0F) < 1e-4F,
                "anomaly protection must average bio/thermal/radiation");
        expectIllegal(() -> new ArmorStats(0.0F, 500, 1.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F),
                "full immunity must be rejected");

        // --- Full 25-suit table (pure data, no Forge bootstrap) ---
        var definitions = LegacyArmorBalance.DEFINITIONS;
        check(definitions.size() == 25, "expected 25 armor definitions, got " + definitions.size());
        long distinct = definitions.stream().map(LegacyArmorDefinition::id).distinct().count();
        check(distinct == 25, "armor ids must be unique");
        check(ArmorProfile.all().size() == definitions.size(), "Every profile must have a suit model");
        check(ArmorProfile.all().stream().filter(p -> p.suitClass() == SuitClass.COMBAT).count() == 6
                        && ArmorProfile.all().stream().filter(p -> p.suitClass() == SuitClass.COMBINED).count() == 12
                        && ArmorProfile.all().stream().filter(p -> p.suitClass() == SuitClass.SCIENTIFIC).count() == 5
                        && ArmorProfile.all().stream().filter(p -> p.suitClass() == SuitClass.CLOTHING).count() == 2,
                "class spread must stay 6 combat / 12 combined / 5 scientific / 2 clothing");
        check(ArmorProfile.all().stream().filter(p -> p.rank() == Rank.NOVICE).count() == 2
                        && ArmorProfile.all().stream().filter(p -> p.rank() == Rank.EXPERIENCED).count() == 8
                        && ArmorProfile.all().stream().filter(p -> p.rank() == Rank.VETERAN).count() == 9
                        && ArmorProfile.all().stream().filter(p -> p.rank() == Rank.MASTER).count() == 6
                        && ArmorProfile.all().stream().noneMatch(p -> p.rank() == Rank.LEGEND),
                "rank spread must follow the balance plan (Novice 2 / Experienced 8 / Veteran 9 / Master 6 / Legend 0)");
        for (LegacyArmorDefinition def : definitions) {
            ArmorStats suit = def.stats();
            ArmorProfile profile = def.profile();
            check(profile != null && profile.suitId().equals(def.id()), def.id() + ": missing suit profile");
            check(profile.price() > 0, def.id() + ": missing base price");
            check(suit.bullet() <= 0.65F, def.id() + ": bullet over cap");
            check(suit.mutant() <= 0.60F, def.id() + ": mutant over cap");
            check(suit.radiation() <= ArmorStats.MAX_PROTECTION, def.id() + ": radiation over ceiling");
            if (profile.breathing() == Breathing.NONE) {
                check(suit.bio() < 0.30F && suit.radiation() < 0.30F,
                        def.id() + ": open breathing must not neutralize contamination fields");
            }
        }

        // --- Spot checks: triangle anchors must hold their roles ---
        check(stat("kyrtka").bullet() <= 0.05F && stat("kyrtka").mutant() <= 0.10F,
                "kyrtka must stay the weakest jacket");
        check(stat("bronj").bio() == 0.0F && stat("bronj").radiation() == 0.0F,
                "bronj vest must seal nothing");
        check(stat("bronj").bullet() >= 0.45F, "bronj vest must stop bullets");
        check(stat("ozk").bullet() <= 0.10F && stat("ozk").bio() >= 0.70F,
                "ozk must trade bullets for chem sealing");
        check(ArmorProfile.get("legion").suitClass() == SuitClass.COMBAT
                        && ArmorProfile.get("legion").rank() == Rank.MASTER,
                "legion must be Master combat armor");
        for (LegacyArmorDefinition def : definitions) {
            check(stat("legion").bullet() >= def.stats().bullet()
                            && stat("legion").mutant() >= def.stats().mutant(),
                    "legion must anchor physical protection: " + def.id());
        }
        check(ArmorProfile.get("rigel").suitClass() == SuitClass.COMBINED
                        && stat("rigel").bullet() >= 0.55F && stat("rigel").mutant() >= 0.50F
                        && stat("rigel").anomalyProtection() >= 0.70F,
                "rigel must combine high combat and anomaly protection");
        check(stat("rigel").bullet() < stat("legion").bullet()
                        && stat("rigel").anomalyProtection() > stat("legion").anomalyProtection(),
                "rigel and legion must preserve their different roles");
        check(stat("altyn").bullet() >= stat("bulat").bullet(), "altyn must outshoot bulat");
        check(stat("altyn").radiation() < stat("bulat").radiation(),
                "altyn must leak chem vs bulat (tradeoff)");
        check(stat("seva").radiation() >= 0.85F && stat("seva").psi() >= 0.70F,
                "seva must be the top sealer");
        check(stat("seva").mutant() < stat("bulat").mutant(),
                "seva must yield claws to bulat (tradeoff)");
        check(ArmorProfile.get("zivcas").suitClass() == SuitClass.COMBINED
                        && stat("zivcas").bullet() >= 0.55F && stat("zivcas").bio() >= 0.75F,
                "zivcas must account for both plates and sealed equipment");
        check(stat("bover_balon").bio() > stat("bover").bio()
                        && stat("bover_balon").radiation() > stat("bover").radiation()
                        && ArmorProfile.get("bover").breathing() == Breathing.NONE
                        && ArmorProfile.get("bover_balon").breathing() == Breathing.CLOSED_CIRCUIT,
                "mask and tank must materially improve the open overalls' sealing");
        check(ArmorProfile.get("tonga").suitClass() == SuitClass.SCIENTIFIC
                        && ArmorProfile.get("tonga").breathing() == Breathing.CLOSED_CIRCUIT
                        && stat("tonga").bio() >= 0.90F,
                "tonga's sealed visor suit must not be balanced as novice cloth");

        // --- Protection tier ladder: every 30% equals one level ---
        check(ArmorStats.protectionLevel(0.0F) == 0 && ArmorStats.protectionLevel(0.29F) == 0,
                "below 30% must stay protection level 0");
        check(ArmorStats.protectionLevel(0.30F) == 1 && ArmorStats.protectionLevel(0.59F) == 1
                        && ArmorStats.protectionLevel(0.60F) == 2 && ArmorStats.protectionLevel(0.89F) == 2
                        && ArmorStats.protectionLevel(0.90F) == 3 && ArmorStats.protectionLevel(0.95F) == 3
                        && ArmorStats.protectionLevel(1.0F) == 4,
                "30/60/90/100 protection ladder is wrong");
        ArmorStats seva = stat("seva");
        check(seva.infectionProtectionLevel(InfectionType.BIO) == 3
                        && seva.infectionProtectionLevel(InfectionType.RADIATION) == 3
                        && seva.infectionProtectionLevel(InfectionType.THERMAL) == 2
                        && seva.infectionProtectionLevel(InfectionType.PSI) == 2,
                "seva levels must follow its sealing table");
        check(seva.neutralizes(InfectionType.BIO, InfectionTier.TIER_3)
                        && seva.neutralizes(InfectionType.BIO, InfectionTier.TIER_1)
                        && seva.neutralizes(InfectionType.THERMAL, InfectionTier.TIER_2)
                        && !seva.neutralizes(InfectionType.BIO, InfectionTier.TIER_4),
                "tier neutralization must follow the suit level");
        check(stat("kyrtka").infectionProtectionLevel(InfectionType.BIO) == 0
                        && !stat("kyrtka").neutralizes(InfectionType.BIO, InfectionTier.TIER_1)
                        && stat("ozk").neutralizes(InfectionType.BIO, InfectionTier.TIER_2)
                        && !stat("ozk").neutralizes(InfectionType.PSI, InfectionTier.TIER_2),
                "level gating must keep weak suits in the game");

        // AO ladder must rise monotonically.
        check(stat("ao1").bullet() < stat("ao2").bullet()
                && stat("ao2").bullet() < stat("ao3").bullet()
                && stat("ao3").bullet() < stat("ao4").bullet()
                && stat("ao4").bullet() < stat("ao5").bullet(),
                "AO family must ladder up in bullet protection");
        check(stat("alba_l").bullet() < stat("alba_m").bullet()
                && stat("alba_m").bullet() < stat("alba_h").bullet(),
                "Alba family must ladder up in bullet protection");
        String[] hunters = {"ao1", "ao2", "ao3", "ao4", "ao5"};
        // Combat suits of the same rank as each AO suit; Berill covers both
        // experienced hunters because Bronj's vest stops less rupture damage.
        String[] combat = {"berill", "berill", "altyn", "bulat", "alba_h"};
        for (int i = 0; i < hunters.length; i++) {
            ArmorProfile hunter = ArmorProfile.get(hunters[i]);
            check(hunter.suitClass() == SuitClass.COMBINED, "All AO suits must be combined");
            check(hunter.rank() == ArmorProfile.get(combat[i]).rank(), "Compare suits at the same rank");
            check(stat(hunters[i]).bullet() < stat(combat[i]).bullet()
                            && stat(hunters[i]).mutant() < stat(combat[i]).mutant()
                            && stat(hunters[i]).anomalyProtection() > stat(combat[i]).anomalyProtection(),
                    hunters[i] + ": artifact hunters must trade physical for environmental protection");
            if (i > 0) {
                check(hunter.price() > ArmorProfile.get(hunters[i - 1]).price()
                                && hunter.rank().ordinal() >= ArmorProfile.get(hunters[i - 1]).rank().ordinal()
                                && stat(hunters[i]).mutant() > stat(hunters[i - 1]).mutant()
                                && stat(hunters[i]).durability() > stat(hunters[i - 1]).durability(),
                        "AO price, rank, rupture and durability must progress together");
            }
        }
        for (InfectionType type : InfectionType.values()) {
            String[] ladder = {"ao1", "ao2", "ao3", "ao4", "ao5"};
            for (int i = 1; i < ladder.length; i++) {
                check(stat(ladder[i]).infectionProtection(type) > stat(ladder[i - 1]).infectionProtection(type),
                        "AO infection protection must progress for " + type);
            }
            check(stat("alba_l").infectionProtection(type) < stat("alba_m").infectionProtection(type)
                            && stat("alba_m").infectionProtection(type) < stat("alba_h").infectionProtection(type),
                    "Alba infection protection must progress for " + type);
            check(stat("seva").infectionProtection(type) > stat("ao5").infectionProtection(type),
                    "science suits must preserve their specialization for " + type);
        }

        check(ArmorProfile.get("kyrtka").suitClass() == SuitClass.CLOTHING
                        && ArmorProfile.get("gorka").suitClass() == SuitClass.CLOTHING,
                "kyrtka and gorka must be the clothing-role suits");
        check(ArmorProfile.all().stream().noneMatch(p -> p.rank() == Rank.LEGEND),
                "Legend rank must stay without suits until endgame armor is designed");

        System.out.println("ArmorBalanceTest OK: 25 suits, math, ranks and triangle anchors hold.");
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
