package com.example.examplemod.client;

import net.minecraft.network.chat.Component;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** Offline archive check: complete text/rewards survive reconnect, histories stay isolated. */
public final class NotificationJournalTest {
    public static void main(String[] args) throws Exception {
        var directory = Files.createTempDirectory("projecty-notification-journal-");
        var first = directory.resolve("first.dat");
        var second = directory.resolve("second.dat");
        try {
            var history = new ArrayList<TaskNotificationClient.HistoryEntry>();
            require(NotificationJournal.open(first, history) == 0, "new history is empty");
            String text = "First paragraph\n\n" + "Long radio message. ".repeat(220);
            var radio = new TaskNotificationClient.Notification(TaskNotificationClient.Kind.RADIO,
                    Component.literal("Radio"), Component.literal("Sender"), Component.literal(text));
            var rewards = new TaskNotificationClient.TaskRewards(23, 6825, Component.literal("Items x3"));
            var task = new TaskNotificationClient.Notification(TaskNotificationClient.Kind.TASK,
                    Component.translatable("pda.examplemod.notification.task_completed"),
                    Component.translatable("pda.examplemod.task.test"), Component.literal("Reward"), rewards);
            history.add(new TaskNotificationClient.HistoryEntry(radio, 123456L));
            history.add(new TaskNotificationClient.HistoryEntry(task, 234567L));
            NotificationJournal.save(history, 2);
            NotificationJournal.close();
            history.clear();
            require(NotificationJournal.open(first, history) == 2, "unread count survives reconnect");
            require(history.size() == 2, "both entries survive reconnect");
            require(history.get(0).notification().rewardLabel().getString().equals(text),
                    "long text and paragraphs survive without truncation");
            require(history.get(0).createdAtMillis() == 123456L, "timestamp survives");
            require(history.get(1).notification().taskRewards().equals(rewards), "structured rewards survive");
            require(Component.Serializer.toJson(history.get(1).notification().title())
                    .equals(Component.Serializer.toJson(task.title())), "translation keys survive");
            var purchase = new TaskNotificationClient.Notification(TaskNotificationClient.Kind.PURCHASE,
                    Component.literal("Purchase"), Component.literal("Item"), Component.literal("-100"));
            history.add(new TaskNotificationClient.HistoryEntry(purchase, 345678L));
            NotificationJournal.save(history, 0);
            history.clear();
            require(NotificationJournal.open(second, history) == 0 && history.isEmpty(),
                    "another world has an isolated history");
            NotificationJournal.close();
            require(NotificationJournal.open(first, history) == 0 && history.size() == 2,
                    "read state persists and purchase notifications are excluded");
            history.clear();
            for (int i = 0; i < 510; i++) history.add(new TaskNotificationClient.HistoryEntry(radio, i));
            NotificationJournal.save(history, 510);
            history.clear();
            require(NotificationJournal.open(first, history) == 500, "unread count stays within history limit");
            require(history.size() == 500 && history.get(0).createdAtMillis() == 10,
                    "archive retains the latest 500 entries in order");
            System.out.println("Notification journal checks passed");
        } finally {
            NotificationJournal.close();
            Files.deleteIfExists(first);
            Files.deleteIfExists(second);
            Files.deleteIfExists(directory);
        }
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
