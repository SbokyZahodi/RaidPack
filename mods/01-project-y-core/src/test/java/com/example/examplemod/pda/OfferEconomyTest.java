package com.example.examplemod.pda;

import com.example.examplemod.pda.ProjectYPdaCatalog.Type;

/** Offline checks for the contact offer economy (no game bootstrap). */
public final class OfferEconomyTest {
    private static int checks;

    private OfferEconomyTest() {
    }

    public static void main(String[] args) {
        expect(20_000, OfferEconomy.refreshPriceFor(0), "firstRefresh");
        expect(40_000, OfferEconomy.refreshPriceFor(1), "secondRefresh");
        expect(60_000, OfferEconomy.refreshPriceFor(2), "thirdRefresh");
        expect(80_000, OfferEconomy.refreshPriceFor(3), "fourthRefresh");
        expect(Integer.MAX_VALUE, OfferEconomy.refreshPriceFor(Integer.MAX_VALUE), "refreshNoOverflow");
        expect(20_000, OfferEconomy.refreshPriceFor(-1), "refreshNegativeCount");
        expect(20_000, OfferEconomy.refreshPriceFor(Integer.MIN_VALUE), "refreshMinCount");

        // Payouts are flat: rank gates gear, never money.
        expect(6_000, OfferEconomy.moneyFor(6_000), "flatMoney");
        expect(0, OfferEconomy.moneyFor(-1), "negativeMoney");
        expect(Integer.MAX_VALUE, OfferEconomy.moneyFor(Integer.MAX_VALUE), "moneyNoOverflow");
        expect(501, OfferEconomy.moneyFor(501), "noHiddenRounding");

        // Refusing an accepted contract returns half of the payout.
        expect(3_000, OfferEconomy.refusalCompensation(6_000), "refusalHalf");
        expect(3_000, OfferEconomy.refusalCompensation(6_001), "refusalFloor");
        expect(0, OfferEconomy.refusalCompensation(0), "refusalZero");
        expect(0, OfferEconomy.refusalCompensation(-5_000), "refusalNegative");
        expect(1_073_741_823, OfferEconomy.refusalCompensation(Integer.MAX_VALUE),
                "refusalNoOverflow");
        ContractCancellation.Terms normal = ContractCancellation.terms(6_000, 80);
        expect(3_000, normal.compensation(), "refusalCompensation");
        expect(80, normal.reputationPenalty(), "refusalKeepsPromisedReputation");
        ContractCancellation.Terms larger = ContractCancellation.terms(12_000, 60);
        expect(6_000, larger.compensation(), "refusalUsesPayout");
        expect(60, larger.reputationPenalty(), "refusalReputationStaysPromised");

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

        // The shared board limit counts accepted contracts, so every roll only
        // fills the remaining slots. Ten open contracts spread 3/3/2/2 across
        // four channels; the shuffled remainder must not always favour the first.
        expect(10, OfferEconomy.MAX_OPEN_CONTRACTS, "openContractLimit");
        java.util.Random slotRandom = new java.util.Random(7);
        int[] full = OfferEconomy.slotsFor(OfferEconomy.MAX_OPEN_CONTRACTS, 4, slotRandom);
        expect(10, sum(full), "fullBoardFillsTenContracts");
        for (int slots : full) {
            if (slots != 2 && slots != 3) {
                throw new AssertionError("ten contracts must spread as 3/3/2/2, got " + slots);
            }
        }
        checks++;
        expect(0, sum(OfferEconomy.slotsFor(0, 4, slotRandom)), "emptyCapacity");
        expect(3, sum(OfferEconomy.slotsFor(3, 4, slotRandom)), "partialCapacity");
        expect(1, max(OfferEconomy.slotsFor(3, 4, slotRandom)), "partialCapacitySpreads");
        expect(0, sum(OfferEconomy.slotsFor(-5, 4, slotRandom)), "negativeCapacity");
        expect(0, OfferEconomy.slotsFor(5, 0, slotRandom).length, "noContacts");
        boolean firstChannelVaries = false;
        for (int seed = 0; seed < 32; seed++) {
            if (OfferEconomy.slotsFor(10, 4, new java.util.Random(seed))[0] == 3) {
                firstChannelVaries = true;
                break;
            }
        }
        expect(true, firstChannelVaries, "shuffledRemainder");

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
        if (OfferEconomy.MIN_RATING_REWARD != 60 || OfferEconomy.MAX_RATING_REWARD != 80) {
            throw new AssertionError("rating reward range must be 60..80");
        }
        checks++;
        System.out.println("Offer economy: " + checks + " checks passed.");
    }

    private static int sum(int[] values) {
        int total = 0;
        for (int value : values) {
            total += value;
        }
        return total;
    }

    private static int max(int[] values) {
        int maximum = 0;
        for (int value : values) {
            maximum = Math.max(maximum, value);
        }
        return maximum;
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
