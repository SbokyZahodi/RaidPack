package com.raidpack.trade;

import com.raidpack.armor.ArmorProfile;
import com.raidpack.decor.CrateCapacity;
import com.raidpack.content.LegacyArmorBalance;
import com.raidpack.content.LegacyArmorDefinition;
import com.raidpack.pda.RatingProgression.Rank;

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
        require(storage.size() == 20, "all sold storage is classified");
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
                                "minecraft:bread", "minecraft:cooked_beef", "minecraft:golden_carrot", "raidpack:energy_drink")),
                "Trader sells exactly the four Project Y foods");
        var detector = ProjectYTradeCatalog.byId("detector_otklik");
        require(detector != null && detector.price() == 20_000, "Otklik must cost 20,000 roubles");
        require(detector.count() == 1 && detector.itemId().equals("raidpack:detector_otklik"),
                "Detector offer must deliver one Otklik");
        require(detector.category() == ProjectYTradeCatalog.Category.DEVICES
                && detector.sub() == ProjectYTradeCatalog.Sub.DETECTORS
                && ProjectYTradeCatalog.subsOf(ProjectYTradeCatalog.Category.DEVICES).contains(detector.sub()),
                "Detector must appear in the Devices/Detectors category");
        require(detector.isUnlocked(0), "Otklik must be available to a novice");
        var radar = ProjectYTradeCatalog.byId("detector_radar");
        require(radar != null && radar.price() == 60_000 && radar.isUnlocked(0),
                "Radar detector must cost 60,000 roubles and be available to a novice");
        var headlamp = ProjectYTradeCatalog.byId("headlamp");
        require(headlamp != null && headlamp.price() == 5_000 && headlamp.isUnlocked(0)
                        && headlamp.itemId().equals("raidpack:headlamp")
                        && headlamp.category() == ProjectYTradeCatalog.Category.DEVICES
                        && headlamp.sub() == ProjectYTradeCatalog.Sub.NVG,
                "Headlamp must cost 5,000 roubles in Devices/Light & NVG and be available to a novice");
        var nvg = ProjectYTradeCatalog.byId("nvg_makeshift");
        require(nvg != null && nvg.price() == 30_000 && nvg.isUnlocked(0),
                "Makeshift NVG must cost 30,000 roubles and be available to a novice");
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

        // Ammo pricing tracks caliber penetration tiers strictly: light bullet < medium < medium-heavy < heavy.
        int maxLightBullet = Math.max(price("ammo_22wmr"), Math.max(price("ammo_9mm"), price("ammo_45acp")));
        int minMedium = Math.min(Math.min(price("ammo_556"), price("ammo_57x28")),
                Math.min(price("ammo_58x42"), price("ammo_357mag")));
        int maxMedium = Math.max(Math.max(price("ammo_556"), price("ammo_57x28")),
                Math.max(price("ammo_58x42"), price("ammo_357mag")));
        int medHeavy = price("ammo_762x39");
        int minHeavy = java.util.stream.Stream.of("ammo_308", "ammo_50ae", "ammo_792x57", "ammo_3006",
                        "ammo_45_70", "ammo_500mag", "ammo_338", "ammo_50bmg")
                .mapToInt(TradeEconomyTest::price).min().orElseThrow();
        require(maxLightBullet < minMedium, "Light bullet rounds must cost less than medium rounds");
        require(maxMedium < medHeavy && price("ammo_12g") < medHeavy,
                "Medium rounds and 12g shells must cost less than medium-heavy 7.62x39");
        require(medHeavy < minHeavy, "Medium-heavy 7.62x39 must cost less than every heavy/sniper round");

        // Every weapon class progresses monotonically in price across ranks:
        // a higher-rank gun in the same class must not be cheaper than a
        // lower-rank gun (prevents regressions like an 8k .22 revolver in Master).
        for (var sub : List.of(ProjectYTradeCatalog.Sub.PISTOL, ProjectYTradeCatalog.Sub.SMG,
                ProjectYTradeCatalog.Sub.RIFLE, ProjectYTradeCatalog.Sub.SHOTGUN,
                ProjectYTradeCatalog.Sub.SNIPER, ProjectYTradeCatalog.Sub.MG)) {
            int previousMax = 0;
            for (Rank rank : Rank.values()) {
                int[] prices = offers.stream()
                        .filter(offer -> offer.sub() == sub && offer.minRank() == rank)
                        .mapToInt(ProjectYTradeCatalog.Offer::price).toArray();
                if (prices.length == 0) {
                    continue;
                }
                int min = java.util.Arrays.stream(prices).min().orElseThrow();
                int max = java.util.Arrays.stream(prices).max().orElseThrow();
                require(min > previousMax,
                        "Weapon price band must rise strictly with rank for " + sub + " at " + rank
                                + " (min=" + min + ", previousMax=" + previousMax + ")");
                previousMax = max;
            }
        }
        require(ProjectYTradeCatalog.byId("pistol_taurus943").minRank() == Rank.NOVICE,
                "Taurus 943 (.22 WMR, 8k) must be a Novice pistol");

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
            require(offer.itemId().startsWith("raidpack:legacy_armor_"),
                    "Armor offer must reference a Legacy suit: " + offer.id());
            String suitId = offer.itemId().substring("raidpack:legacy_armor_".length());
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
            String itemId = "raidpack:legacy_armor_" + def.id();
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
        require(ProjectYTradeCatalog.gunPrice("tacz:glock_17") == 10_000, "Glock trader price indexed");
        require(ProjectYTradeCatalog.gunPrice("tacz:unknown_gun") == 0, "Unknown gun has zero trader price");
        require(ProjectYFenceCatalog.weaponSellPrice("tacz:glock_17", false) == 3_500,
                "Standard weapon sells for 35% of trader price");
        require(ProjectYFenceCatalog.weaponSellPrice("tacz:ak47", false) == 42_000,
                "AK-47 sells for 35% of trader price");
        require(ProjectYFenceCatalog.weaponSellPrice("tacz:ak47", true) == 60_000,
                "Unique weapon sells for 50% of base gun trader price");
        require(ProjectYFenceCatalog.weaponSellPrice("tacz:unknown_gun", false) == 0,
                "Non-catalog weapons cannot be sold to the fence");
        for (var blueprint : com.raidpack.compat.tacz.UniqueWeapons.all()) {
            require(ProjectYFenceCatalog.weaponSellPrice(blueprint.gun(), true) > 0,
                    "Every unique blueprint resolves to a positive fence payout: " + blueprint.id());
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
