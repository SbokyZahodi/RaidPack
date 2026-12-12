package com.raidpack.client;

import com.raidpack.pda.RaidSummary;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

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
                    Component.translatable("pda.raidpack.notification.task_completed"),
                    Component.translatable("pda.raidpack.task.test"), Component.literal("Reward"), rewards);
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
            var raidTask = new RaidSummary.Task("pda.raidpack.task.test", "stalkers", 10, 54, 2000, List.of());
            var raidSummary = new RaidSummary(RaidSummary.Outcome.EXTRACTED, "", 2000, 8949, 2,
                    List.of(raidTask, raidTask), 1_089, 1_143);
            var raid = TaskNotificationClient.raidSummaryNotification(raidSummary, 7_500L);
            require(raid.kind() == TaskNotificationClient.Kind.RAID, "raid summary uses RAID notification kind");
            require(raid.title().getContents() instanceof TranslatableContents title
                    && "raid.raidpack.summary.outcome.extracted".equals(title.getKey()),
                    "raid summary title uses outcome key");
            require(raid.rewardLabel().getContents() instanceof TranslatableContents body
                    && "raid.raidpack.summary.notification".equals(body.getKey())
                    && body.getArgs().length == 5
                    && "+54".equals(body.getArgs()[0])
                    && "1 143".equals(body.getArgs()[1])
                    && "+18 449".equals(body.getArgs()[2])
                    && "2".equals(body.getArgs()[3])
                    && "4".equals(body.getArgs()[4]),
                    "raid summary body carries rating delta, rating total, full raid income including loot, completed and total assignments");
            var zeroRaid = TaskNotificationClient.raidSummaryNotification(
                    new RaidSummary(RaidSummary.Outcome.FAILED, "", 0, 0, 4, List.of(), 1_089, 1_089));
            require(zeroRaid.rewardLabel().getContents() instanceof TranslatableContents zeroBody
                    && "0".equals(zeroBody.getArgs()[0])
                    && "1 089".equals(zeroBody.getArgs()[1])
                    && "0".equals(zeroBody.getArgs()[2])
                    && "0".equals(zeroBody.getArgs()[3])
                    && "4".equals(zeroBody.getArgs()[4]),
                    "zero raid summary omits plus signs");
            var failedWithCause = TaskNotificationClient.raidSummaryNotification(
                    new RaidSummary(RaidSummary.Outcome.FAILED,
                            RaidSummary.encodeReason(Component.translatable(
                                    "death.raidpack.summary.gun.head.attacker_weapon",
                                    Component.literal("Бандит"), Component.literal("АК-47"))),
                            0, 0, 2, List.of(), 1_089, 1_074));
            require(failedWithCause.rewardLabel().getContents() instanceof TranslatableContents failedBody
                    && "raid.raidpack.summary.notification_failed_with_reason".equals(failedBody.getKey())
                    && failedBody.getArgs().length == 2
                    && Component.Serializer.toJson(failedWithCause.rewardLabel())
                            .contains("death.raidpack.summary.gun.head.attacker_weapon"),
                    "failed raid summary embeds immersive death cause above raid metrics");
            history.clear();
            history.add(new TaskNotificationClient.HistoryEntry(raid, 456789L));
            history.add(new TaskNotificationClient.HistoryEntry(failedWithCause, 456790L));
            NotificationJournal.save(history, 2);
            NotificationJournal.close();
            history.clear();
            require(NotificationJournal.open(first, history) == 2 && history.size() == 2
                    && history.get(0).notification().kind() == TaskNotificationClient.Kind.RAID
                    && history.get(1).notification().kind() == TaskNotificationClient.Kind.RAID
                    && Component.Serializer.toJson(history.get(0).notification().rewardLabel())
                            .equals(Component.Serializer.toJson(raid.rewardLabel()))
                    && Component.Serializer.toJson(history.get(1).notification().rewardLabel())
                            .equals(Component.Serializer.toJson(failedWithCause.rewardLabel())),
                    "raid summary notifications (with and without death cause) survive journal round-trip");
            var plainMessage = new TaskNotificationClient.Notification(TaskNotificationClient.Kind.MESSAGE,
                    Component.literal("Message"), Component.literal("Info"), Component.empty());
            var backpack = new TaskNotificationClient.Notification(TaskNotificationClient.Kind.BACKPACK,
                    Component.literal("Message"), Component.literal("No space"), Component.empty());
            var warning = new TaskNotificationClient.Notification(TaskNotificationClient.Kind.WARNING,
                    Component.literal("Message"), Component.literal("Warn"), Component.empty());
            require(TaskNotificationClient.soundCue(radio) == TaskNotificationClient.SoundCue.RADIO,
                    "radio messages play the radio cue");
            require(TaskNotificationClient.soundCue(plainMessage) == TaskNotificationClient.SoundCue.PING,
                    "plain messages play the short ping instead of radio static");
            require(TaskNotificationClient.soundCue(backpack) == TaskNotificationClient.SoundCue.PING,
                    "backpack overflow notifications play the short ping");
            require(TaskNotificationClient.soundCue(warning) == TaskNotificationClient.SoundCue.PING,
                    "warnings play the short ping");
            require(TaskNotificationClient.soundCue(task) == TaskNotificationClient.SoundCue.COMPLETE,
                    "completed tasks keep the completion cue");
            require(NotificationHud.hudIconTexture(TaskNotificationClient.Kind.RADIO) != null,
                    "radio notifications keep the radio wave icon");
            require(NotificationHud.hudIconTexture(TaskNotificationClient.Kind.MESSAGE) == null,
                    "plain messages use the envelope vector icon instead of the radio wave");
            require(NotificationHud.hudIconTexture(TaskNotificationClient.Kind.BACKPACK) == null,
                    "backpack notifications use the backpack vector icon instead of the radio wave");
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
