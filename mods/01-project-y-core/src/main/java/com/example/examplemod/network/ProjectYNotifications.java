package com.example.examplemod.network;

import net.minecraft.server.level.ServerPlayer;

/**
 * Server-side entry point for the core field-notification stack.
 *
 * <p>Gameplay code must use this helper instead of
 * {@code player.sendSystemMessage(...)} so raid, quest and editor feedback
 * is rendered as a transient HUD card (see {@code TaskNotificationClient} /
 * {@code StalkerHud}) rather than a chat line. Command responses
 * ({@code sendSuccess} / {@code sendFailure}) intentionally stay in chat:
 * they answer a Brigadier command instead of signalling a live world
 * event.</p>
 */
public final class ProjectYNotifications {
    private static final int MAX_TEXT_LENGTH = 256;

    private ProjectYNotifications() {
    }

    /** Sends one transient HUD notification to a single player. */
    public static void notify(ServerPlayer player, String text) {
        if (player == null || text == null || text.isBlank()) {
            return;
        }
        String trimmed = text.trim();
        if (trimmed.length() > MAX_TEXT_LENGTH) {
            trimmed = trimmed.substring(0, MAX_TEXT_LENGTH);
        }
        ModNetworking.sendToPlayer(player, new ShowNotificationPacket(trimmed));
    }

    /** Sends one transient HUD notification to every player on the list. */
    public static void notifyAll(Iterable<ServerPlayer> players, String text) {
        if (players == null || text == null || text.isBlank()) {
            return;
        }
        for (ServerPlayer player : players) {
            notify(player, text);
        }
    }
}
