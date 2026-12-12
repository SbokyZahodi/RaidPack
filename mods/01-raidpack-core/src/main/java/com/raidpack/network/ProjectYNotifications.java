package com.raidpack.network;

import com.raidpack.pda.RatingProgression;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * Server-side entry point for the core field-notification stack.
 *
 * <p>Gameplay code uses this helper instead of
 * {@code player.sendSystemMessage(...)} so asynchronous raid, quest and world
 * events are rendered as a transient HUD card (see {@code TaskNotificationClient} /
 * {@code StalkerHud}) rather than a chat line. Command responses
 * ({@code sendSuccess} / {@code sendFailure}) and editor tool feedback stay in
 * chat or the editor's status: they answer an open screen instead of signalling
 * a live world event.</p>
 *
 * <p>Before adding a call, check
 * {@code _dev/docs/architecture/notification-guidelines.md}: a HUD card is
 * reserved for an asynchronous event with a consequence, not for confirming
 * a visible action or answering an open screen.</p>
 */
public final class ProjectYNotifications {
    private static final int MAX_TEXT_LENGTH = 4096;

    private ProjectYNotifications() {
    }

    /** Sends one transient HUD notification to a single player. */
    public static void notify(ServerPlayer player, String text) {
        event(player, ShowNotificationPacket.Kind.MESSAGE,
                text == null ? null : Component.literal(text));
    }

    public static void notify(ServerPlayer player, Component text) {
        event(player, ShowNotificationPacket.Kind.MESSAGE, text);
    }

    public static void event(ServerPlayer player, ShowNotificationPacket.Kind kind, String text) {
        event(player, kind, text, ItemStack.EMPTY);
    }

    public static void event(ServerPlayer player, ShowNotificationPacket.Kind kind, String text, ItemStack item) {
        event(player, kind, text == null ? null : Component.literal(text), item);
    }

    public static void event(ServerPlayer player, ShowNotificationPacket.Kind kind, Component text, ItemStack item) {
        if (player == null || text == null || text.getString().isBlank()) {
            return;
        }
        ModNetworking.sendToPlayer(player, new ShowNotificationPacket(kind, bounded(text),
                Component.empty(), item == null ? ItemStack.EMPTY : item.copy(), 0));
    }

    public static void event(ServerPlayer player, ShowNotificationPacket.Kind kind, Component text) {
        event(player, kind, text, ItemStack.EMPTY);
    }

    /** A named sender is supplied by the actual NPC or radio system. */
    public static void radio(ServerPlayer player, String sender, String text) {
        radio(player,
                sender == null ? null : Component.literal(sender),
                text == null ? null : Component.literal(text));
    }

    public static void radio(ServerPlayer player, Component sender, Component text) {
        if (player == null || sender == null || sender.getString().isBlank()
                || text == null || text.getString().isBlank()) return;
        ModNetworking.sendToPlayer(player, new ShowNotificationPacket(ShowNotificationPacket.Kind.RADIO,
                bounded(text), bounded(sender), ItemStack.EMPTY, 0));
    }

    private static Component bounded(Component text) {
        if (text.getString().length() <= MAX_TEXT_LENGTH) return text;
        return Component.literal(text.getString().substring(0, MAX_TEXT_LENGTH));
    }

    /** Sends one transient HUD notification to every player on the list. */
    public static void notifyAll(Iterable<ServerPlayer> players, String text) {
        notifyAll(players, text == null ? null : Component.literal(text));
    }

    public static void notifyAll(Iterable<ServerPlayer> players, Component text) {
        if (players == null || text == null || text.getString().isBlank()) {
            return;
        }
        for (ServerPlayer player : players) {
            notify(player, text);
        }
    }

    /** Typed event keeps the cash card independent of server message wording. */
    public static void cashConverted(ServerPlayer player, int amount) {
        if (player != null && amount > 0) {
            ModNetworking.sendToPlayer(player, new ShowCashConvertedPacket(amount));
        }
    }

    /** Server-confirmed rank crossing; the client localizes the rank name. */
    public static void rankChanged(ServerPlayer player, RatingProgression.Rank rank,
                                   int rating, boolean promoted) {
        if (player != null && rank != null) {
            ModNetworking.sendToPlayer(player, new ShowRankChangedPacket(rank, rating, promoted));
        }
    }

    /** Call only for the portion actually inserted into the player's inventory. */
    public static void itemReceived(ServerPlayer player, ItemStack received, Component detail) {
        if (player != null && received != null && !received.isEmpty()) {
            ModNetworking.sendToPlayer(player, new ShowReceivedItemPacket(received.copy(),
                    detail == null ? Component.empty() : detail.copy()));
        }
    }
}
