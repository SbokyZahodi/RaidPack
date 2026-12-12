package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.pda.RaidSummary;
import com.raidpack.pda.RatingProgression;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/** Client presentation queue and persistent, per-world notification archive for the PDA. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class TaskNotificationClient {
    public static final int DISPLAY_TICKS = 240;
    public static final int FADE_TICKS = 10;

    private static final java.util.Map<String, Long> RECENT = new java.util.LinkedHashMap<>();
    /** Newest entries sit at the end of the log; the cap trims the oldest. */
    private static final int MAX_HISTORY = 500;
    private static final NotificationTimeline<Notification> NOTIFICATIONS = new NotificationTimeline<>();
    private static final List<HistoryEntry> HISTORY = new ArrayList<>();
    private static int unreadCount;
    private static long nextSoundAtMillis;

    private TaskNotificationClient() {
    }

    /** Called by the client packet handler after a successful task completion. */
    public static void showTaskCompleted(String titleKey, int ratingDelta, int moneyDelta,
                                         List<com.raidpack.network.SyncPdaRatingPacket.ItemView> items) {
        if (titleKey == null || titleKey.isBlank()) {
            return;
        }

        Component rating = Component.translatable("pda.raidpack.notification.rating_token",
                NotificationPresentation.signedNumber(ratingDelta));
        Component money = Component.translatable("pda.raidpack.notification.money_token",
                NotificationPresentation.signedNumber(moneyDelta));
        net.minecraft.network.chat.MutableComponent itemNames = Component.empty();
        if (items != null && !items.isEmpty()) {
            boolean first = true;
            for (com.raidpack.network.SyncPdaRatingPacket.ItemView item : items) {
                if (!first) {
                    itemNames.append(Component.literal(" • "));
                }
                first = false;
                itemNames.append(com.raidpack.pda.QuestRewardTable.displayName(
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
                Component.translatable("pda.raidpack.notification.task_completed"),
                Component.translatable(titleKey),
                reward, new TaskRewards(ratingDelta, moneyDelta, itemNames)));
    }

    /** Called by the client packet handler after a successful task completion. */
    public static void showTaskCompleted(String titleKey, int ratingDelta, int moneyDelta) {
        showTaskCompleted(titleKey, ratingDelta, moneyDelta, List.of());
    }

    /** Called by the client packet handler for an operator-triggered message. */
    public static void showText(String text) {
        showText(text == null ? null : Component.literal(text));
    }

    public static void showText(Component text) {
        if (text == null || text.getString().isBlank()) {
            return;
        }

        enqueue(new Notification(
                Kind.MESSAGE,
                Component.translatable("pda.raidpack.notification.message"),
                text,
                Component.empty()));
    }

    public static void showEvent(String type, String text, String sender, ItemStack item, int amount) {
        showEvent(type, text == null ? null : Component.literal(text),
                sender == null ? null : Component.literal(sender), item, amount);
    }

    public static void showEvent(String type, Component text, Component sender, ItemStack item, int amount) {
        Kind kind;
        try {
            kind = Kind.valueOf(type);
        } catch (IllegalArgumentException ex) {
            kind = Kind.MESSAGE;
        }
        if (kind == Kind.PURCHASE) return;
        if (text == null || text.getString().isBlank()) return;
        if (kind == Kind.STASH && item != null && !item.isEmpty()) {
            enqueue(new Notification(kind, Component.translatable("pda.raidpack.notification.message"),
                    text, Component.empty(), null, null,
                    new ReceivedItem(item.copy(), Component.empty())));
        } else if (kind == Kind.RADIO && sender != null && !sender.getString().isBlank()) {
            enqueue(new Notification(kind, Component.translatable("pda.raidpack.notification.message"),
                    sender, text));
        } else {
            enqueue(new Notification(kind, Component.translatable("pda.raidpack.notification.message"),
                    text, Component.empty()));
        }
    }

    /** Amount is supplied by the server after cash has actually been credited. */
    public static void showCashConverted(int amount) {
        if (amount <= 0) {
            return;
        }
        enqueue(new Notification(Kind.CASH,
                Component.translatable("pda.raidpack.notification.cash_converted"),
                Component.translatable("pda.raidpack.notification.money_token",
                        NotificationPresentation.signedNumber(amount)), Component.empty()));
    }

    /** A rank crossing names the new rank and the exact rating. */
    public static void showRankChanged(RatingProgression.Rank rank, int rating, boolean promoted) {
        if (rank == null) {
            return;
        }
        Component label = Component.translatable(promoted
                ? "pda.raidpack.notification.rank_up"
                : "pda.raidpack.notification.rank_down");
        Component rankName = Component.translatable(rank.titleKey());
        Component context = Component.translatable("pda.raidpack.notification.rank_context",
                NotificationPresentation.groupedNumber(rating));
        enqueue(new Notification(promoted ? Kind.RANK_UP : Kind.RANK_DOWN,
                label, rankName, context));
    }

    /** Compact achievement card: icon + "Получено достижение" + title, intentionally without description. */
    public static void showAchievementUnlocked(String achievementId, int tier) {
        var def = com.raidpack.achievement.AchievementCatalog.find(achievementId);
        if (def == null) {
            return;
        }
        net.minecraft.network.chat.MutableComponent title = Component.translatable(def.titleKey());
        if (def.tiered()) {
            String roman = com.raidpack.achievement.AchievementCatalog.romanTier(tier);
            if (!roman.isEmpty()) {
                title = title.append(Component.literal(" " + roman));
            }
        }
        enqueue(new Notification(Kind.ACHIEVEMENT,
                Component.translatable("pda.raidpack.notification.achievement_unlocked"),
                title, Component.empty(), null, null, null, def.id()));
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
                Component.translatable("pda.raidpack.notification.item_received"),
                snapshot.getHoverName().copy(), journal, null, null,
                new ReceivedItem(snapshot, context)));
    }

    public static void showSaleCompleted(int amount) {
        if (amount <= 0) {
            return;
        }
        String formatted = String.format(java.util.Locale.ROOT, "%,d", amount).replace(',', ' ');
        enqueue(new Notification(Kind.SALE,
                Component.translatable("pda.raidpack.notification.sale_completed"),
                Component.translatable("pda.raidpack.notification.sale_amount", formatted),
                Component.empty()));
    }

    /** Shows the raid settlement as a compact 3-line HUD notification and archives it in the PDA journal. */
    public static void showRaidSummary(RaidSummary summary) {
        showRaidSummary(summary, 0L);
    }

    public static void showRaidSummary(RaidSummary summary, long lootValue) {
        if (summary == null) {
            return;
        }
        enqueue(raidSummaryNotification(summary, lootValue));
    }

    static Notification raidSummaryNotification(RaidSummary summary) {
        return raidSummaryNotification(summary, 0L);
    }

    static Notification raidSummaryNotification(RaidSummary summary, long lootValue) {
        int ratingDelta = summary.totalRating();
        String ratingChange = ratingDelta == 0 ? "0" : NotificationPresentation.signedNumber(ratingDelta);
        long money = summary.totalMoney() + Math.max(0L, lootValue);
        String moneyText = money == 0 ? "0" : NotificationPresentation.signedNumber(money);
        int completed = summary.tasks().size();
        long total = (long) completed + Math.max(0, summary.remainingTasks());
        Component metrics = Component.translatable("raid.raidpack.summary.notification",
                ratingChange,
                NotificationPresentation.groupedNumber(summary.ratingAfter()),
                moneyText,
                NotificationPresentation.groupedNumber(completed),
                NotificationPresentation.groupedNumber(total));
        Component body = metrics;
        if (summary.outcome() == RaidSummary.Outcome.FAILED && !summary.reason().isBlank()) {
            Component reason = summary.reasonComponent();
            if (!reason.getString().isBlank()) {
                body = Component.translatable("raid.raidpack.summary.notification_failed_with_reason",
                        reason, metrics);
            }
        }
        return new Notification(Kind.RAID,
                Component.translatable("raid.raidpack.summary.title"),
                Component.translatable("raid.raidpack.summary.outcome."
                        + summary.outcome().name().toLowerCase(java.util.Locale.ROOT)),
                body,
                null, summary);
    }

    private static void enqueue(Notification notification) {
        long now = net.minecraft.Util.getMillis();
        RECENT.entrySet().removeIf(entry -> now - entry.getValue() >= 30_000L);
        String key = notification.kind() + ":" + Component.Serializer.toJson(notification.completedLabel())
                + ":" + Component.Serializer.toJson(notification.title())
                + ":" + Component.Serializer.toJson(notification.rewardLabel())
                + (notification.receivedItem() == null ? "" : notification.receivedItem().stack()
                        .save(new net.minecraft.nbt.CompoundTag()).toString());
        // Separate item receipts and raid settlements are real events even when their payloads match.
        if (notification.kind() != Kind.ITEM && notification.kind() != Kind.RAID) {
            if (RECENT.containsKey(key)) return;
            if (RECENT.size() >= 512) RECENT.remove(RECENT.keySet().iterator().next());
            RECENT.put(key, now);
        }
        NOTIFICATIONS.add(notification, notification.kind() == Kind.WARNING);
        recordHistory(notification);
    }

    private static void recordHistory(Notification notification) {
        HISTORY.add(new HistoryEntry(notification, System.currentTimeMillis()));
        if (HISTORY.size() > MAX_HISTORY) {
            HISTORY.remove(0);
        }
        unreadCount = Math.min(HISTORY.size(), unreadCount + 1);
        NotificationJournal.save(HISTORY, unreadCount);
    }

    /** Plays once when a card actually becomes visible on HUD so queued cards are heard when seen. */
    private static void playNotificationSound(Notification notification) {
        long now = net.minecraft.Util.getMillis();
        // Achievement cards always play when revealed, even after rapid Alt-skipping through prior cards.
        if (notification.kind() != Kind.ACHIEVEMENT) {
            if (now < nextSoundAtMillis) {
                return;
            }
            nextSoundAtMillis = now + 120L;
        }
        Minecraft minecraft = Minecraft.getInstance();
        // Only real radio transmissions get receiver static; regular messages use the short ping.
        var sound = switch (soundCue(notification)) {
            case ACHIEVEMENT -> ExampleMod.NOTIFICATION_ACHIEVEMENT;
            case RADIO -> ExampleMod.NOTIFICATION_RADIO;
            case ITEM -> ExampleMod.NOTIFICATION_ITEM;
            case COMPLETE -> ExampleMod.NOTIFICATION_COMPLETE;
            case PING -> ExampleMod.NOTIFICATION_PING;
        };
        // A demotion keeps the same cue but drops the pitch so it reads as a warning.
        float pitch = notification.kind() == Kind.RANK_DOWN ? 0.8F : 1.0F;
        float volume = notification.kind() == Kind.ITEM ? 0.28F
                : notification.kind() == Kind.ACHIEVEMENT ? 0.42F : 0.34F;
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(sound.get(), pitch, volume));
    }

    enum SoundCue { PING, COMPLETE, ITEM, RADIO, ACHIEVEMENT }

    static SoundCue soundCue(Notification notification) {
        if (notification.kind() == Kind.ACHIEVEMENT) {
            return SoundCue.ACHIEVEMENT;
        }
        if (notification.kind() == Kind.RADIO) {
            return SoundCue.RADIO;
        }
        if (notification.kind() == Kind.ITEM) {
            return SoundCue.ITEM;
        }
        if (notification.kind() == Kind.TASK || notification.kind() == Kind.RANK_UP
                || (notification.raidSummary() != null
                && notification.raidSummary().outcome() == RaidSummary.Outcome.EXTRACTED)) {
            return SoundCue.COMPLETE;
        }
        return SoundCue.PING;
    }

    /** Display order: the showing card first, then waiting arrivals in sequence (urgent next). */
    public static List<Notification> notifications() {
        return NOTIFICATIONS.entries();
    }

    static int batchPosition() {
        return NOTIFICATIONS.position();
    }

    static int batchTotal() {
        return NOTIFICATIONS.total();
    }

    static boolean dismissCurrent() {
        return NOTIFICATIONS.dismissFirst();
    }

    @SubscribeEvent
    public static void onKeyInput(InputEvent.Key event) {
        if (event.getAction() != GLFW.GLFW_PRESS) {
            return;
        }
        if (event.getKey() != GLFW.GLFW_KEY_LEFT_ALT && event.getKey() != GLFW.GLFW_KEY_RIGHT_ALT) {
            return;
        }
        if ((event.getModifiers() & (GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_SUPER)) != 0) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen != null || minecraft.player == null || minecraft.options.hideGui) {
            return;
        }
        dismissCurrent();
    }

    /** Newest-first snapshot of the persistent notification log for the PDA. */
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
        NotificationJournal.save(HISTORY, unreadCount);
    }

    /** Wipes the notification journal (PDA "clear" button). */
    public static void clearHistory() {
        HISTORY.clear();
        unreadCount = 0;
        NotificationJournal.save(HISTORY, unreadCount);
    }

    public static void clear() {
        NOTIFICATIONS.clear();
        RECENT.clear();
        nextSoundAtMillis = 0L;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        NOTIFICATIONS.tick(Minecraft.getInstance().isPaused());
    }

    static int visibleTicks(Notification notification) { return NOTIFICATIONS.elapsed(notification); }

    static void showing(Notification notification, int duration) {
        if (NOTIFICATIONS.showing(notification, duration)) {
            playNotificationSound(notification);
        }
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        clear();
        HISTORY.clear();
        unreadCount = NotificationJournal.load(HISTORY);
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
        NotificationJournal.save(HISTORY, unreadCount);
        HISTORY.clear();
        unreadCount = 0;
        NotificationJournal.close();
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
        RAID,
        RANK_UP,
        RANK_DOWN,
        ACHIEVEMENT
    }

    public record Notification(Kind kind, Component completedLabel, Component title,
                               Component rewardLabel, TaskRewards taskRewards, RaidSummary raidSummary,
                               ReceivedItem receivedItem, String achievementId) {
        public Notification(Kind kind, Component completedLabel, Component title,
                            Component rewardLabel, TaskRewards taskRewards, RaidSummary raidSummary,
                            ReceivedItem receivedItem) {
            this(kind, completedLabel, title, rewardLabel, taskRewards, raidSummary, receivedItem, null);
        }
        public Notification(Kind kind, Component completedLabel, Component title,
                             Component rewardLabel, TaskRewards taskRewards, RaidSummary raidSummary) {
            this(kind, completedLabel, title, rewardLabel, taskRewards, raidSummary, null, null);
        }
        public Notification(Kind kind, Component completedLabel, Component title,
                             Component rewardLabel, TaskRewards taskRewards) {
            this(kind, completedLabel, title, rewardLabel, taskRewards, null, null, null);
        }

        public Notification(Kind kind, Component completedLabel, Component title, Component rewardLabel) {
            this(kind, completedLabel, title, rewardLabel, null, null, null, null);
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

    /** One immutable log row: what was shown and when (wall clock). */
    public record HistoryEntry(Notification notification, long createdAtMillis) {
    }

}
