package com.raidpack.armor;

import com.raidpack.pda.RatingProgression.Rank;
import static com.raidpack.armor.ArmorProgression.Branch.*;

/** Catalog-wide economy, meaningful progression and fork checks; never starts a game. */
public final class ArmorProgressionTest {
    private ArmorProgressionTest() { }
    public static void run() {
        for (ArmorProfile profile : ArmorProfile.all()) {
            ArmorStats stock = profile.stats();
            var state = ArmorProgression.State.EMPTY;
            int sum = 0;
            for (int tier = 1; tier <= 3; tier++) for (var branch : new ArmorProgression.Branch[]{MUTANTS, BALLISTICS, ANOMALY, UTILITY}) {
                final int t = tier;
                var node = ArmorProgression.nodes(profile).stream()
                        .filter(n -> n.branch() == branch && n.tier() == t && n.choice() == 0).findFirst().orElse(null);
                if (node == null) continue;
                var before = ArmorProgression.effective(profile, state);
                int cost = ArmorProgression.price(profile, node);
                check(cost > 0 && cost % 500 == 0, "meaningful rounded price: " + profile.suitId());
                var next = ArmorProgression.install(profile, state, node);
                check(!ArmorProgression.canInstall(profile, next, node), "duplicate purchase blocked");
                var after = ArmorProgression.effective(profile, next);
                check(after.bullet() + 1e-6 >= before.bullet() && after.mutant() + 1e-6 >= before.mutant()
                        && after.bio() + 1e-6 >= before.bio() && after.thermal() + 1e-6 >= before.thermal()
                        && after.radiation() + 1e-6 >= before.radiation() && after.psi() + 1e-6 >= before.psi(), "no installed protection regresses");
                check(!after.equals(before) || ArmorProgression.speedBonus(profile, state) != ArmorProgression.speedBonus(profile, next)
                        || ArmorProgression.healingBonus(profile, state) != ArmorProgression.healingBonus(profile, next), "no empty paid upgrade: " + profile.suitId() + "/" + node.id());
                if (node.tier() == 3 && ArmorProgression.hasChoice(profile, branch)) {
                    var other = ArmorProgression.nodes(profile).stream().filter(n -> n.branch() == branch && n.tier() == 3 && n.choice() == 1).findFirst().orElseThrow();
                    check(!ArmorProgression.canInstall(profile, next, other), "cannot buy both alternatives");
                    check(!ArmorProgression.installed(next, other), "alternative is not installed");
                    var alternative = ArmorProgression.install(profile, state, other);
                    check(ArmorProgression.installed(alternative, other), "both forks are reachable");
                    check(cost == ArmorProgression.price(profile, other), "fork does not change path budget");
                    check(!ArmorProgression.effective(profile, alternative).equals(after)
                                    || ArmorProgression.speedBonus(profile, alternative) != ArmorProgression.speedBonus(profile, next)
                                    || ArmorProgression.healingBonus(profile, alternative) != ArmorProgression.healingBonus(profile, next),
                            "fork alternatives must have different effective results: " + profile.suitId() + "/" + branch);
                }
                state = next; sum += cost;
            }
            check(sum == ArmorProgression.budget(profile), "exact full path budget: " + profile.suitId() + "=" + sum);
            check(sum <= profile.price(), "full upgrade path must not cost more than the suit itself: " + profile.suitId() + " (" + sum + " vs " + profile.price() + ")");
            check(profile.stats().equals(stock), "NPC stock profile remains unchanged");
            var full = ArmorProgression.effective(profile, state);
            if (profile.rank() != Rank.NOVICE && profile.rank() != Rank.LEGEND) {
                check(full.bullet() + 1e-6 >= stock.bullet() && full.mutant() + 1e-6 >= stock.mutant()
                        && full.bio() + 1e-6 >= stock.bio() && full.thermal() + 1e-6 >= stock.thermal()
                        && full.radiation() + 1e-6 >= stock.radiation() && full.psi() + 1e-6 >= stock.psi(), "full path restores stock defenses");
            }
            check((stock.bullet() != 0 || full.bullet() == 0) && (stock.bio() != 0 || full.bio() == 0)
                    && (stock.radiation() != 0 || full.radiation() == 0), "zero channels never appear");

            if (profile.rank() != Rank.LEGEND) {
                for (var spec : ArmorProgression.Specialization.PLAYABLE) {
                    check(!ArmorProgression.canSpecialize(profile, ArmorProgression.State.EMPTY, spec),
                            "specialization locked before full tree: " + profile.suitId());
                    check(ArmorProgression.canSpecialize(profile, state, spec),
                            "specialization unlocked after full tree: " + profile.suitId());
                    var specialized = ArmorProgression.specialize(profile, state, spec);
                    check(!ArmorProgression.canSpecialize(profile, specialized, spec),
                            "duplicate specialization blocked: " + profile.suitId());
                    var specStats = ArmorProgression.effective(profile, specialized);
                    check(specStats.bullet() + 1e-6 >= full.bullet()
                                    && specStats.mutant() + 1e-6 >= full.mutant()
                                    && specStats.bio() + 1e-6 >= full.bio()
                                    && specStats.thermal() + 1e-6 >= full.thermal()
                                    && specStats.radiation() + 1e-6 >= full.radiation()
                                    && specStats.psi() + 1e-6 >= full.psi(),
                            "specialization has no stat regressions: " + profile.suitId() + "/" + spec);
                    check(specStats.bullet() <= ArmorStats.MAX_PROTECTION + 1e-6
                                    && specStats.mutant() <= ArmorStats.MAX_PROTECTION + 1e-6
                                    && specStats.bio() <= ArmorStats.MAX_PROTECTION + 1e-6
                                    && specStats.thermal() <= ArmorStats.MAX_PROTECTION + 1e-6
                                    && specStats.radiation() <= ArmorStats.MAX_PROTECTION + 1e-6
                                    && specStats.psi() <= ArmorStats.MAX_PROTECTION + 1e-6,
                            "specialization respects 95% ceiling: " + profile.suitId() + "/" + spec);
                    check(ArmorProgression.speedBonus(profile, specialized) + 1e-6 >= ArmorProgression.speedBonus(profile, state)
                                    && ArmorProgression.healingBonus(profile, specialized) + 1e-6 >= ArmorProgression.healingBonus(profile, state),
                            "specialization has no utility regressions: " + profile.suitId() + "/" + spec);
                }
                var combat = ArmorProgression.specialize(profile, state, ArmorProgression.Specialization.COMBAT);
                check(Math.abs(ArmorProgression.wearMultiplier(profile, combat, true) - ArmorProgression.COMBAT_WEAR_MULTIPLIER) < 1e-5
                                && ArmorProgression.wearMultiplier(profile, combat, false) == 1.0F,
                        "combat specialization reduces wear when intact: " + profile.suitId());
                var sci = ArmorProgression.specialize(profile, state, ArmorProgression.Specialization.SCIENTIFIC);
                check(ArmorProgression.infectionClearanceQuarters(profile, sci, true) == ArmorProgression.SCIENTIFIC_CLEARANCE_QUARTERS
                                && ArmorProgression.infectionClearanceQuarters(profile, sci, false) == 0
                                && Math.abs(ArmorProgression.infectionClearancePerSecond(profile, sci, true)
                                        - ArmorProgression.SCIENTIFIC_CLEARANCE_PER_SECOND) < 1e-5
                                && ArmorProgression.infectionClearancePerSecond(profile, sci, false) == 0.0F,
                        "scientific specialization grants flat units/s infection clearance when intact: " + profile.suitId());
                var exp = ArmorProgression.specialize(profile, state, ArmorProgression.Specialization.EXPLORER);
                check(Math.abs(ArmorProgression.regenPerSecond(profile, exp, true) - ArmorProgression.EXPLORER_REGEN_PER_SECOND) < 1e-5
                                && ArmorProgression.regenPerSecond(profile, exp, false) == 0.0F
                                && Math.abs(ArmorProgression.exhaustionMultiplier(profile, exp, true) - ArmorProgression.EXPLORER_EXHAUSTION_MULTIPLIER) < 1e-5
                                && ArmorProgression.exhaustionMultiplier(profile, exp, false) == 1.0D,
                        "explorer specialization grants regen and lower exhaustion when intact: " + profile.suitId());
                check(ArmorProgression.canSpecialize(profile, combat, ArmorProgression.Specialization.EXPLORER),
                        "can switch specialization to another option: " + profile.suitId());
            }
        }
        var bulat = ArmorProfile.get("bulat");
        var bulatFull = new ArmorProgression.State(3, 3, 3, 3, 0, 0, 0);
        var bulatSci = ArmorProgression.effective(bulat, ArmorProgression.specialize(bulat, bulatFull, ArmorProgression.Specialization.SCIENTIFIC));
        check(bulatSci.bio() >= 0.60F && bulatSci.radiation() >= 0.60F, "scientific bulat reaches level 2 hazard protection for artefact hunting");
        var legion = ArmorProfile.get("legion");
        var legionFull = new ArmorProgression.State(3, 3, 3, 3, 0, 0, 0);
        var legionCombat = ArmorProgression.effective(legion, ArmorProgression.specialize(legion, legionFull, ArmorProgression.Specialization.COMBAT));
        check(legionCombat.bullet() <= 0.78F + 1e-5 && legionCombat.bullet() > ArmorProgression.effective(legion, legionFull).bullet(),
                "combat legion improves bullet protection within 78% cap");
        var berill = ArmorProfile.get("berill");
        var berillFull = new ArmorProgression.State(3, 3, 3, 3, 0, 0, 0);
        var berillSci = ArmorProgression.effective(berill, ArmorProgression.specialize(berill, berillFull, ArmorProgression.Specialization.SCIENTIFIC));
        check(berillSci.bio() >= 0.30F && berillSci.bio() <= 0.45F + 1e-5,
                "open-face scientific suit reaches level 1 field seal without matching filter suits");

        // Small modification kit: completes an entire branch up to a chosen tier-3 fork.
        var bulatMutants3 = ArmorProgression.node(bulat, "1_3_0");
        var bulatBallistics3a = ArmorProgression.node(bulat, "0_3_0");
        var bulatBallistics3b = ArmorProgression.node(bulat, "0_3_1");
        check(!ArmorProgression.canInstallBranch(bulat, ArmorProgression.State.EMPTY, ArmorProgression.node(bulat, "1_2_0")),
                "small kit only targets tier 3 nodes");
        check(!ArmorProgression.canInstallBranch(bulat, ArmorProgression.State.EMPTY, bulatBallistics3a),
                "ballistics branch completion still requires mutant tier 2");
        check(ArmorProgression.canInstallBranch(bulat, ArmorProgression.State.EMPTY, bulatMutants3),
                "mutants branch can be completed from 0 with a small kit");
        var afterMutants = ArmorProgression.installBranch(bulat, ArmorProgression.State.EMPTY, bulatMutants3);
        check(afterMutants.mutants() == 3 && !ArmorProgression.canInstallBranch(bulat, afterMutants, bulatMutants3),
                "completed branch cannot be finished again");
        check(ArmorProgression.canInstallBranch(bulat, afterMutants, bulatBallistics3b),
                "ballistics branch unlocks for small kit once mutants reach tier 2");
        var afterBallistics = ArmorProgression.installBranch(bulat, afterMutants, bulatBallistics3b);
        check(afterBallistics.ballistics() == 3 && afterBallistics.physicalChoice() == 1,
                "small kit respects chosen tier-3 fork");
        close(ArmorProgression.effective(bulat, ArmorProgression.State.EMPTY).bullet(), .42F);
        var first = ArmorProgression.install(bulat, ArmorProgression.State.EMPTY, ArmorProgression.node(bulat, "0_1_0"));
        close(ArmorProgression.effective(bulat, first).bullet(), .476F);
        var second = ArmorProgression.install(bulat, first, ArmorProgression.node(bulat, "0_2_0"));
        close(ArmorProgression.effective(bulat, second).bullet(), .532F);
        check(!ArmorProgression.canInstall(bulat, second, ArmorProgression.node(bulat, "0_3_0")), "shared frame needs mutant package II");
        var physical = new ArmorProgression.State(2, 2, 0, 0, 0, 0, 0);
        var plates = ArmorProgression.install(bulat, physical, ArmorProgression.node(bulat, "0_3_0"));
        var mesh = ArmorProgression.install(bulat, physical, ArmorProgression.node(bulat, "0_3_1"));
        close(ArmorProgression.effective(bulat, plates).bullet(), .616F);
        close(ArmorProgression.effective(bulat, mesh).bullet(), .56F);
        close(ArmorProgression.effective(bulat, mesh).mutant(), .546F);
        var novice = ArmorProfile.get("kyrtka");
        check(ArmorProgression.nodes(novice).stream().allMatch(n -> n.branch() == UTILITY), "novice has utility only");
        var bound = new ArmorProgression.State(99, -5, 4, 8, 4, -1, 99);
        check(bound.ballistics() == 3 && bound.mutants() == 0 && bound.physicalChoice() == 0, "malformed saved values bounded");
        System.out.println("ArmorProgressionTest OK: all suit paths, prices, forks, caps and stock profiles.");
    }
    private static void close(float a, float b) { check(Math.abs(a - b) < 1e-5, a + " != " + b); }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
