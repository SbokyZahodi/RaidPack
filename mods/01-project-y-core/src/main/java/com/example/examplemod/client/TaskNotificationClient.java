package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Client-only stack for short field notifications sent by the authoritative
 * server. The stack is intentionally transient: notifications are feedback
 * for a live event, not persistent quest state.
 *
 * <p>Every shown notification is also appended to a session-long history
 * journal ({@link #history()}) which the PDA "History" tab renders as a
 * read-only log. The journal lives until the player leaves the world.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class TaskNotificationClient {
    public static final int DISPLAY_TICKS = 110;
    public static final int FADE_TICKS = 12;

    private static final int MAX_NOTIFICATIONS = 4;
    /** Newest entries sit at the end of the log; the cap trims the oldest. */
    private static final int MAX_HISTORY = 50;
    private static final List<ActiveNotification> NOTIFICATIONS = new ArrayList<>();
    private static final List<HistoryEntry> HISTORY = new ArrayList<>();
    private static int unreadCount;

    private TaskNotificationClient() {
    }

    /** Called by the client packet handler after a successful task completion. */
    public static void showTaskCompleted(String titleKey, int reputationDelta, int moneyDelta,
                                         List<com.example.examplemod.network.SyncPdaReputationPacket.ItemView> items) {
        if (titleKey == null || titleKey.isBlank()) {
            return;
        }

        net.minecraft.network.chat.MutableComponent reward = Component.translatable(
                "pda.examplemod.notification.task_reward", reputationDelta, moneyDelta);
        if (items != null && !items.isEmpty()) {
            reward.append(Component.literal(" // "));
            boolean first = true;
            for (com.example.examplemod.network.SyncPdaReputationPacket.ItemView item : items) {
                if (!first) {
                    reward.append(Component.literal(", "));
                }
                first = false;
                reward.append(com.example.examplemod.pda.QuestRewardTable.displayName(
                        item.catalogId()));
                if (item.count() > 1) {
                    reward.append(Component.literal(" ×" + item.count()));
                }
            }
        }
        enqueue(new Notification(
                Kind.TASK,
                Component.translatable("pda.examplemod.notification.task_completed"),
                Component.translatable(titleKey),
                reward));
    }

    /** Called by the client packet handler after a successful task completion. */
    public static void showTaskCompleted(String titleKey, int reputationDelta, int moneyDelta) {
        showTaskCompleted(titleKey, reputationDelta, moneyDelta, List.of());
    }

    /** Called by the client packet handler for an operator-triggered message. */
    public static void showText(String text) {
        if (text == null || text.isBlank()) {
            return;
        }

        enqueue(new Notification(
                Kind.MESSAGE,
                Component.translatable("pda.examplemod.notification.message"),
                Component.literal(text.trim()),
                Component.empty()));
    }

    private static void enqueue(Notification notification) {
        if (NOTIFICATIONS.size() >= MAX_NOTIFICATIONS) {
            // Keep the newest feedback visible when a burst is larger than the
            // available stack instead of allowing an unbounded HUD overlay.
            NOTIFICATIONS.remove(0);
        }
        NOTIFICATIONS.add(new ActiveNotification(notification, DISPLAY_TICKS));
        HISTORY.add(new HistoryEntry(notification, System.currentTimeMillis()));
        if (HISTORY.size() > MAX_HISTORY) {
            HISTORY.remove(0);
        }
        unreadCount++;
        playNotificationSound(notification);
    }

    /** A quiet UI cue keeps the notification noticeable without competing with the field audio. */
    private static void playNotificationSound(Notification notification) {
        Minecraft minecraft = Minecraft.getInstance();
        float pitch = notification.kind() == Kind.TASK ? 0.98F : 1.08F;
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(
                ExampleMod.NOTIFICATION_PING.get(), pitch, 0.42F));
    }

    /** Returns the current stack from oldest (top) to newest (bottom). */
    public static List<DisplayedNotification> notifications() {
        List<DisplayedNotification> result = new ArrayList<>(NOTIFICATIONS.size());
        for (ActiveNotification entry : NOTIFICATIONS) {
            result.add(new DisplayedNotification(entry.notification(), entry.remainingTicks()));
        }
        return List.copyOf(result);
    }

    /** Newest-first snapshot of the session notification log for the PDA. */
    public static List<HistoryEntry> history() {
        List<HistoryEntry> result = new ArrayList<>(HISTORY.size());
        for (int index = HISTORY.size() - 1; index >= 0; index--) {
            result.add(HISTORY.get(index));
        }
        return List.copyOf(result);
    }

    /** Number of journal entries that appeared after the last PDA history view. */
    public static int unreadCount() {
        return unreadCount;
    }

    /** Clears the unread badge once the PDA history tab has been viewed. */
    public static void markHistoryRead() {
        unreadCount = 0;
    }

    /** Wipes the session notification journal (PDA "clear" button). */
    public static void clearHistory() {
        HISTORY.clear();
        unreadCount = 0;
    }

    public static void clear() {
        NOTIFICATIONS.clear();
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || NOTIFICATIONS.isEmpty()) {
            return;
        }

        Iterator<ActiveNotification> iterator = NOTIFICATIONS.iterator();
        while (iterator.hasNext()) {
            ActiveNotification entry = iterator.next();
            entry.tick();
            if (entry.remainingTicks() <= 0) {
                iterator.remove();
            }
        }
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        clear();
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
        clearHistory();
    }

    /** Category of a notification; drives the accent color on HUD and PDA. */
    public enum Kind {
        TASK,
        MESSAGE
    }

    public record Notification(Kind kind, Component completedLabel, Component title,
                               Component rewardLabel) {
        public boolean hasReward() {
            return rewardLabel != null && !rewardLabel.getString().isBlank();
        }
    }

    public record DisplayedNotification(Notification notification, int remainingTicks) {
    }

    /** One immutable log row: what was shown and when (wall clock). */
    public record HistoryEntry(Notification notification, long createdAtMillis) {
    }

    private static final class ActiveNotification {
        private final Notification notification;
        private int remainingTicks;

        private ActiveNotification(Notification notification, int remainingTicks) {
            this.notification = notification;
            this.remainingTicks = remainingTicks;
        }

        private Notification notification() {
            return notification;
        }

        private int remainingTicks() {
            return remainingTicks;
        }

        private void tick() {
            remainingTicks--;
        }
    }
}
