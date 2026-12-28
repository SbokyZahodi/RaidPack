package com.raidpack.armor;

import com.raidpack.content.LegacyArmorBalance;
import com.raidpack.content.LegacyArmorDefinition;
import com.raidpack.infection.InfectionTier;
import com.raidpack.infection.InfectionType;
import com.raidpack.pda.RatingProgression.Rank;

import java.util.ArrayList;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import java.util.List;

import static com.raidpack.armor.ArmorProfile.Breathing;
import static com.raidpack.armor.ArmorProfile.SuitClass;

/**
 * Framework-free regression check for the armor balance pass.
 * Pure Java: does not bootstrap Forge or launch Minecraft.
 * Run via {@code armorBalanceTest} (wired into {@code check}).
 */
public final class ArmorBalanceTest {
    private ArmorBalanceTest() {
    }

    public static void main(String[] args) throws IOException {
        // --- Pure ArmorStats math ---
        ArmorStats stats = new ArmorStats(500, 0.40F, 0.30F, 0.25F, 0.20F, 0.50F, 0.10F);
        check(Math.abs(stats.scaleDamage(ArmorStats.DamageCategory.BULLET, 10.0F) - 6.0F) < 1e-4F,
                "bullet scaling is wrong");
        check(Math.abs(stats.scaleDamage(ArmorStats.DamageCategory.MUTANT, 10.0F) - 7.0F) < 1e-4F,
                "mutant scaling is wrong");
        check(stats.scaleInfection(InfectionType.RADIATION, 20) == 10,
                "radiation scaling is wrong");
        check(stats.scaleInfection(InfectionType.BIO, 1) == 1,
                "small ticks must still leak at 25% protection");
        ArmorStats sealed = new ArmorStats(650, 0.35F, 0.30F, 0.85F, 0.80F, 0.85F, 0.75F);
        check(sealed.scaleInfection(InfectionType.RADIATION, 1) == 0,
                "85% protection must fully resist a 1-point tick");
        float anomaly = sealed.anomalyProtection();
        check(Math.abs(anomaly - (0.85F + 0.80F + 0.85F) / 3.0F) < 1e-4F,
                "anomaly protection must average bio/thermal/radiation");
        expectIllegal(() -> new ArmorStats(500, 1.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F),
                "full immunity must be rejected");
        expectIllegal(() -> new ArmorStats(500, Float.NaN, 0, 0, 0, 0, 0),
                "non-finite stats must not enter the price calculation");

        // --- Existing balance anchors and imported suit registrations ---
        var definitions = LegacyArmorBalance.DEFINITIONS;
        check(definitions.size() == 25 + Stalcraft2019ArmorData.ADDITIONS.size(),
                "missing imported armor definitions: " + definitions.size());
        long distinct = definitions.stream().map(LegacyArmorDefinition::id).distinct().count();
        check(distinct == definitions.size(), "armor ids must be unique");
        check(ArmorProfile.all().size() == definitions.size(), "Every profile must have a suit model");
        var originalProfiles = ArmorProfile.all().stream().filter(p -> !p.suitId().startsWith("sc2019_")).toList();
        check(originalProfiles.stream().filter(p -> p.suitClass() == SuitClass.COMBAT).count() == 6
                        && originalProfiles.stream().filter(p -> p.suitClass() == SuitClass.COMBINED).count() == 12
                        && originalProfiles.stream().filter(p -> p.suitClass() == SuitClass.SCIENTIFIC).count() == 5
                        && originalProfiles.stream().filter(p -> p.suitClass() == SuitClass.CLOTHING).count() == 2,
                "class spread must stay 6 combat / 12 combined / 5 scientific / 2 clothing");
        check(originalProfiles.stream().filter(p -> p.rank() == Rank.NOVICE).count() == 2
                        && originalProfiles.stream().filter(p -> p.rank() == Rank.EXPERIENCED).count() == 8
                        && originalProfiles.stream().filter(p -> p.rank() == Rank.VETERAN).count() == 9
                        && originalProfiles.stream().filter(p -> p.rank() == Rank.MASTER).count() == 6
                        && ArmorProfile.all().stream().noneMatch(p -> p.rank() == Rank.LEGEND),
                "rank spread must stay unchanged (Novice 2 / Experienced 8 / Veteran 9 / Master 6 / Legend 0)");
        checkRanks(Rank.NOVICE, "kyrtka", "gorka");
        checkRanks(Rank.EXPERIENCED, "zarya", "bronj", "berill", "ao1", "ao2", "bover", "ozk", "seva");
        checkRanks(Rank.VETERAN, "alba_l", "altyn", "bulat", "ao3", "ao4", "atlas", "albatros_scout", "bover_balon", "tonga");
        checkRanks(Rank.MASTER, "alba_m", "alba_h", "legion", "ao5", "rigel", "zivcas");
        for (LegacyArmorDefinition def : definitions) {
            ArmorStats suit = def.stats();
            ArmorProfile profile = def.profile();
            check(profile != null && profile.suitId().equals(def.id()), def.id() + ": missing suit profile");
            check(profile.price() >= ArmorBalanceRules.MIN_PRICE
                            && profile.price() % ArmorBalanceRules.PRICE_STEP == 0,
                    def.id() + ": invalid price or rounding");
            check(profile.stats().equals(suit), def.id() + ": item and economy must use identical stats");
            check(suit.equals(ArmorBalanceRules.constrain(suit, profile.rank(),
                            profile.suitClass(), profile.breathing())),
                    def.id() + ": stock stats exceed the role/rank/breathing budget");
            check(profile.price() == ArmorBalanceRules.price(suit),
                    def.id() + ": price must come from the final stats without a manual floor");
            if (!def.id().startsWith("sc2019_")) {
                check(suit.equals(ArmorBalanceData.stats(def.id())),
                        def.id() + ": reference data itself must respect its budget");
            }
            if (profile.breathing() == Breathing.FILTER) {
                check(suit.bio() <= 0.85F && suit.radiation() <= 0.85F,
                        def.id() + ": a filter must not provide level 3 sealing");
            }
            check(suit.bullet() <= 0.65F, def.id() + ": bullet over cap");
            check(suit.mutant() <= 0.60F, def.id() + ": mutant over cap");
            check(suit.radiation() <= ArmorStats.MAX_PROTECTION, def.id() + ": radiation over ceiling");
            if (profile.breathing() == Breathing.NONE) {
                check(suit.bio() < 0.30F && suit.radiation() < 0.30F,
                        def.id() + ": open breathing must not neutralize contamination fields");
            }
        }
        for (var imported : Stalcraft2019ArmorData.ADDITIONS) {
            var definition = LegacyArmorBalance.definition(imported.id());
            Stalcraft2019ArmorSpecs.Row row = Stalcraft2019ArmorSpecs.row(imported.sourceId());
            check(definition != null && row != null, "Imported suit must have a look-driven spec row: " + imported.id());
            ArmorProfile profile = definition.profile();
            var raw = Stalcraft2019ArmorSpecs.deriveStats(stat(imported.baseId()), row,
                    profile.breathing());
            var expected = ArmorBalanceRules.constrain(raw, profile.rank(),
                    profile.suitClass(), profile.breathing());
            check(definition.stats().equals(expected),
                    "Imported suit must use its look-driven derived stats: " + imported.id());
            Rank expectedRank = row.rank() != null ? row.rank() : imported.rank();
            check(profile.rank() == expectedRank,
                    "Imported suit must use its spec rank override: " + imported.id());
            check(profile.soldByTrader() == imported.sold(),
                    "Imported suit must use its own availability: " + imported.id());
        }
        // Appearance rules: heavy assault kit outranks lighter veteran armor, but
        // never breaks the anchors; every imported suit stays sellable-or-unique.
        check(ArmorProfile.get("sc2019_25052").rank() == Rank.MASTER
                        && stat("sc2019_25052").bullet() <= stat("legion").bullet()
                        && stat("sc2019_25052").mutant() <= stat("legion").mutant(),
                "Тяжёлый бронекостюм Восход must rank Master without breaking the legion anchor");
        check(ArmorProfile.get("sc2019_25048").rank() == Rank.VETERAN
                        && ArmorProfile.get("sc2019_25048").price() > ArmorProfile.get("berill").price(),
                "Страйкер plates must rank and price above the base Berill");
        check(Stalcraft2019ArmorSpecs.specOf("sc2019_25034") == Stalcraft2019ArmorSpecs.Spec.HAZMAT
                        && stat("sc2019_25034").bio() > stat("zarya").bio(),
                "gas-mask suits must gain contamination protection");
        check(stat("sc2019_25009").bullet() < stat("sc2019_25010").bullet()
                        && stat("sc2019_25009").psi() > stat("sc2019_25010").psi(),
                "camo suits must trade plates for lightness vs reinforced jackets");
        check(ArmorProfile.get("sc2019_25011").suitClass() == SuitClass.COMBINED
                        && ArmorProfile.get("sc2019_25141").suitClass() == SuitClass.CLOTHING,
                "appearance class overrides must take effect");
        check(stat("sc2019_25141").bullet() < stat("zarya").bullet()
                        && stat("sc2019_25141").bio() < stat("zarya").bio(),
                "civilian clothing must drop below its base suit");
        check(stat("sc2019_25006").bio() < 0.30F && stat("sc2019_25006").radiation() < 0.30F,
                "open-faced protective suits must not neutralize contamination tiers");
        check(ArmorProfile.get("sc2019_25030").breathing() == Breathing.CLOSED_CIRCUIT
                        && stat("sc2019_25030").bio() >= 0.30F && stat("sc2019_25030").radiation() >= 0.30F,
                "IP-4m closed-circuit rebreather must neutralize level 1 contamination");

        // --- Spot checks: triangle anchors must hold their roles ---
        check(stat("kyrtka").bullet() <= 0.05F && stat("kyrtka").mutant() <= 0.10F,
                "kyrtka must stay the weakest jacket");
        check(stat("bronj").bio() == 0.0F && stat("bronj").radiation() == 0.0F,
                "bronj vest must seal nothing");
        check(stat("bronj").bullet() >= 0.35F, "bronj vest must stop bullets");
        check(stat("ozk").bullet() <= 0.10F && stat("ozk").bio() >= 0.60F,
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
        check(stat("seva").radiation() >= 0.60F && stat("seva").psi() >= 0.40F,
                "Experienced SEVA must specialize in sealing within its original rank budget");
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
        check(seva.infectionProtectionLevel(InfectionType.BIO) == 2
                        && seva.infectionProtectionLevel(InfectionType.RADIATION) == 2
                        && seva.infectionProtectionLevel(InfectionType.THERMAL) == 1
                        && seva.infectionProtectionLevel(InfectionType.PSI) == 1,
                "seva levels must follow its sealing table");
        check(seva.neutralizes(InfectionType.BIO, InfectionTier.TIER_2)
                        && seva.neutralizes(InfectionType.BIO, InfectionTier.TIER_1)
                        && !seva.neutralizes(InfectionType.BIO, InfectionTier.TIER_3)
                        && seva.neutralizes(InfectionType.THERMAL, InfectionTier.TIER_1)
                        && !seva.neutralizes(InfectionType.THERMAL, InfectionTier.TIER_2)
                        && !seva.neutralizes(InfectionType.BIO, InfectionTier.TIER_4),
                "tier neutralization must follow the suit level");
        check(stat("kyrtka").infectionProtectionLevel(InfectionType.BIO) == 0
                        && !stat("kyrtka").neutralizes(InfectionType.BIO, InfectionTier.TIER_1)
                        && stat("ozk").neutralizes(InfectionType.BIO, InfectionTier.TIER_2)
                        && !stat("ozk").neutralizes(InfectionType.PSI, InfectionTier.TIER_2),
                "level gating must keep weak suits in the game");

        // Concave tier leak: tiers 1-3 follow sqrt((threshold - protection) / threshold), tier 4 stays linear.
        ArmorStats nearT1 = new ArmorStats(450, 0.0F, 0.0F, 0.25F, 0.15F, 0.30F, 0.0F);
        check(Math.abs(nearT1.infectionLeakMultiplier(InfectionType.PSI, InfectionTier.TIER_1) - 1.0F) < 0.001F
                        && Math.abs(nearT1.infectionLeakMultiplier(InfectionType.THERMAL, InfectionTier.TIER_1)
                                - (float) Math.sqrt(0.5D)) < 0.001F
                        && Math.abs(nearT1.infectionLeakMultiplier(InfectionType.BIO, InfectionTier.TIER_1)
                                - (float) Math.sqrt(1.0D / 6.0D)) < 0.001F
                        && nearT1.infectionLeakMultiplier(InfectionType.RADIATION, InfectionTier.TIER_1) == 0.0F,
                "tier-1 leak must follow sqrt curve from 1.0 at 0% to 0.0 at 30%");
        ArmorStats midSuit = new ArmorStats(750, 0.0F, 0.0F, 0.50F, 0.30F, 0.85F, 0.60F);
        check(Math.abs(midSuit.infectionLeakMultiplier(InfectionType.THERMAL, InfectionTier.TIER_2)
                                - (float) Math.sqrt(0.5D)) < 0.001F
                        && Math.abs(midSuit.infectionLeakMultiplier(InfectionType.BIO, InfectionTier.TIER_2)
                                - (float) Math.sqrt(1.0D / 6.0D)) < 0.001F
                        && midSuit.infectionLeakMultiplier(InfectionType.PSI, InfectionTier.TIER_2) == 0.0F
                        && Math.abs(midSuit.infectionLeakMultiplier(InfectionType.RADIATION, InfectionTier.TIER_3)
                                - (float) Math.sqrt(0.05D / 0.90D)) < 0.001F
                        && Math.abs(midSuit.infectionLeakMultiplier(InfectionType.RADIATION, InfectionTier.TIER_4) - 0.15F) < 0.001F,
                "tier-2/3 sqrt leak and tier-4 linear leak failed");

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
            check(ArmorProfile.get("seva").rank() == ArmorProfile.get("ao2").rank()
                            && stat("seva").infectionProtection(type) > stat("ao2").infectionProtection(type),
                    "Experienced science must outperform same-rank combined sealing for " + type);
            check(ArmorProfile.get("tonga").rank() == ArmorProfile.get("ao4").rank()
                            && stat("tonga").infectionProtection(type) > stat("ao4").infectionProtection(type),
                    "Veteran science must outperform same-rank combined sealing for " + type);
        }

        check(ArmorProfile.get("kyrtka").suitClass() == SuitClass.CLOTHING
                        && ArmorProfile.get("gorka").suitClass() == SuitClass.CLOTHING,
                "kyrtka and gorka must be the clothing-role suits");
        check(ArmorProfile.all().stream().noneMatch(p -> p.rank() == Rank.LEGEND),
                "Legend rank must stay without suits until endgame armor is designed");

        // --- Stat-driven economy: prices must follow the final stats ---
        var all = ArmorProfile.all();
        if (System.getenv("PRICE_DUMP") != null) {
            System.out.println("--- Suit price table (env=PRICE_DUMP) ---");
            all.stream().sorted((a, b) -> Integer.compare(a.price(), b.price()))
                    .forEach(p -> System.out.printf("%-22s %8d %9s %9s%n", p.suitId(), p.price(), p.rank(), p.suitClass()));
        }
        check(ArmorProfile.get("seva").rank() == Rank.EXPERIENCED
                        && seva.bullet() < stat("ao2").bullet() && seva.mutant() < stat("ao2").mutant(),
                "SEVA must keep its original Experienced rank and trade plates for sealing");
        check(ArmorBalanceRules.price(stat("kyrtka")) == 12_000,
                "the starting jacket must remain affordable at 12,000");
        check(ArmorBalanceRules.price(stat("legion")) == 285_000,
                "the combat anchor must follow the documented EHP economy");
        checkEconomyMonotonicity();
        checkBudgets();
        // No suit with strictly stronger protection may cost less than the suit
        // it dominates (the rain-coat-paradox regression).
        var losses = new ArrayList<String>();
        for (var stronger : all) {
            var strongerStats = stat(stronger.suitId());
            for (var weaker : all) {
                if (stronger == weaker) {
                    continue;
                }
                var weakerStats = stat(weaker.suitId());
                // Compare each actual stat. An environmental
                // average hides the discrete contamination tiers and is not dominance.
                boolean dominates = dominates(strongerStats, weakerStats);
                if (strongerStats.equals(weakerStats)) {
                    check(stronger.price() == weaker.price(), "Identical stats must have identical prices");
                }
                if (dominates && stronger.price() < weaker.price()) {
                    losses.add(stronger.suitId() + " (" + stronger.price() + ") vs " + weaker.suitId()
                            + " (" + weaker.price() + ")");
                }
            }
        }
        check(losses.isEmpty(), "domination price violations: " + String.join("; ", losses));
        check(ArmorProfile.get("sc2019_25006").price() < ArmorProfile.get("sc2019_25048").price(),
                "the rain coat must stay far below the plated Striker");

        // --- Rebalance invariants: Master science tier 3, class caps, helmets, fence, no sold clones ---
        var masterScience = all.stream()
                .filter(p -> p.soldByTrader() && p.rank() == Rank.MASTER && p.suitClass() == SuitClass.SCIENTIFIC)
                .toList();
        check(masterScience.size() == 6, "expected 6 sold Master scientific suits, got " + masterScience.size());
        for (var sci : masterScience) {
            check(sci.breathing() == Breathing.CLOSED_CIRCUIT,
                    sci.suitId() + ": Master scientific suit must use closed circuit");
            check(sci.stats().bio() >= 0.90F && sci.stats().radiation() >= 0.90F,
                    sci.suitId() + ": Master scientific suit must reach tier 3 bio/radiation");
        }
        for (var p : all) {
            if (!p.soldByTrader()) continue;
            ArmorStats s = p.stats();
            check(s.bullet() + s.mutant() + s.bio() + s.thermal() + s.radiation() + s.psi() > 0.0F,
                    p.suitId() + ": sold suit must not have all-zero protections");
        }
        // Check physical class caps and helmet headshot protection.
        check(Math.abs(ArmorBalanceRules.physicalProtectionCap(SuitClass.COMBAT) - 0.80F) < 1e-4F
                        && Math.abs(ArmorBalanceRules.physicalProtectionCap(SuitClass.COMBINED) - 0.65F) < 1e-4F
                        && Math.abs(ArmorBalanceRules.physicalProtectionCap(SuitClass.SCIENTIFIC) - 0.50F) < 1e-4F
                        && Math.abs(ArmorBalanceRules.physicalProtectionCap(SuitClass.CLOTHING) - 0.35F) < 1e-4F
                        && Math.abs(ArmorBalanceRules.physicalProtectionCap(null) - 0.25F) < 1e-4F,
                "class physical protection caps must hold");
        var legion = ArmorProfile.get("legion");
        var sevaProfile = ArmorProfile.get("seva");
        var bronj = ArmorProfile.get("bronj");
        check(Math.abs(ArmorProtectionEvents.combinedPhysicalProtection(legion, true, 0.65F, 240, 0.30F, false) - 0.80F) < 1e-4F,
                "combat armor + artefacts must cap at 80%");
        check(Math.abs(ArmorProtectionEvents.combinedPhysicalProtection(sevaProfile, true, 0.18F, 240, 0.30F, false) - 0.50F) < 1e-4F,
                "scientific armor + artefacts must cap at 50%");
        check(Math.abs(ArmorProtectionEvents.combinedPhysicalProtection(null, false, 0.0F, 240, 0.30F, false) - 0.25F) < 1e-4F,
                "unarmored + artefacts must cap at 25%");
        check(Math.abs(ArmorProtectionEvents.combinedPhysicalProtection(bronj, true, 0.38F, 0, 0.0F, true)) < 1e-4F,
                "open-headed vest must not shield direct headshots");
        check(Math.abs(ArmorProtectionEvents.combinedPhysicalProtection(legion, true, 0.65F, 0, 0.0F, true) - 0.65F) < 1e-4F,
                "armored helmet must keep full bullet protection on headshots");
        // Fence buyback: 50% intact, condition-scaled, never abusable via repair.
        for (var p : all) {
            int fullSell = com.raidpack.trade.ProjectYFenceCatalog.armorSellPrice(p, 1.0F);
            int scrapSell = com.raidpack.trade.ProjectYFenceCatalog.armorSellPrice(p, 0.0F);
            int fullRepair = ArmorDurability.fullRepairCost(p, ArmorProgression.State.EMPTY);
            check(fullSell == Math.round(p.price() * 0.50D / 100.0D) * 100,
                    p.suitId() + ": intact fence sell price must be 50% of trader price");
            check(scrapSell < fullSell && fullSell - scrapSell < fullRepair,
                    p.suitId() + ": repairing broken armor to resell must not profit");
        }
        // Every sold suit must have a distinct gameplay profile (no pure durability clones).
        var seenSoldProfiles = new java.util.HashMap<String, String>();
        var clonePairs = new ArrayList<String>();
        for (var p : all) {
            if (!p.soldByTrader()) continue;
            ArmorStats s = p.stats();
            String sig = String.join("|", p.rank().name(), p.suitClass().name(), p.breathing().name(),
                    p.weightClass().name(), p.headProtection().name(),
                    Integer.toString(Math.round(s.bullet() * 100)),
                    Integer.toString(Math.round(s.mutant() * 100)),
                    Integer.toString(Math.round(s.bio() * 100)),
                    Integer.toString(Math.round(s.thermal() * 100)),
                    Integer.toString(Math.round(s.radiation() * 100)),
                    Integer.toString(Math.round(s.psi() * 100)));
            String prev = seenSoldProfiles.put(sig, p.suitId());
            if (prev != null) {
                clonePairs.add(prev + " == " + p.suitId());
            }
        }
        check(clonePairs.isEmpty(), "sold suits must not be pure durability clones: " + String.join(", ", clonePairs));

        String export = System.getenv("ARMOR_BALANCE_EXPORT");
        if (export != null && !export.isBlank()) {
            exportCsv(definitions, Path.of(export));
        }
        System.out.println("ArmorBalanceTest OK: " + definitions.size() + " suits, math, ranks and triangle anchors hold.");
    }

    private static void checkRanks(Rank expected, String... suitIds) {
        for (String id : suitIds) {
            check(ArmorProfile.get(id).rank() == expected,
                    id + ": rebalancing stats and prices must preserve the original rank " + expected);
        }
    }

    private static boolean dominates(ArmorStats a, ArmorStats b) {
        return a.bullet() >= b.bullet() && a.mutant() >= b.mutant()
                && a.bio() >= b.bio() && a.thermal() >= b.thermal()
                && a.radiation() >= b.radiation() && a.psi() >= b.psi()
                && a.durability() >= b.durability();
    }

    /** Sweep every channel across all thresholds, plus durability. */
    private static void checkEconomyMonotonicity() {
        for (int channel = 0; channel < 7; channel++) {
            int previous = 0;
            for (int step = 0; step <= 95; step++) {
                float[] values = {0.30F, 0.30F, 0.30F, 0.30F, 0.30F, 0.30F};
                if (channel < 6) {
                    values[channel] = step / 100.0F;
                }
                ArmorStats stats = new ArmorStats(channel == 6 ? 100 + step * 20 : 500,
                        values[0], values[1], values[2], values[3], values[4], values[5]);
                int price = ArmorBalanceRules.price(stats);
                check(price >= previous, "Price falls while increasing stat " + channel + " at " + step);
                previous = price;
            }
        }
        for (int threshold : new int[]{30, 60, 90}) {
            for (int channel = 0; channel < 4; channel++) {
                float[] below = {0, 0, 0, 0};
                float[] at = {0, 0, 0, 0};
                below[channel] = (threshold - 1) / 100.0F;
                at[channel] = threshold / 100.0F;
                int before = ArmorBalanceRules.price(new ArmorStats(500, 0.2F, 0.2F,
                        below[0], below[1], below[2], below[3]));
                int after = ArmorBalanceRules.price(new ArmorStats(500, 0.2F, 0.2F,
                        at[0], at[1], at[2], at[3]));
                check(after - before >= 3_000,
                        "Price must value the new neutralization level at " + threshold + " in channel " + channel);
            }
        }
        ArmorStats extraArmor = new ArmorStats(500, 0.40F, 0, 0, 0, 0, 0);
        int lowGain = ArmorBalanceRules.price(new ArmorStats(500, 0.45F, 0, 0, 0, 0, 0))
                - ArmorBalanceRules.price(extraArmor);
        int highGain = ArmorBalanceRules.price(new ArmorStats(500, 0.65F, 0, 0, 0, 0, 0))
                - ArmorBalanceRules.price(new ArmorStats(500, 0.60F, 0, 0, 0, 0, 0));
        check(highGain > lowGain, "High physical resistance must cost more per percentage point");
    }

    private static void checkBudgets() {
        for (SuitClass role : SuitClass.values()) {
            for (Breathing breathing : Breathing.values()) {
                ArmorStats previous = null;
                for (Rank rank : Rank.values()) {
                    ArmorStats cap = ArmorBalanceRules.limits(rank, role, breathing);
                    check(previous == null || dominates(cap, previous),
                            "Budgets must not shrink with rank: " + role + "/" + breathing + "/" + rank);
                    for (InfectionType type : InfectionType.values()) {
                        check(!cap.neutralizes(type, InfectionTier.TIER_4), "No budget may neutralize tier 4");
                    }
                    previous = cap;
                }
            }
        }
        // No-breathing gear may still insulate heat; it cannot seal gas or radiation.
        ArmorStats open = ArmorBalanceRules.limits(Rank.MASTER, SuitClass.SCIENTIFIC, Breathing.NONE);
        check(open.thermal() > open.bio() && open.bio() < 0.30F && open.radiation() < 0.30F,
                "Heat insulation must be independent of breathing equipment");
    }

    /** Rebuild the reviewable catalog from actual runtime definitions, never a second formula. */
    private static void exportCsv(List<LegacyArmorDefinition> definitions, Path path) throws IOException {
        List<String> rows = new ArrayList<>();
        rows.add("id,name,class,breathing,rank,sold,price,durability,bullet_pct,mutant_pct,bio_pct,thermal_pct,radiation_pct,psi_pct");
        for (LegacyArmorDefinition def : definitions) {
            ArmorProfile p = def.profile();
            ArmorStats s = def.stats();
            rows.add(String.join(",", def.id(), "\"" + def.displayName().replace("\"", "\"\"") + "\"",
                    p.suitClass().name(), p.breathing().name(), p.rank().name(), Boolean.toString(p.soldByTrader()),
                    Integer.toString(p.price()), Integer.toString(s.durability()),
                    Integer.toString(Math.round(s.bullet() * 100)), Integer.toString(Math.round(s.mutant() * 100)),
                    Integer.toString(Math.round(s.bio() * 100)), Integer.toString(Math.round(s.thermal() * 100)),
                    Integer.toString(Math.round(s.radiation() * 100)), Integer.toString(Math.round(s.psi() * 100))));
        }
        Files.write(path, rows, java.nio.charset.StandardCharsets.UTF_8);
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
