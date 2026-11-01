package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.pda.RaidSummary;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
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
    public static final int DISPLAY_TICKS = 140;
    public static final int FADE_TICKS = 10;

    private static final int MAX_NOTIFICATIONS = 4;
    /** Newest entries sit at the end of the log; the cap trims the oldest. */
    private static final int MAX_HISTORY = 50;
    private static final List<ActiveNotification> NOTIFICATIONS = new ArrayList<>();
    private static final List<HistoryEntry> HISTORY = new ArrayList<>();
    private static int unreadCount;
    private static long nextSoundAtMillis;
    private static RaidSummary pendingSummary;

    private TaskNotificationClient() {
    }

    /** Called by the client packet handler after a successful task completion. */
    public static void showTaskCompleted(String titleKey, int ratingDelta, int moneyDelta,
                                         List<com.example.examplemod.network.SyncPdaRatingPacket.ItemView> items) {
        if (titleKey == null || titleKey.isBlank()) {
            return;
        }

        Component rating = Component.translatable("pda.examplemod.notification.rating_token",
                NotificationPresentation.signedNumber(ratingDelta));
        Component money = Component.translatable("pda.examplemod.notification.money_token",
                NotificationPresentation.signedNumber(moneyDelta));
        net.minecraft.network.chat.MutableComponent itemNames = Component.empty();
        if (items != null && !items.isEmpty()) {
            boolean first = true;
            for (com.example.examplemod.network.SyncPdaRatingPacket.ItemView item : items) {
                if (!first) {
                    itemNames.append(Component.literal(" • "));
                }
                first = false;
                itemNames.append(com.example.examplemod.pda.QuestRewardTable.displayName(
                        item.catalogId()));
                if (item.count() > 1) {
                    itemNames.append(Component.literal(" ×" + item.count()));
                }
            }
        }
        // Keep the full reward summary in the PDA journal, and structured values on the HUD.
        net.minecraft.network.chat.MutableComponent reward = rating.copy()
                .append(" // ").append(money);
        if (!itemNames.getString().isBlank()) {
            reward.append(" // ").append(itemNames);
        }
        enqueue(new Notification(
                Kind.TASK,
                Component.translatable("pda.examplemod.notification.task_completed"),
                Component.translatable(titleKey),
                reward, new TaskRewards(ratingDelta, moneyDelta, itemNames)));
    }

    /** Called by the client packet handler after a successful task completion. */
    public static void showTaskCompleted(String titleKey, int ratingDelta, int moneyDelta) {
        showTaskCompleted(titleKey, ratingDelta, moneyDelta, List.of());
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

    public static void showEvent(String type, String text, String sender, ItemStack item, int amount) {
        Kind kind;
        try {
            kind = Kind.valueOf(type);
        } catch (IllegalArgumentException ex) {
            kind = Kind.MESSAGE;
        }
        if (kind == Kind.PURCHASE) {
            if (item == null || item.isEmpty()) return;
            ItemStack snapshot = item.copy();
            Component title = Component.translatable("pda.examplemod.notification.purchase", snapshot.getHoverName());
            Component price = Component.translatable("pda.examplemod.notification.money_token",
                    NotificationPresentation.signedNumber(-(long) amount));
            enqueue(new Notification(kind, Component.translatable("pda.examplemod.notification.purchase_label"),
                    title, price, null, null, new ReceivedItem(snapshot, Component.empty())));
            return;
        }
        if (text == null || text.isBlank()) return;
        if (kind == Kind.STASH && item != null && !item.isEmpty()) {
            enqueue(new Notification(kind, Component.translatable("pda.examplemod.notification.message"),
                    Component.literal(text.trim()), Component.empty(), null, null,
                    new ReceivedItem(item.copy(), Component.empty())));
        } else if (kind == Kind.RADIO && sender != null && !sender.isBlank()) {
            enqueue(new Notification(kind, Component.translatable("pda.examplemod.notification.message"),
                    Component.literal(sender.trim()), Component.literal(text.trim())));
        } else {
            enqueue(new Notification(kind, Component.translatable("pda.examplemod.notification.message"),
                    Component.literal(text.trim()), Component.empty()));
        }
    }

    /** Amount is supplied by the server after cash has actually been credited. */
    public static void showCashConverted(int amount) {
        if (amount <= 0) {
            return;
        }
        enqueue(new Notification(Kind.CASH,
                Component.translatable("pda.examplemod.notification.cash_converted"),
                Component.translatable("pda.examplemod.notification.money_token",
                        NotificationPresentation.signedNumber(amount)), Component.empty()));
    }

    public static void showReceivedItem(ItemStack stack, Component detail) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        ItemStack snapshot = stack.copy();
        Component quantity = Component.literal("+" + snapshot.getCount());
        Component context = detail == null ? Component.empty() : detail.copy();
        Component journal = context.getString().isBlank() ? quantity
                : quantity.copy().append(" • ").append(context);
        enqueue(new Notification(Kind.ITEM,
                Component.translatable("pda.examplemod.notification.item_received"),
                snapshot.getHoverName().copy(), journal, null, null,
                new ReceivedItem(snapshot, context)));
    }

    public static void showSaleCompleted(int amount) {
        if (amount <= 0) {
            return;
        }
        String formatted = String.format(java.util.Locale.ROOT, "%,d", amount).replace(',', ' ');
        enqueue(new Notification(Kind.SALE,
                Component.translatable("pda.examplemod.notification.sale_completed"),
                Component.translatable("pda.examplemod.notification.sale_amount", formatted),
                Component.empty()));
    }

    /** Records one report and opens it after loading/death/deploy screens have finished. */
    public static void showRaidSummary(RaidSummary summary) {
        clear();
        Notification notification = new Notification(Kind.RAID,
                Component.translatable("raid.examplemod.summary.title"),
                Component.translatable("raid.examplemod.summary.outcome." + summary.outcome().name().toLowerCase(java.util.Locale.ROOT)),
                Component.translatable("raid.examplemod.summary.journal", summary.tasks().size(),
                        NotificationPresentation.signedNumber(summary.totalMoney()),
                        NotificationPresentation.signedNumber(summary.totalRating())), null, summary);
        recordHistory(notification);
        playNotificationSound(notification);
        pendingSummary = summary;
    }

    private static void enqueue(Notification notification) {
        if (NOTIFICATIONS.size() >= MAX_NOTIFICATIONS) {
            // Keep the newest feedback visible when a burst is larger than the
            // available stack instead of allowing an unbounded HUD overlay.
            NOTIFICATIONS.remove(0);
        }
        NOTIFICATIONS.add(new ActiveNotification(notification, DISPLAY_TICKS));
        recordHistory(notification);
        playNotificationSound(notification);
    }

    private static void recordHistory(Notification notification) {
        HISTORY.add(new HistoryEntry(notification, System.currentTimeMillis()));
        if (HISTORY.size() > MAX_HISTORY) {
            HISTORY.remove(0);
        }
        unreadCount++;
    }

    /** A quiet UI cue keeps the notification noticeable without competing with the field audio. */
    private static void playNotificationSound(Notification notification) {
        long now = net.minecraft.Util.getMillis();
        if (now < nextSoundAtMillis) {
            return;
        }
        nextSoundAtMillis = now + 500L;
        Minecraft minecraft = Minecraft.getInstance();
        var sound = notification.kind() == Kind.ITEM ? ExampleMod.NOTIFICATION_ITEM
                : notification.kind() == Kind.TASK || (notification.raidSummary() != null
                && notification.raidSummary().outcome() == RaidSummary.Outcome.EXTRACTED)
                ? ExampleMod.NOTIFICATION_COMPLETE : ExampleMod.NOTIFICATION_PING;
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(
                sound.get(), 1.0F, notification.kind() == Kind.ITEM ? 0.28F : 0.34F));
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
        nextSoundAtMillis = 0L;
        pendingSummary = null;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (pendingSummary != null) {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.level != null && minecraft.player != null && minecraft.player.isAlive()
                    && !RaidTransitionClient.isTransitionActive()
                    && (minecraft.screen == null || minecraft.screen instanceof ProjectYPdaScreen
                    || minecraft.screen instanceof RaidSummaryScreen)) {
                RaidSummary summary = pendingSummary;
                pendingSummary = null;
                minecraft.setScreen(new RaidSummaryScreen(summary, null));
            }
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
        MESSAGE,
        RADIO,
        CHECKPOINT,
        STASH,
        MAP,
        DELIVERY,
        WARNING,
        BACKPACK,
        PURCHASE,
        CASH,
        SALE,
        ITEM,
        RAID
    }

    public record Notification(Kind kind, Component completedLabel, Component title,
                               Component rewardLabel, TaskRewards taskRewards, RaidSummary raidSummary,
                               ReceivedItem receivedItem) {
        public Notification(Kind kind, Component completedLabel, Component title,
                             Component rewardLabel, TaskRewards taskRewards, RaidSummary raidSummary) {
            this(kind, completedLabel, title, rewardLabel, taskRewards, raidSummary, null);
        }
        public Notification(Kind kind, Component completedLabel, Component title,
                             Component rewardLabel, TaskRewards taskRewards) {
            this(kind, completedLabel, title, rewardLabel, taskRewards, null);
        }

        public Notification(Kind kind, Component completedLabel, Component title, Component rewardLabel) {
            this(kind, completedLabel, title, rewardLabel, null, null);
        }

        public boolean hasReward() {
            return rewardLabel != null && !rewardLabel.getString().isBlank();
        }
    }

    /**
     * Structured quest payout. Values stay numeric so the HUD can weight them
     * (rating as the amber value, money and items as the muted context line)
     * and skip the parts a particular task did not grant.
     */
    public record TaskRewards(int rating, int money, Component items) {
    }

    public record ReceivedItem(ItemStack stack, Component detail) {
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
