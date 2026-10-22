package com.example.examplemod.pda;

import com.example.examplemod.pda.ProjectYPdaCatalog.Type;

/** Offline checks for the contact offer economy (no game bootstrap). */
public final class OfferEconomyTest {
    private static int checks;

    private OfferEconomyTest() {
    }

    public static void main(String[] args) {
        expect(10_000, OfferEconomy.refreshPriceFor(0), "firstRefresh");
        expect(20_000, OfferEconomy.refreshPriceFor(1), "secondRefresh");
        expect(30_000, OfferEconomy.refreshPriceFor(2), "thirdRefresh");
        expect(30_000, OfferEconomy.refreshPriceFor(3), "refreshCap");
        expect(30_000, OfferEconomy.refreshPriceFor(Integer.MAX_VALUE), "refreshCapNoOverflow");
        expect(10_000, OfferEconomy.refreshPriceFor(-1), "refreshNegativeCount");
        expect(10_000, OfferEconomy.refreshPriceFor(Integer.MIN_VALUE), "refreshMinCount");

        // Payouts change only at rank boundaries; negative/over-cap inputs clamp.
        int[] thresholds = {0, 1_000, 2_000, 4_000, 6_000};
        int[] money = {6_000, 7_500, 9_000, 10_500, 12_000};
        for (int index = 0; index < thresholds.length; index++) {
            expect(money[index], OfferEconomy.moneyFor(6_000, thresholds[index]), "rankStart" + index);
            if (index > 0) {
                expect(money[index - 1], OfferEconomy.moneyFor(6_000, thresholds[index] - 1),
                        "beforeRank" + index);
            }
        }
        expect(12_000, OfferEconomy.moneyFor(6_000, 10_000), "ratingCap");
        expect(12_000, OfferEconomy.moneyFor(6_000, Integer.MAX_VALUE), "ratingClampHigh");
        expect(6_000, OfferEconomy.moneyFor(6_000, Integer.MIN_VALUE), "ratingClampLow");
        expect(0, OfferEconomy.moneyFor(-1, 6_000), "negativeMoney");
        expect(Integer.MAX_VALUE, OfferEconomy.moneyFor(Integer.MAX_VALUE, 6_000), "moneyNoOverflow");
        expect(626, OfferEconomy.moneyFor(501, 1_000), "roundToRouble");

        // Base amounts.
        expect(5_000, OfferEconomy.moneyBaseFor(0.0F), "moneyMin");
        expect(5_000, OfferEconomy.moneyBaseFor(0.03F), "moneyLow");
        expect(20_000, OfferEconomy.moneyBaseFor(0.999F), "moneyMax");
        if (OfferEconomy.moneyBaseFor(0.5F) % 500 != 0) {
            throw new AssertionError("money must step by 500");
        }
        checks++;
        expect(500, OfferEconomy.lowMoneyFor(0.0F), "lowMin");
        expect(2_000, OfferEconomy.lowMoneyFor(0.999F), "lowMax");

        // Item count distribution boundaries: 75/10/7/4.5/2.5/1.
        expect(0, OfferEconomy.itemCountFor(0.0F), "items0");
        expect(0, OfferEconomy.itemCountFor(0.749F), "items0Edge");
        expect(1, OfferEconomy.itemCountFor(0.75F), "items1");
        expect(1, OfferEconomy.itemCountFor(0.849F), "items1Edge");
        expect(2, OfferEconomy.itemCountFor(0.85F), "items2");
        expect(2, OfferEconomy.itemCountFor(0.919F), "items2Edge");
        expect(3, OfferEconomy.itemCountFor(0.92F), "items3");
        expect(3, OfferEconomy.itemCountFor(0.964F), "items3Edge");
        expect(4, OfferEconomy.itemCountFor(0.965F), "items4");
        expect(4, OfferEconomy.itemCountFor(0.989F), "items4Edge");
        expect(5, OfferEconomy.itemCountFor(0.99F), "items5");
        expect(5, OfferEconomy.itemCountFor(0.999F), "items5Edge");

        // Slot distribution boundaries.
        expect(0, OfferEconomy.slotsFor(0.0F), "slotsEmpty");
        expect(0, OfferEconomy.slotsFor(0.149F), "slotsEmptyEdge");
        expect(1, OfferEconomy.slotsFor(0.15F), "slotsOne");
        expect(1, OfferEconomy.slotsFor(0.749F), "slotsOneEdge");
        expect(2, OfferEconomy.slotsFor(0.75F), "slotsTwo");
        expect(2, OfferEconomy.slotsFor(0.999F), "slotsTwoEdge");

        // Levels now belong to the destination instead of a random distribution.
        expect(1, ProjectYPdaCatalog.QUEST_LOCATION.level(), "agropromLevel");

        // Per-faction quest pools: every grouping contact issues only its own
        // thematic work, and the elite hunter hunt sits at the top of the
        // MercNET roll instead of dominating the whole board.
        expect(Type.TERRITORY_CHECK, OfferEconomy.typeFor(0, 0.0F), "stalkerFirst");
        expect(Type.POTERYASHKA, OfferEconomy.typeFor(0, 0.95F), "stalkerLast");
        expect(Type.ARTIFACT_DELIVERY, OfferEconomy.typeFor(1, 0.0F), "scientistsFirst");
        expect(Type.MUTANT_HUNT, OfferEconomy.typeFor(1, 0.95F), "scientistsLast");
        expect(Type.SQUAD_HUNT, OfferEconomy.typeFor(2, 0.0F), "mercnetFirst");
        expect(Type.HUNTER_HUNT, OfferEconomy.typeFor(2, 0.95F), "mercnetElite");
        expect(Type.STASH_RAID, OfferEconomy.typeFor(3, 0.0F), "tradeOnly");
        expect(Type.STASH_RAID, OfferEconomy.typeFor(3, 0.95F), "tradeOnlyHigh");
        expect(null, OfferEconomy.typeFor(-1, 0.5F), "unknownFaction");
        expect(null, OfferEconomy.typeFor(4, 0.5F), "factionOutOfRange");
        for (int faction = 0; faction < ProjectYPdaCatalog.FACTIONS.size(); faction++) {
            var pool = ProjectYPdaCatalog.typesFor(faction);
            for (int step = 0; step < 1_000; step++) {
                Type type = OfferEconomy.typeFor(faction, step / 1_000.0F);
                if (type == null || !pool.contains(type)) {
                    throw new AssertionError("typeFor escaped the faction pool: faction="
                            + faction + " roll=" + step / 1_000.0F + " type=" + type);
                }
            }
        }
        checks++;

        expect(30L * 60L * 1000L, OfferEconomy.ROTATION_MILLIS, "rotation");
        if (OfferEconomy.MIN_RATING_REWARD != 20 || OfferEconomy.MAX_RATING_REWARD != 50) {
            throw new AssertionError("rating reward range must be 20..50");
        }
        checks++;
        System.out.println("Offer economy: " + checks + " checks passed.");
    }

    private static void expect(long expected, long actual, String name) {
        checks++;
        if (expected != actual) {
            throw new AssertionError(name + " expected=" + expected + " actual=" + actual);
        }
    }

    private static void expect(boolean expected, boolean actual, String name) {
        checks++;
        if (expected != actual) {
            throw new AssertionError(name + " expected=" + expected + " actual=" + actual);
        }
    }

    private static void expect(Object expected, Object actual, String name) {
        checks++;
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError(name + " expected=" + expected + " actual=" + actual);
        }
    }
}
