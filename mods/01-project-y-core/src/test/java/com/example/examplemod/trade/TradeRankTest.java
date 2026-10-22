package com.example.examplemod.trade;

import com.example.examplemod.pda.RatingProgression;
import com.example.examplemod.pda.RatingProgression.Rank;

import java.util.EnumSet;

/** Catalog/rank checks only: no item stack, world, client or Forge bootstrap. */
public final class TradeRankTest {
    public static void main(String[] args) {
        EnumSet<Rank> weaponRanks = EnumSet.noneOf(Rank.class);
        EnumSet<Rank> armorRanks = EnumSet.noneOf(Rank.class);
        int checked = 0;
        for (var offer : ProjectYTradeCatalog.all()) {
            boolean exempt = offer.category() == ProjectYTradeCatalog.Category.CONSUMABLES
                    || offer.category() == ProjectYTradeCatalog.Category.FURNITURE
                    || offer.category() == ProjectYTradeCatalog.Category.DEVICES
                    || offer.sub() == ProjectYTradeCatalog.Sub.AMMO;
            if (exempt) {
                require(offer.minRank() == Rank.NOVICE, "Exempt offer has a rank gate: " + offer.id());
                for (int rating : new int[]{Integer.MIN_VALUE, 0, 999, 1_000, 2_000, 4_000, 6_000, 10_000}) {
                    require(offer.isUnlocked(rating), "Exempt offer is locked: " + offer.id());
                }
            } else {
                require(offer.category() == ProjectYTradeCatalog.Category.WEAPONS
                        || offer.category() == ProjectYTradeCatalog.Category.ARMOR, "Unknown gated category");
                int threshold = offer.minRank().threshold();
                require(offer.isUnlocked(threshold), "Offer locked at its required rank: " + offer.id());
                if (threshold > 0) {
                    require(!offer.isUnlocked(threshold - 1), "Early unlock: " + offer.id());
                    require(!offer.isUnlocked(0), "Advanced gear available to novice: " + offer.id());
                    require(!offer.isUnlocked(RatingProgression.changed(threshold, -10)),
                            "Downgrade must close purchases: " + offer.id());
                }
                require(offer.isUnlocked(RatingProgression.MAX_RATING), "Legend cannot buy: " + offer.id());
                (offer.category() == ProjectYTradeCatalog.Category.ARMOR ? armorRanks : weaponRanks)
                        .add(offer.minRank());
            }
            checked++;
        }
        require(weaponRanks.equals(EnumSet.allOf(Rank.class)), "Every rank needs a weapon unlock");
        require(armorRanks.equals(EnumSet.complementOf(EnumSet.of(Rank.LEGEND))),
                "Every non-Legend rank needs an armor unlock");
        require(ProjectYTradeCatalog.byId("pistol_taurus943").isUnlocked(0), "Starter pistol is required");
        require(ProjectYTradeCatalog.byId("armor_kyrtka").isUnlocked(0), "Starter suit is required");
        require(!ProjectYTradeCatalog.byId("sniper_m95").isUnlocked(5_999), "M95 is Legend gear");
        require(ProjectYTradeCatalog.byId("armor_legion").minRank() == Rank.MASTER, "Legion is Master gear");

        // Exemptions survive future catalog entries with an accidental higher rank.
        var ammo = ProjectYTradeCatalog.Offer.ammo("future_ammo", "tacz:9mm", 60, 100, Rank.LEGEND);
        require(ammo.isUnlocked(0), "Ammo must remain available to novices");
        var consumable = new ProjectYTradeCatalog.Offer("future_med", ProjectYTradeCatalog.Category.CONSUMABLES,
                ProjectYTradeCatalog.Sub.MEDICINE, "examplemod:medkit", 1, 100, Rank.LEGEND);
        require(consumable.isUnlocked(0), "Medicine must remain available to novices");
        var furniture = new ProjectYTradeCatalog.Offer("future_chair", ProjectYTradeCatalog.Category.FURNITURE,
                ProjectYTradeCatalog.Sub.FURNITURE_REST, "zcraft_decorations:sfz_dengzi", 1, 100, Rank.LEGEND);
        require(furniture.isUnlocked(0), "Furniture must remain available to novices");
        var device = new ProjectYTradeCatalog.Offer("future_detector", ProjectYTradeCatalog.Category.DEVICES,
                ProjectYTradeCatalog.Sub.DETECTORS, "examplemod:detector_otklik", 1, 15_000, Rank.LEGEND);
        require(device.isUnlocked(0), "Devices must remain available to novices");
        System.out.println("Trade ranks: " + checked
                + " catalog offers, thresholds, downgrade, starter gear and exemptions passed (no game started).");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
