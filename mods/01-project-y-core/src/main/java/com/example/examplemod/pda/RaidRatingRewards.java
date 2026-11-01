package com.example.examplemod.pda;

import com.example.examplemod.network.ProjectYNotifications;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/** Rating for field actions, independent of accepted contracts. */
public final class RaidRatingRewards {
    public static final int AIRDROP = 40;
    public static final int ASSISTANCE = 30;
    private static final String CLAIMED = "project_y_rating_reward_claimed";

    private RaidRatingRewards() {}

    public static int npc(String rank) {
        return switch (rank) {
            case "NOVICE" -> 5;
            case "SKILLED" -> 8;
            case "VETERAN" -> 12;
            case "MASTER" -> 20;
            default -> 5;
        };
    }

    public static int mutant(String kind) {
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

    public static void award(ServerPlayer player, int points, String reason) {
        if (!eligible(player) || points <= 0) return;
        int before = ProjectYRating.get(player);
        int gained = ProjectYRating.change(player, points) - before;
        if (gained <= 0) return;
        ProjectYNotifications.notify(player, reason + ": +" + gained + " рейтинга.");
        ProjectYRating.sync(player);
    }
}
