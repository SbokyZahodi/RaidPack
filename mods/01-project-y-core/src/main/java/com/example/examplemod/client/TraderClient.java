package com.example.examplemod.client;

import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.common.Mod;

/**
 * Client-side holder for the open trader session. The server owns balance
 * and reputation; this class only mirrors the latest snapshot so the trade
 * screen can render tabs, prices and locks without a second gameplay model.
 */
public final class TraderClient {
    private static String traderId = "";
    private static int traderIndex = -1;
    private static int reputation;
    private static int roubles;

    private TraderClient() {
    }

    /** Opens the trader screen from the authoritative server snapshot. */
    public static void open(String nextTraderId, int nextTraderIndex,
                            int nextReputation, int nextRoubles) {
        traderId = nextTraderId == null ? "" : nextTraderId;
        traderIndex = nextTraderIndex;
        reputation = nextReputation;
        roubles = nextRoubles;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null) {
            if (minecraft.screen instanceof ProjectYTraderScreen screen
                    && screen.traderId().equals(traderId)) {
                screen.onSync(reputation, roubles);
            } else {
                minecraft.setScreen(new ProjectYTraderScreen(
                        traderId, traderIndex, reputation, roubles));
            }
        }
    }

    /** Applies a balance/reputation refresh to the open screen, if it matches. */
    public static void acceptSync(String syncedTraderId, int syncedReputation, int syncedRoubles) {
        if (syncedTraderId == null || !syncedTraderId.equals(traderId)) {
            return;
        }
        reputation = syncedReputation;
        roubles = syncedRoubles;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof ProjectYTraderScreen screen
                && screen.traderId().equals(traderId)) {
            screen.onSync(reputation, roubles);
        }
    }

    public static String traderId() {
        return traderId;
    }
}
