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

        // Reputation scaling: x1.0 at 0, x1.4 at 500, x1.8 at 1000.
        expect(6_000, OfferEconomy.moneyFor(6_000, 0), "rep0");
        expect(8_400, OfferEconomy.moneyFor(6_000, 500), "rep500");
        expect(10_800, OfferEconomy.moneyFor(6_000, 1_000), "rep1000");
        expect(5_520, OfferEconomy.moneyFor(6_000, -100), "repMin");
        // Clamping outside the scale.
        expect(10_800, OfferEconomy.moneyFor(6_000, 5_000), "repClampHigh");
        expect(5_520, OfferEconomy.moneyFor(6_000, -5_000), "repClampLow");

        // Base amounts per type/tier.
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

        // Tier distribution boundaries.
        expect(1, OfferEconomy.tierFor(0.0F), "tier1");
        expect(1, OfferEconomy.tierFor(0.549F), "tier1Edge");
        expect(2, OfferEconomy.tierFor(0.55F), "tier2");
        expect(2, OfferEconomy.tierFor(0.849F), "tier2Edge");
        expect(3, OfferEconomy.tierFor(0.85F), "tier3");

        // Quest type weighting: first routine type at 0, the elite hunter hunt
        // only at the top of the roll, nothing outside the enum.
        expect(Type.TERRITORY_CHECK, OfferEconomy.typeFor(0.0F), "typeFirst");
        expect(Type.MUTANT_HUNT, OfferEconomy.typeFor(0.95F), "typeRoutineLast");
        expect(Type.HUNTER_HUNT, OfferEconomy.typeFor(0.999F), "typeElite");
        for (int step = 0; step < 1_000; step++) {
            if (OfferEconomy.typeFor(step / 1_000.0F) == null) {
                throw new AssertionError("typeFor returned null");
            }
        }
        checks++;

        expect(30L * 60L * 1000L, OfferEconomy.ROTATION_MILLIS, "rotation");
        if (OfferEconomy.MIN_REP_REWARD != 20 || OfferEconomy.MAX_REP_REWARD != 50) {
            throw new AssertionError("rep range must be 20..50");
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
