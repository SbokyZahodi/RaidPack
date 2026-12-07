package com.example.examplemod.trade;

import com.example.examplemod.armor.ArmorProfile;
import com.example.examplemod.decor.CrateCapacity;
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
        var storage = offers.stream().filter(offer -> offer.capacity() > 0).toList();
        require(storage.size() == 22, "all sold storage is classified");
        for (var offer : storage)
            require(offer.price() == CrateCapacity.price(offer.capacity()),
                    "storage price follows capacity: " + offer.id());
        require(ProjectYTradeCatalog.byId("furniture_sfz_mutouxiangzi").capacity() == 18, "small crate");
        require(ProjectYTradeCatalog.byId("furniture_sfz_lengdongcang").capacity() == 72, "large freezer");
        require(ProjectYTradeCatalog.byId("furniture_sfz_dengzi").capacity() == 0
                && ProjectYTradeCatalog.byId("furniture_sfz_huojia").price() == 2500, "other furniture unchanged");
        int[] tiers = {18, 24, 30, 36, 42, 48, 54, 60, 66, 72};
        require(CrateCapacity.price(18) == 1500 && CrateCapacity.price(72) == 12000,
                "storage price endpoints");
        for (int i = 1; i < tiers.length; i++)
            require(CrateCapacity.price(tiers[i]) > CrateCapacity.price(tiers[i - 1]),
                    "storage prices grow strictly with capacity");
        require(CrateCapacity.configured("zcraft_decorations:sfz_cangkuxiangzi") == 30
                && CrateCapacity.configured("other:sfz_cangkuxiangzi") == 0,
                "configured default capacity is distinct from an unknown ID");
        var foods = offers.stream().filter(offer -> offer.sub() == ProjectYTradeCatalog.Sub.FOOD).toList();
        require(foods.size() == 4 && foods.stream().map(ProjectYTradeCatalog.Offer::itemId)
                        .collect(java.util.stream.Collectors.toSet()).equals(Set.of(
                                "minecraft:bread", "minecraft:cooked_beef", "minecraft:golden_carrot", "examplemod:energy_drink")),
                "Trader sells exactly the four Project Y foods");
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
            if (offer.sub() == ProjectYTradeCatalog.Sub.SHOTGUN) {
                int cheapestComparableRifle = offers.stream()
                        .filter(candidate -> candidate.sub() == ProjectYTradeCatalog.Sub.RIFLE
                                && candidate.minRank().ordinal() >= offer.minRank().ordinal())
                        .mapToInt(ProjectYTradeCatalog.Offer::price).min().orElseThrow();
                require(offer.price() < cheapestComparableRifle,
                        "Shotgun exceeds a rifle at the same or next rank: " + offer.id());
            }
        }

        // Mainline combat/combined upgrades still require saving for two raids.
        // Niche open overalls may cost less: rank gates capability, not a price tax.
        require(price("armor_bronj") >= 2 * NET_RAID_ROUBLES
                        && price("armor_zarya") >= 2 * NET_RAID_ROUBLES,
                "Mainline armor upgrades must require multiple routine raids");

        int starter = price("pistol_glock") + price("armor_kyrtka")
                + price("ammo_9mm") + price("medkit")
                + 2 * price("ration_bread");
        require(starter <= STARTING_ROUBLES, "Novice must afford a first-raid kit");
        require(ProjectYTradeCatalog.byId("pistol_glock").isUnlocked(0)
                && ProjectYTradeCatalog.byId("armor_kyrtka").isUnlocked(0),
                "Starter kit must be available to a novice");

        int rifleKit = price("rifle_sks") + price("armor_kyrtka")
                + 2 * price("ammo_762x39") + price("medkit");
        require(rifleKit - STARTING_ROUBLES >= 2 * NET_RAID_ROUBLES,
                "Even with untouched starting money, a rifle kit requires saving multiple raids");

        // Rank is now an availability tier, not a strict price tier: the plan
        // allows individual inversions (for example, a cheaper Veteran rifle
        // next to a more expensive Experienced one). The average still has to
        // rise, otherwise the rank would stop meaning progression.
        double previousRifle = 0;
        int previousArmor = 0;
        for (Rank rank : Rank.values()) {
            int[] rifles = offers.stream()
                    .filter(offer -> offer.sub() == ProjectYTradeCatalog.Sub.RIFLE && offer.minRank() == rank)
                    .mapToInt(ProjectYTradeCatalog.Offer::price).toArray();
            if (rifles.length > 0) {
                double average = java.util.Arrays.stream(rifles).average().orElse(0);
                require(average > previousRifle, "Average rifle price must rise with rank: " + rank);
                previousRifle = average;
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
            require(soldSuitIds.contains(itemId) == def.profile().soldByTrader(),
                    "Trader availability must match the suit profile: " + def.id());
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
