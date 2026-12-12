package com.raidpack.trade;

import com.raidpack.ExampleMod;
import com.raidpack.pda.ProjectYPdaCatalog;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;
import java.util.function.BiConsumer;

/**
 * Shared trader contract between the AI-owned entity and the server-side
 * purchase validation. The entity class itself lives in the AI module; this
 * helper only relies on the core-registered entity type and the persistent
 * trader id so the network layer never depends on AI classes.
 *
 * <p>Base NPCs are channel representatives now, not individual people: the
 * only one who trades is the representative of the trade association. The old
 * named trader ids survive as aliases so world NPCs and saves keep resolving
 * to their channel.</p>
 */
public final class TraderTrade {
    /**
     * Persistent-data key holding the trader id: a current faction channel id
     * or one of the old named ids.
     */
    public static final String KEY_TRADER_ID = "project_y_trader_id";
    /**
     * The only base contact who trades: the representative of the trade
     * association channel. Every other trader is a leftover quest-giver.
     */
    public static final String MERCHANT_TRADER_ID = ProjectYPdaCatalog.MERCHANT_FACTION_ID;
    /**
     * Legacy id of the same merchant. Older saves and world NPCs still store
     * it, so it has to keep validating as the merchant.
     */
    public static final String LEGACY_MERCHANT_TRADER_ID = "centa";
    /** Name shown for a trader id that matches neither a channel nor a legacy id. */
    public static final String UNKNOWN_TRADER_NAME = "g5.trade.unknown_trader";
    /** A buyer must stand within this distance of the trader to purchase. */
    public static final double INTERACT_RANGE = 5.0D;

    private static final String DEFAULT_SUIT_ID = "seva";
    private static volatile BiConsumer<ServerPlayer, Entity> traderDealListener;
    private static volatile BiConsumer<ServerPlayer, Vec3> fenceDealListener;
    private static volatile BiConsumer<ServerPlayer, Vec3> fenceCloseListener;

    private TraderTrade() {
    }

    /** Registers AI-module reaction hooks for trade completion and menu close. */
    public static void installReactionHooks(BiConsumer<ServerPlayer, Entity> onTraderDeal,
                                            BiConsumer<ServerPlayer, Vec3> onFenceDeal,
                                            BiConsumer<ServerPlayer, Vec3> onFenceClose) {
        traderDealListener = onTraderDeal;
        fenceDealListener = onFenceDeal;
        fenceCloseListener = onFenceClose;
    }

    public static void notifyTraderDeal(ServerPlayer player, Entity trader) {
        BiConsumer<ServerPlayer, Entity> listener = traderDealListener;
        if (listener != null && player != null && trader != null) {
            listener.accept(player, trader);
        }
    }

    public static void notifyFenceDeal(ServerPlayer player, Vec3 fencePosition) {
        BiConsumer<ServerPlayer, Vec3> listener = fenceDealListener;
        if (listener != null && player != null && fencePosition != null) {
            listener.accept(player, fencePosition);
        }
    }

    public static void notifyFenceClose(ServerPlayer player, Vec3 fencePosition) {
        BiConsumer<ServerPlayer, Vec3> listener = fenceCloseListener;
        if (listener != null && player != null && fencePosition != null) {
            listener.accept(player, fencePosition);
        }
    }

    /**
     * True for the merchant channel and for every legacy alias that resolves
     * to it (notably {@code centa} from earlier saves).
     */
    public static boolean isMerchantTrader(String traderId) {
        return ProjectYPdaCatalog.isMerchantFaction(
                ProjectYPdaCatalog.factionIndexForTrader(traderId));
    }

    /**
     * Player-facing name of a trader: the faction channel name it belongs to.
     * Current channel ids and legacy named ids both resolve; unknown ids fall
     * back to a plain trader name.
     */
    public static Component displayName(String traderId) {
        if (FieldTrade.isFieldTrader(traderId)) return Component.translatable(
                traderId.startsWith(FieldTrade.ROAMER) ? "trader.raidpack.field_roamer"
                        : traderId.startsWith(FieldTrade.RUNNER) ? "trader.raidpack.field_runner" : "trader.raidpack.field_lucky");
        int factionIndex = ProjectYPdaCatalog.factionIndexForTrader(traderId);
        if (factionIndex < 0) {
            return Component.translatable(UNKNOWN_TRADER_NAME);
        }
        return Component.translatable(ProjectYPdaCatalog.factionNameKey(
                ProjectYPdaCatalog.factionId(factionIndex)));
    }

    /**
     * Server-safe plain-text name for chat/HUD strings that are resolved on
     * the server before reaching the client (the dedicated server has no mod
     * language file, so a translatable component would print its key there).
     * Client-side rendering must use {@link #displayName(String)} instead.
     */
    public static String displayNameText(String traderId) {
        int factionIndex = ProjectYPdaCatalog.factionIndexForTrader(traderId);
        if (factionIndex < 0) {
            return Component.translatable(UNKNOWN_TRADER_NAME).getString();
        }
        return switch (ProjectYPdaCatalog.factionId(factionIndex)) {
            case "stalker_channel" -> Component.translatable("g5.trade.stalker_channel").getString();
            case "scientists" -> Component.translatable("g5.trade.scientists").getString();
            case "mercnet" -> "MercNET";
            case "trade_association" -> Component.translatable("g5.trade.association").getString();
            default -> Component.translatable(UNKNOWN_TRADER_NAME).getString();
        };
    }

    /**
     * Player-facing role line: the merchant role for the trade representative
     * and the channel role for a leftover trader.
     */
    public static Component roleName(String traderId) {
        if (FieldTrade.isFieldTrader(traderId)) return Component.translatable(
                traderId.startsWith(FieldTrade.ROAMER) ? "trader.raidpack.field_roamer_role"
                        : traderId.startsWith(FieldTrade.RUNNER) ? "trader.raidpack.field_runner_role" : "trader.raidpack.field_lucky_role");
        int factionIndex = ProjectYPdaCatalog.factionIndexForTrader(traderId);
        if (factionIndex < 0) {
            return Component.empty();
        }
        if (ProjectYPdaCatalog.isMerchantFaction(factionIndex)) {
            return Component.translatable("trader.raidpack.merchant_role");
        }
        return Component.translatable(ProjectYPdaCatalog.FACTIONS.get(factionIndex).roleKey());
    }

    /** Finds a living trader with the given id near the player. */
    public static Optional<Entity> findNearby(ServerPlayer player, String traderId) {
        if (player == null || traderId == null || traderId.isBlank()) {
            return Optional.empty();
        }
        AABB box = player.getBoundingBox().inflate(INTERACT_RANGE);
        for (Entity candidate : player.serverLevel().getEntities(
                ExampleMod.TRADER.get(), box, Entity::isAlive)) {
            if (traderId.equals(candidate.getPersistentData().getString(KEY_TRADER_ID))) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    /**
     * OFT Legacy suit id worn as the trader's body. The renderer draws the
     * full-body suit model directly, so no Steve skin and no armor-layer
     * equipment are involved on either side.
     *
     * <p>Current channel ids and legacy named ids both resolve: old world NPCs
     * keep the exact body they were authored with, while the merchant
     * representative always wears the {@code seva} suit.</p>
     */
    public static String suitIdForTrader(String traderId) {
        if (traderId == null) {
            return DEFAULT_SUIT_ID;
        }
        if (traderId.startsWith(FieldTrade.LUCKY) || traderId.startsWith(FieldTrade.RUNNER)) return "zarya";
        if (traderId.startsWith(FieldTrade.ROAMER)) return "seva";
        if (traderId.startsWith("hub:")) {
            var station = com.raidpack.hub.FactionHubs.station(traderId.substring(4));
            return station == null ? DEFAULT_SUIT_ID : station.suit();
        }
        return switch (traderId) {
            // Legacy named bodies keep their original suits.
            case "grinch" -> "berill";
            case "umnik" -> "zarya";
            case "skif" -> "gorka";
            case "voron" -> "albatros_scout";
            // Current channel ids: only the trade representative is part of
            // the base after consolidation; the rest are fallbacks for leftover
            // bodies that the cleanup command discards.
            case "stalker_channel" -> "gorka";
            case "scientists" -> "zarya";
            case "hideout_scientist" -> "seva";
            case "mercnet" -> "albatros_scout";
            // "centa", "trade_association" and unknown ids all wear the
            // merchant suit.
            default -> DEFAULT_SUIT_ID;
        };
    }
}
