package com.example.examplemod.client;

import net.minecraft.client.Minecraft;

/**
 * Client-side holder for the open trader session. The server owns balance
 * and rating; this class only mirrors the latest snapshot so the trade
 * screen can render tabs, prices and locks without a second gameplay model.
 */
public final class TraderClient {
    private static String traderId = "";
    private static int factionIndex = -1;
    private static int rating;
    private static int roubles;

    private TraderClient() {
    }

    public static void openField(String id, int balance,
                                 java.util.List<com.example.examplemod.trade.FieldTrade.Entry> offers) {
        traderId = id;
        factionIndex = -1;
        rating = 0;
        roubles = balance;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) return;
        if (minecraft.screen instanceof ProjectYTraderScreen screen && screen.traderId().equals(id)) {
            screen.onFieldSync(balance, offers);
        } else {
            minecraft.setScreen(new ProjectYTraderScreen(id, balance, offers));
        }
    }

    /** Opens the trader screen from the authoritative server snapshot. */
    public static void open(String nextTraderId, int nextFactionIndex,
                            int nextRating, int nextRoubles) {
        traderId = nextTraderId == null ? "" : nextTraderId;
        factionIndex = nextFactionIndex;
        rating = nextRating;
        roubles = nextRoubles;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null) {
            if (minecraft.screen instanceof ProjectYTraderScreen screen
                    && screen.traderId().equals(traderId)) {
                screen.onSync(rating, roubles);
            } else {
                minecraft.setScreen(new ProjectYTraderScreen(
                        traderId, factionIndex, rating, roubles));
            }
        }
    }

    /** Applies a balance/rating refresh to the open screen, if it matches. */
    public static void acceptSync(String syncedTraderId, int syncedRating, int syncedRoubles) {
        if (syncedTraderId == null || !syncedTraderId.equals(traderId)) {
            return;
        }
        rating = syncedRating;
        roubles = syncedRoubles;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof ProjectYTraderScreen screen
                && screen.traderId().equals(traderId)) {
            screen.onSync(rating, roubles);
        }
    }

    public static String traderId() {
        return traderId;
    }
}
