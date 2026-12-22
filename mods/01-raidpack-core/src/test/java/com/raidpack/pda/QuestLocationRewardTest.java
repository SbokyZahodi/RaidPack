package com.raidpack.pda;

import com.raidpack.pda.QuestRewardTable.RewardItem;
import com.raidpack.pda.RatingProgression.Rank;
import com.raidpack.trade.ProjectYTradeCatalog;
import com.raidpack.trade.ProjectYTradeCatalog.Category;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

import java.util.HashSet;
import java.util.List;
import java.util.Random;

/** Regression checks for Agroprom gear rolls and saved rewards, without starting Minecraft. */
public final class QuestLocationRewardTest {
    private static final QuestLocation LOCATION = QuestLocation.AGROPROM;

    public static void main(String[] args) {
        require(LOCATION.level() == 1, "Agroprom must be level 1");
        require(QuestLocation.fromId("agroprom") == LOCATION, "Location identifier changed");
        require(QuestLocation.fromId("") == LOCATION, "Old saves must resolve to Agroprom");
        require(QuestLocation.fromId("unknown") == LOCATION, "Unknown location must use a safe ceiling");
        for (Rank rank : Rank.values()) {
            require(LOCATION.allows(rank) == (rank == Rank.NOVICE || rank == Rank.EXPERIENCED),
                    "Wrong Agroprom gear ceiling: " + rank);
            require(QuestLocation.SVALKA.allows(rank) == (rank == Rank.VETERAN),
                    "Wrong Svalka gear rank band: " + rank);
            require(QuestLocation.SVALKA.allowsMax(rank) == (rank.ordinal() <= Rank.VETERAN.ordinal()),
                    "Wrong Svalka non-gear rank ceiling: " + rank);
        }
        checkRolls();
        checkSvalkaRolls();
        checkStashGear();
        checkSavedRewards();
        System.out.println("Quest location rewards: 2000 rolls, rank ceiling, tier-2 veteran band, stash pools, "
                + "old board/active saves and reward round trips passed (no game started).");
    }

    private static void checkSvalkaRolls() {
        HashSet<Rank> gearRanks = new HashSet<>();
        for (int seed = 0; seed < 2_000; seed++) {
            List<RewardItem> rewards = QuestRewardTable.roll(new Random(seed), QuestLocation.SVALKA, 5, offer -> true);
            for (RewardItem reward : rewards) {
                var offer = ProjectYTradeCatalog.byId(reward.catalogId());
                require(offer != null && QuestRewardTable.allows(offer, QuestLocation.SVALKA),
                        "Invalid Svalka reward: " + reward);
                if (QuestRewardTable.isGear(offer)) {
                    require(offer.minRank() == Rank.VETERAN,
                            "Tier-2 reward rolled non-veteran gear: " + offer.id() + " (" + offer.minRank() + ")");
                    gearRanks.add(offer.minRank());
                }
            }
        }
        require(gearRanks.equals(new HashSet<>(List.of(Rank.VETERAN))),
                "Tier-2 board rewards must roll veteran gear only: " + gearRanks);
        List<RewardItem> t1Gear = List.of(
                new RewardItem("pistol_glock", 1),
                new RewardItem("smg_ump45", 1),
                new RewardItem("rifle_m4a1", 1),
                new RewardItem("caffeine_tablets", 2));
        var upgraded = QuestRewardTable.forLocation(t1Gear, QuestLocation.SVALKA);
        require(upgraded.size() == t1Gear.size(), "Tier-2 migration must keep reward count");
        for (int i = 0; i < 3; i++) {
            var offer = ProjectYTradeCatalog.byId(upgraded.get(i).catalogId());
            require(offer != null && offer.minRank() == Rank.VETERAN,
                    "Tier-2 migration left non-veteran gear: " + upgraded.get(i));
        }
        require(upgraded.get(3).equals(t1Gear.get(3)),
                "Tier-2 migration must keep consumables intact");
    }

    private static void checkRolls() {
        HashSet<Rank> gearRanks = new HashSet<>();
        for (int seed = 0; seed < 2_000; seed++) {
            List<RewardItem> rewards = QuestRewardTable.roll(new Random(seed), LOCATION, 5, offer -> true);
            require(!rewards.isEmpty() && rewards.size() <= 5, "Invalid reward count");
            require(rewards.stream().map(RewardItem::catalogId).distinct().count() == rewards.size(),
                    "New rolls must not contain duplicate items");
            for (RewardItem reward : rewards) {
                var offer = ProjectYTradeCatalog.byId(reward.catalogId());
                require(offer != null && LOCATION.allows(offer.minRank()), "Oversized reward: " + reward);
                if (offer.category() == Category.ARMOR || offer.gunId() != null) {
                    gearRanks.add(offer.minRank());
                }
            }
            require(rewards.equals(QuestRewardTable.roll(new Random(seed), LOCATION, 5, offer -> true)),
                    "Same seed must produce the same board rewards");
        }
        require(gearRanks.equals(new HashSet<>(List.of(Rank.NOVICE, Rank.EXPERIENCED))),
                "Both Novice and Experienced equipment should be possible");
        require(QuestRewardTable.roll(new Random(3), LOCATION, 5, offer -> false).isEmpty(),
                "Missing content must not produce phantom rewards");
        var medicineOnly = QuestRewardTable.roll(new Random(3), LOCATION, 5,
                offer -> offer.sub() == ProjectYTradeCatalog.Sub.MEDICINE);
        require(!medicineOnly.isEmpty(), "Missing gear should fall back to available medicine");
        require(medicineOnly.stream().allMatch(reward -> ProjectYTradeCatalog.byId(reward.catalogId()).sub()
                == ProjectYTradeCatalog.Sub.MEDICINE), "Unavailable gear escaped fallback");
    }

    private static void checkStashGear() {
        for (Category category : List.of(Category.WEAPONS, Category.ARMOR)) {
            var offers = QuestStashLoot.gearOffers(LOCATION, category);
            require(!offers.isEmpty(), "Empty stash equipment pool: " + category);
            require(offers.stream().allMatch(offer -> LOCATION.allows(offer.minRank())
                    && offer.sub() != ProjectYTradeCatalog.Sub.AMMO), "Advanced equipment in quest stash");
            require(offers.stream().noneMatch(offer -> "rifle_ak47".equals(offer.id())),
                    "Veteran AK-47 must not appear in an Agroprom quest cache");
            var svalkaOffers = QuestStashLoot.gearOffers(QuestLocation.SVALKA, category);
            require(!svalkaOffers.isEmpty(), "Empty Svalka stash equipment pool: " + category);
            require(svalkaOffers.stream().allMatch(offer -> QuestRewardTable.isGear(offer)
                    && offer.minRank() == Rank.VETERAN),
                    "Svalka quest cache must contain only veteran gear");
        }
    }

    private static void checkSavedRewards() {
        // Machine guns have no starter subgroup: their replacement must still
        // be a gun, rather than an ammo stack from the wider weapons category.
        for (var offer : ProjectYTradeCatalog.all()) {
            var migrated = QuestRewardTable.forLocation(List.of(new RewardItem(offer.id(), 1)), LOCATION);
            require(migrated.size() == 1, "Catalog reward vanished during migration: " + offer.id());
            var replacement = ProjectYTradeCatalog.byId(migrated.get(0).catalogId());
            require(LOCATION.allows(replacement.minRank()), "Oversized migrated catalog reward");
            require(offer.gunId() == null || replacement.gunId() != null,
                    "Gun reward turned into ammunition: " + offer.id());
        }
        List<RewardItem> oldItems = List.of(new RewardItem("pistol_deagle", 2),
                new RewardItem("smg_vector", 1), new RewardItem("armor_bulat", 1),
                new RewardItem("rifle_ak47", 1), new RewardItem("caffeine_tablets", 3));
        var normalized = QuestRewardTable.forLocation(oldItems, LOCATION);
        require(normalized.size() == oldItems.size(), "Migration must retain reward stack count");
        for (int index = 0; index < normalized.size(); index++) {
            var replacement = ProjectYTradeCatalog.byId(normalized.get(index).catalogId());
            var previous = ProjectYTradeCatalog.byId(oldItems.get(index).catalogId());
            require(LOCATION.allows(replacement.minRank()), "Migration left oversized gear");
            require(replacement.category() == previous.category(), "Migration changed reward category");
            require(normalized.get(index).count() == oldItems.get(index).count(), "Migration changed stack count");
        }
        require(normalized.get(4).equals(oldItems.get(4)), "Allowed rewards must remain unchanged");
        require(QuestRewardTable.forLocation(normalized, LOCATION).equals(normalized),
                "Reading migrated rewards again must not reroll them");

        // A previously rolled tier-3 offer without a location still targets Agroprom.
        // Stash work is issued by the trade-association channel (catalog index 3).
        var oldOffer = new ProjectYOfferBoard.Offer("old_offer", 3, ProjectYPdaCatalog.Type.STASH_RAID,
                LOCATION, 1_500, 35, oldItems, ProjectYPdaCatalog.Urgency.URGENT);
        CompoundTag stored = new CompoundTag();
        oldOffer.write(stored);
        stored.remove("location");
        stored.putInt("tier", 3);
        var read = ProjectYOfferBoard.Offer.read(stored);
        require(read != null && read.tier() == 1 && read.location() == LOCATION,
                "Legacy random tier must not override location level");
        require(read.items().equals(normalized) && read.baseMoney() == 1_500 && read.ratingReward() == 35,
                "Board migration changed promised currency rewards");
        require(read.urgencyOrRegular() == ProjectYPdaCatalog.Urgency.URGENT,
                "Board offer lost its rolled urgency");
        CompoundTag legacyNdbt = new CompoundTag();
        read.write(legacyNdbt);
        legacyNdbt.remove("urgency");
        require(ProjectYOfferBoard.Offer.read(legacyNdbt).urgencyOrRegular()
                        == ProjectYPdaCatalog.Urgency.REGULAR,
                "Legacy offers without a deadline must read as regular");
        CompoundTag roundTrip = new CompoundTag();
        read.write(roundTrip);
        require("agroprom".equals(roundTrip.getString("location")), "Board did not save the destination");
        require(read.equals(ProjectYOfferBoard.Offer.read(roundTrip)), "Board NBT round trip changed rewards");

        CompoundTag active = new CompoundTag();
        active.putString("project_y_quest_offer_type", "STASH_RAID");
        active.putInt("project_y_quest_offer_trader", 0);
        active.putInt("project_y_quest_offer_money", 1_500);
        active.putInt("project_y_quest_offer_rep", 35);
        ListTag items = stored.getList("items", net.minecraft.nbt.Tag.TAG_COMPOUND);
        active.put("project_y_quest_offer_items", items.copy());
        var meta = ProjectYQuestDirector.metaFromState(active, "old_offer");
        require(meta != null && meta.location() == LOCATION && meta.items().equals(normalized),
                "Old accepted quests must use the same restrictions as displayed offers");
        require(meta.baseMoney() == 1_500 && meta.ratingReward() == 35, "Active currency rewards changed");
        var legacy = ProjectYQuestDirector.metaFromState(new CompoundTag(), ProjectYPdaCatalog.STASH_RAID_ID);
        require(legacy != null && legacy.location() == LOCATION, "Legacy template quest lost its location");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
