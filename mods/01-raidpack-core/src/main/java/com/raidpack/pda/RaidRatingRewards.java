package com.raidpack.pda;

import com.raidpack.extraction.AgropromRaid;
import com.raidpack.world.RaidTier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/** Rating for field actions, independent of accepted contracts. */
public final class RaidRatingRewards {
    public static final int AIRDROP = 20;
    public static final int ASSISTANCE = 15;
    public static final int BOSS = 50;
    private static final String CLAIMED = "project_y_rating_reward_claimed";

    private RaidRatingRewards() {}

    public static int npcHalfPoints(String rank) {
        if (rank == null) return 5;
        return switch (rank) {
            case "NOVICE" -> 5;
            case "SKILLED" -> 8;
            case "VETERAN" -> 12;
            case "MASTER" -> 20;
            default -> 5;
        };
    }

    public static int mutant(String kind) {
        if (kind == null) return 0;
        return switch (kind) {
            case "tushkan" -> 1;
            case "cat", "flesh" -> 2;
            case "dog" -> 3;
            case "boar" -> 5;
            case "pseudodog" -> 6;
            case "snork" -> 8;
            case "krovosos" -> 15;
            case "chimera" -> 25;
            case "pseudogigant" -> 35;
            default -> 0;
        };
    }

    public static boolean eligible(ServerPlayer player) {
        return player != null && player.isAlive() && !player.isCreative() && !player.isSpectator()
                && RatingData.hasRaid(player.getPersistentData());
    }

    /** Persist on the source entity before granting: reopening/repeated events cannot pay twice. */
    public static boolean claim(CompoundTag source) {
        if (source.getBoolean(CLAIMED)) return false;
        source.putBoolean(CLAIMED, true);
        return true;
    }

    /** Field points update the PDA silently; the raid summary reports the total. */
    public static void award(ServerPlayer player, int points) {
        awardHalfPoints(player, points * 2L);
    }

    public static void awardHalfPoints(ServerPlayer player, long points) {
        if (!eligible(player) || points <= 0) return;
        int before = ProjectYRating.get(player);
        int tier = RaidTier.ratingTier(AgropromRaid.location(player).id());
        if (ProjectYRating.awardField(player, points, tier) <= before) return;
        ProjectYRating.sync(player);
    }
}
