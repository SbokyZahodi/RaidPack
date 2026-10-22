package com.example.examplemod.trade;

import com.example.examplemod.armor.ArmorProfile;
import com.example.examplemod.content.LegacyArmorBalance;
import com.example.examplemod.content.LegacyArmorDefinition;
import com.example.examplemod.pda.RatingProgression.Rank;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Price progression checks using catalog metadata only; no game or registry bootstrap. */
public final class TradeEconomyTest {
    // Planning ceiling for a routine successful raid's net profit, not a guaranteed payout.
    private static final int NET_RAID_ROUBLES = 25_000;
    private static final int STARTING_ROUBLES = 30_000;

    public static void main(String[] args) {
        List<ProjectYTradeCatalog.Offer> offers = ProjectYTradeCatalog.all();
        var detector = ProjectYTradeCatalog.byId("detector_otklik");
        require(detector != null && detector.price() == 15_000, "Otklik must cost 15,000 roubles");
        require(detector.count() == 1 && detector.itemId().equals("examplemod:detector_otklik"),
                "Detector offer must deliver one Otklik");
        require(detector.category() == ProjectYTradeCatalog.Category.DEVICES
                && detector.sub() == ProjectYTradeCatalog.Sub.DETECTORS
                && ProjectYTradeCatalog.subsOf(ProjectYTradeCatalog.Category.DEVICES).contains(detector.sub()),
                "Detector must appear in the Devices/Detectors category");
        require(detector.isUnlocked(0), "Otklik must be available to a novice");
        for (var offer : offers) {
            require(offer.price() > 0, "Non-positive price: " + offer.id());
            if (offer.sub() == ProjectYTradeCatalog.Sub.RIFLE) {
                require(offer.price() >= 2 * NET_RAID_ROUBLES,
                        "Rifle must cost at least two routine raids: " + offer.id());
            }
            if (offer.category() == ProjectYTradeCatalog.Category.ARMOR
                    && offer.minRank() != Rank.NOVICE) {
                require(offer.price() >= 2 * NET_RAID_ROUBLES,
                        "Advanced armor must cost at least two routine raids: " + offer.id());
            }
            if (offer.sub() == ProjectYTradeCatalog.Sub.SHOTGUN) {
                int cheapestComparableRifle = offers.stream()
                        .filter(candidate -> candidate.sub() == ProjectYTradeCatalog.Sub.RIFLE
                                && candidate.minRank().ordinal() >= offer.minRank().ordinal())
                        .mapToInt(ProjectYTradeCatalog.Offer::price).min().orElseThrow();
                require(offer.price() < cheapestComparableRifle,
                        "Shotgun exceeds a rifle at the same or next rank: " + offer.id());
            }
        }

        int starter = price("pistol_taurus943") + price("armor_kyrtka")
                + price("ammo_9mm") + price("medkit")
                + 2 * price("ration_bread");
        require(starter <= STARTING_ROUBLES, "Novice must afford a first-raid kit");
        require(ProjectYTradeCatalog.byId("pistol_taurus943").isUnlocked(0)
                && ProjectYTradeCatalog.byId("armor_kyrtka").isUnlocked(0),
                "Starter kit must be available to a novice");

        int rifleKit = price("rifle_sks") + price("armor_kyrtka")
                + 2 * price("ammo_762x39") + price("medkit");
        require(rifleKit - STARTING_ROUBLES >= 2 * NET_RAID_ROUBLES,
                "Even with untouched starting money, a rifle kit requires saving multiple raids");

        int previousRifle = 0;
        int previousArmor = 0;
        for (Rank rank : Rank.values()) {
            int rifle = offers.stream()
                    .filter(offer -> offer.sub() == ProjectYTradeCatalog.Sub.RIFLE && offer.minRank() == rank)
                    .mapToInt(ProjectYTradeCatalog.Offer::price).min().orElse(0);
            if (rifle > 0) {
                require(rifle > previousRifle, "Rifle price floor must rise with rank: " + rank);
                previousRifle = rifle;
            }
            int armor = offers.stream()
                    .filter(offer -> offer.category() == ProjectYTradeCatalog.Category.ARMOR
                            && offer.minRank() == rank)
                    .mapToInt(ProjectYTradeCatalog.Offer::price).min().orElse(0);
            if (armor > 0) {
                require(armor > previousArmor, "Armor price floor must rise with rank: " + rank);
                previousArmor = armor;
            }
        }

        // Full OFT Legacy coverage: every suit is sold; every sold suit uses
        // the shared class, price and rank.
        Set<String> soldSuitIds = new HashSet<>();
        for (var offer : offers) {
            if (offer.category() != ProjectYTradeCatalog.Category.ARMOR) {
                continue;
            }
            require(offer.itemId().startsWith("examplemod:legacy_armor_"),
                    "Armor offer must reference a Legacy suit: " + offer.id());
            String suitId = offer.itemId().substring("examplemod:legacy_armor_".length());
            ArmorProfile profile = ArmorProfile.get(suitId);
            require(profile != null && LegacyArmorBalance.definition(suitId) != null,
                    "Sold armor must have a profile and a model: " + suitId);
            require(offer.price() == profile.price() && offer.minRank() == profile.rank(),
                    "Armor economy must match its profile: " + suitId);
            var expectedSub = switch (profile.suitClass()) {
                case COMBAT -> ProjectYTradeCatalog.Sub.ARMOR_COMBAT;
                case COMBINED -> ProjectYTradeCatalog.Sub.ARMOR_COMBINED;
                case SCIENTIFIC -> ProjectYTradeCatalog.Sub.ARMOR_SCIENTIFIC;
                case CLOTHING -> ProjectYTradeCatalog.Sub.ARMOR_CLOTHING;
            };
            require(offer.sub() == expectedSub, "Trader filter must match the suit class: " + suitId);
            soldSuitIds.add(offer.itemId());
        }
        for (LegacyArmorDefinition def : LegacyArmorBalance.DEFINITIONS) {
            String itemId = "examplemod:legacy_armor_" + def.id();
            require(def.profile().soldByTrader(), "Every suit must remain sold: " + def.id());
            require(soldSuitIds.contains(itemId), "Suit is missing from the trader: " + def.id());
        }
        require(ProjectYTradeCatalog.byId("armor_legion").minRank() == Rank.MASTER,
                "Legion must require Master rank");
        var clothing = ProjectYTradeCatalog.byId("armor_kyrtka");
        require(clothing != null && clothing.sub() == ProjectYTradeCatalog.Sub.ARMOR_CLOTHING,
                "Clothing suits must have their own trader section");
        for (var sub : ProjectYTradeCatalog.Sub.values()) {
            if (sub.parent != ProjectYTradeCatalog.Category.ARMOR) {
                continue;
            }
            require(!offersOf(sub).isEmpty(), "Empty armor group: " + sub);
        }
        System.out.println("Trade economy: class ordering, multi-raid costs, affordable starter kit, rank progression and full suit coverage passed (no game started).");
    }

    /** Registered offers of one sub-group (no availability filter). */
    private static List<ProjectYTradeCatalog.Offer> offersOf(ProjectYTradeCatalog.Sub sub) {
        List<ProjectYTradeCatalog.Offer> result = new java.util.ArrayList<>();
        for (var offer : ProjectYTradeCatalog.all()) {
            if (offer.sub() == sub) {
                result.add(offer);
            }
        }
        return result;
    }

    private static int price(String id) {
        var offer = ProjectYTradeCatalog.byId(id);
        require(offer != null, "Missing offer: " + id);
        return offer.price();
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
