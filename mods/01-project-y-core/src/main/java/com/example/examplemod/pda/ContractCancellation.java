package com.example.examplemod.pda;

/**
 * Price of a voluntary contract refusal, shared by the server and the PDA.
 *
 * <p>Refusing an accepted contract gives up the reputation it promised and
 * pays the issuing client half of the payout the work would have brought.
 * Both sides compute the terms through this class, so the card cannot
 * promise one amount while the server deducts another.</p>
 */
public final class ContractCancellation {
    /** Deducted money and lost reputation of one refused contract. */
    public record Terms(int compensation, int reputationPenalty) {
    }

    private ContractCancellation() {
    }

    /**
     * @param baseMoney    offer money
     * @param ratingReward reputation the contract would have awarded
     */
    public static Terms terms(int baseMoney, int ratingReward) {
        return new Terms(
                OfferEconomy.refusalCompensation(OfferEconomy.moneyFor(baseMoney)),
                RatingProgression.refusedQuestPenalty(ratingReward));
    }
}
