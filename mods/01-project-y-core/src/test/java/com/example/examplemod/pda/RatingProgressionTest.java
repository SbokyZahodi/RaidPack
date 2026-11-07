package com.example.examplemod.pda;

import net.minecraft.nbt.CompoundTag;

/** Offline rank, persistence and migration checks; no player or world is started. */
public final class RatingProgressionTest {
    public static void main(String[] args) {
        var ranks = RatingProgression.Rank.values();
        int[] starts = {0, 1_000, 2_000, 4_000, 6_000};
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
        require(RatingProgression.changed(RatingProgression.DEATH_PENALTY + 100 - 1,
                -RatingProgression.DEATH_PENALTY
                        - RatingProgression.failedQuestsPenalty(50, 50, 50, 50)) == 0,
                "Combined death and raid penalty floors at zero");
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
        require(RatingData.get(old) == 2_300, "Import points once from all contacts");
        require(RatingData.get(old) == 2_300, "Login does not import points again");
        require(old.getCompound("project_y_pda_reputation").equals(contacts), "Old data is preserved");
        RatingData.change(old, -2_300);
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
        fieldRewards();
        System.out.println("Player rating: rank boundaries, limits, migration and persistence passed (no game started).");
    }

    private static void fieldRewards() {
        int previous = 0;
        for (String rank : new String[]{"NOVICE", "SKILLED", "VETERAN", "MASTER"}) {
            int reward = RaidRatingRewards.npc(rank);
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
        RatingData.change(character, RaidRatingRewards.npc("MASTER"));
        require(RatingProgression.rankFor(RatingData.get(character)) == RatingProgression.Rank.EXPERIENCED,
                "Field kills alone can advance a rank without any contract");
        RatingData.change(character, RaidRatingRewards.AIRDROP + RaidRatingRewards.ASSISTANCE);
        require(RatingData.get(character) - RatingData.raidStart(character) == 90,
                "Raid summary includes kills and encounters from the raid start");
        CompoundTag respawn = new CompoundTag();
        RatingData.change(character, -RatingProgression.DEATH_PENALTY);
        RatingData.copy(character, respawn);
        require(RatingData.raidStart(respawn) == 980 && RatingData.get(respawn) == 1065,
                "Death clone preserves earned rating, starting rating and death penalty");
        RatingData.endRaid(respawn);
        require(!RatingData.hasRaid(respawn), "Ended raid cannot grant field rewards");
        RatingData.beginRaid(respawn);
        require(RatingData.raidStart(respawn) == 1065, "Next raid uses a fresh starting rating");
        RatingData.change(respawn, 10000);
        RatingData.change(respawn, RaidRatingRewards.AIRDROP);
        require(RatingData.get(respawn) == RatingProgression.MAX_RATING, "Field rewards respect rating cap");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
