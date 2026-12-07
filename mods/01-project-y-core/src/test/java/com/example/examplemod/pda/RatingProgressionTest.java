package com.example.examplemod.pda;

import net.minecraft.nbt.CompoundTag;

/** Offline rank, persistence and migration checks; no player or world is started. */
public final class RatingProgressionTest {
    public static void main(String[] args) {
        var ranks = RatingProgression.Rank.values();
        int[] starts = {0, 1_000, 2_500, 5_000, 9_000};
        for (int index = 0; index < starts.length; index++) {
            require(RatingProgression.rankFor(starts[index]) == ranks[index], "Rank at threshold");
            if (index > 0) {
                require(RatingProgression.rankFor(starts[index] - 1) == ranks[index - 1],
                        "Rank before threshold");
                require(RatingProgression.rankFor(RatingProgression.changed(starts[index], -10))
                        == ranks[index - 1], "Penalty can lower rank");
            }
        }
        require(RatingProgression.rankFor(10_000) == RatingProgression.Rank.LEGEND, "Cap rank");
        require(RatingProgression.rankDirection(999, 1_000) == 1, "Crossing a threshold promotes");
        require(RatingProgression.rankDirection(1_000, 999) == -1, "Dropping below a threshold demotes");
        require(RatingProgression.rankDirection(1_000, 1_999) == 0, "Same rank has no direction");
        require(RatingProgression.rankDirection(0, RatingProgression.MAX_RATING) == 1,
                "Large reward can cross several ranks");
        require(RatingProgression.rankDirection(RatingProgression.MAX_RATING, 0) == -1,
                "Large penalty can cross several ranks");
        require(RatingProgression.rankDirection(10_000, Integer.MAX_VALUE) == 0,
                "Capped reward cannot change rank");
        require(RatingProgression.changed(9_995, 50) == 10_000, "Capped reward");
        require(RatingProgression.changed(5, -10) == 0, "Penalty floors at zero");
        require(RatingProgression.failedQuestsPenalty(20, 30, 50) == 50,
                "Quest fail penalty is half each reward");
        require(RatingProgression.failedQuestsPenalty(21) == 10,
                "Odd reward halves down");
        require(RatingProgression.failedQuestsPenalty(0) == 0,
                "Zero reward costs nothing");
        require(RatingProgression.failedQuestsPenalty(50, 50, 50, 50) == 100,
                "Quest fail penalty caps at 100");
        require(RatingProgression.failedQuestsPenalty(50, 50, 50, 50, 50, 50) == 100,
                "Extra failed quests stay capped at 100");
        require(RatingProgression.failedQuestsPenalty() == 0,
                "No failed quests cost nothing");
        require(RatingProgression.refusedQuestPenalty(80) == 80,
                "A refused contract costs its promised reputation");
        require(RatingProgression.refusedQuestPenalty(60) == 60,
                "The cheapest contracts keep their own penalty");
        require(RatingProgression.refusedQuestPenalty(0) == 0,
                "A zero-reputation contract costs no reputation");
        require(RatingProgression.refusedQuestPenalty(-20) == 0,
                "A malformed reward never heals the refusing character");
        require(RatingProgression.changed(99,
                -RatingProgression.failedQuestsPenalty(50, 50, 50, 50)) == 0,
                "Raid penalty floors at zero");
        require(RatingProgression.changed(10_000, Integer.MAX_VALUE) == 10_000, "No reward overflow");
        require(RatingProgression.changed(0, Integer.MIN_VALUE) == 0, "No penalty overflow");

        CompoundTag fresh = new CompoundTag();
        require(RatingData.get(fresh) == 0, "New character starts at zero");
        require(RatingData.change(fresh, 50) == 50, "Quest points persist");

        CompoundTag old = new CompoundTag();
        CompoundTag contacts = new CompoundTag();
        contacts.putInt("centa", 100);
        contacts.putInt("sych", 900); // Current id wins over its old alias.
        contacts.putInt("lada", 200); // Prototype id is accepted when current id is absent.
        contacts.putInt("umnik", -100); // Negative debt is not imported.
        contacts.putInt("skif", 1_000);
        contacts.putInt("voron", Integer.MAX_VALUE); // Old scale was capped at 1000.
        old.put("project_y_pda_reputation", contacts);
        require(RatingData.get(old) == 2_875, "Import and rescale old contact points once");
        require(RatingData.get(old) == 2_875, "Login does not import points again");
        require(old.getCompound("project_y_pda_reputation").equals(contacts), "Old data is preserved");
        RatingData.change(old, -2_875);
        require(RatingData.get(old) == 0, "Zero rating does not trigger re-import");
        RatingData.change(old, 9_995);
        require(RatingData.change(old, 50) == 10_000, "Persistent reward clamps at cap");
        CompoundTag clone = new CompoundTag();
        RatingData.copy(old, clone);
        require(RatingData.get(clone) == 10_000, "Rating survives player cloning");
        RatingData.change(old, -10);
        require(RatingData.get(clone) == 10_000, "Clone owns independent rating state");
        CompoundTag postPenalty = new CompoundTag();
        RatingData.copy(old, postPenalty);
        require(RatingData.get(postPenalty) == 9_990, "Clone retains already-applied raid penalty");
        require(RatingData.get(old.copy()) == 9_990, "Reload of saved NBT preserves rating");
        migratedRank();
        workPayouts();
        fieldRewards();
        System.out.println("Player rating: rank boundaries, limits, migration and persistence passed (no game started).");
    }

    private static void migratedRank() {
        CompoundTag old = new CompoundTag();
        old.putInt("project_y_rating", 3_000);
        old.putInt("project_y_rating_raid_start", 2_000);
        require(RatingData.get(old) == 3_750, "Veteran retains half of progress to master");
        require(RatingData.raidStart(old) == 2_500, "In-flight raid baseline uses the same scale");
        require(RatingData.change(old, 1) == 3_751 && RatingData.get(old.copy()) == 3_751,
                "The new value is never migrated a second time");
        require(RatingProgression.migrate(6_000) == 9_000, "Existing legends keep their rank");
    }

    private static void workPayouts() {
        require(RatingProgression.workDelta(500, 80, 1) == 80, "T1 novice contract");
        require(RatingProgression.workDelta(1_001, 80, 1) == 40, "T1 experienced contract");
        require(RatingProgression.workDelta(2_500, 80, 1) == 20, "T1 veteran contract");
        require(RatingProgression.workDelta(2_990, 80, 1) == 10, "T1 cannot overshoot its cap");
        require(RatingProgression.workDelta(3_000, 80, 1) == 0, "T1 pays zero rating at the cap");
        require(RatingProgression.workDelta(3_100, 60, 1) == 0, "Returning to T1 preserves higher rating");
        require(RatingProgression.workDelta(2_500, -60, 1) == -15, "T1 veteran assignment penalty scales");
        require(RatingProgression.workDelta(5_000, -60, 1) == 0, "T1 master assignments have no rating effect");
        require(RatingProgression.workDelta(3_000, 80, 2) == 80, "T2 work can cross the T1 cap");
        require(RatingProgression.workDelta(8_990, -60, 2) == -60, "T2 assignments retain the standard penalty");
        require(RatingProgression.workDelta(9_995, 80, 2) == 5, "T2 work respects the global cap");
    }

    private static void fieldRewards() {
        int previous = 0;
        for (String rank : new String[]{"NOVICE", "SKILLED", "VETERAN", "MASTER"}) {
            int reward = RaidRatingRewards.npcHalfPoints(rank);
            require(reward > previous, "Harder NPC ranks grant more rating");
            previous = reward;
        }
        require(RaidRatingRewards.mutant("pseudogigant") > RaidRatingRewards.mutant("dog"),
                "Dangerous mutants grant more than common pack animals");
        require(RaidRatingRewards.mutant("unknown") == 0, "Unknown mutant does not pay");
        CompoundTag source = new CompoundTag();
        require(RaidRatingRewards.claim(source), "First action claims its reward");
        require(!RaidRatingRewards.claim(source), "Repeated death/search cannot pay twice");
        require(!RaidRatingRewards.claim(source.copy()), "Claim persists across save/load");

        CompoundTag character = new CompoundTag();
        RatingData.change(character, 980);
        RatingData.beginRaid(character);
        RatingData.awardHalfPoints(character, RaidRatingRewards.npcHalfPoints("MASTER"), 1);
        require(RatingProgression.rankFor(RatingData.get(character)) == RatingProgression.Rank.EXPERIENCED,
                "Field kills alone can advance a rank without any contract");
        RatingData.change(character, RaidRatingRewards.AIRDROP + RaidRatingRewards.ASSISTANCE);
        require(RatingData.get(character) - RatingData.raidStart(character) == 90,
                "Raid summary includes kills and encounters from the raid start");
        CompoundTag respawn = new CompoundTag();
        RatingData.copy(character, respawn);
        require(RatingData.raidStart(respawn) == 980 && RatingData.get(respawn) == 1070,
                "Death clone preserves earned rating and starting rating without a death penalty");
        RatingData.endRaid(respawn);
        require(!RatingData.hasRaid(respawn), "Ended raid cannot grant field rewards");
        RatingData.beginRaid(respawn);
        require(RatingData.raidStart(respawn) == 1070, "Next raid uses a fresh starting rating");
        RatingData.change(respawn, 10000);
        RatingData.change(respawn, RaidRatingRewards.AIRDROP);
        require(RatingData.get(respawn) == RatingProgression.MAX_RATING, "Field rewards respect rating cap");

        CompoundTag half = new CompoundTag();
        require(RatingData.awardHalfPoints(half, RaidRatingRewards.npcHalfPoints("NOVICE"), 1) == 2,
                "First novice kill is worth two and a half");
        CompoundTag roundTrip = half.copy();
        require(RatingData.awardHalfPoints(roundTrip, RaidRatingRewards.npcHalfPoints("NOVICE"), 1) == 5,
                "Saved halves combine without rounding each kill");
        RatingData.change(roundTrip, 2_994);
        require(RatingData.awardHalfPoints(roundTrip, 80, 1) == 3_000, "T1 field payout is clipped");
        require(RatingData.awardHalfPoints(roundTrip, 80, 1) == 3_000, "T1 field payout cannot exceed the cap");
        require(RatingData.awardHalfPoints(roundTrip, 80, 2) == 3_040, "T2 field payout exceeds the T1 cap");
        require(RatingData.awardHalfPoints(roundTrip, 80, 1) == 3_040, "T1 field payout does not lower prior rating");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
