package com.raidpack.client;

import com.raidpack.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/** Local presentation archive, isolated by world/server and player. Never grants rewards. */
final class NotificationJournal {
    private static Path file;

    private NotificationJournal() {}

    static int load(List<TaskNotificationClient.HistoryEntry> history) {
        Minecraft mc = Minecraft.getInstance();
        String world = mc.getSingleplayerServer() != null
                ? mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().toString()
                : mc.getCurrentServer() != null ? mc.getCurrentServer().ip : null;
        if (world == null || mc.player == null) { file = null; return 0; }
        String key = UUID.nameUUIDFromBytes((world + ":" + mc.player.getUUID())
                .getBytes(StandardCharsets.UTF_8)).toString();
        file = mc.gameDirectory.toPath().resolve("projecty/notifications/" + key + ".dat");
        return open(file, history);
    }

    /** Opens the archive without requiring a running game; used by offline round-trip checks. */
    static int open(Path archive, List<TaskNotificationClient.HistoryEntry> history) {
        file = archive;
        if (!Files.isRegularFile(file)) return 0;
        try {
            CompoundTag root = NbtIo.readCompressed(file.toFile());
            ListTag entries = root.getList("entries", Tag.TAG_COMPOUND);
            for (int i = Math.max(0, entries.size() - 500); i < entries.size(); i++) {
                try {
                    CompoundTag tag = entries.getCompound(i);
                    var kind = TaskNotificationClient.Kind.valueOf(tag.getString("kind"));
                    if (kind == TaskNotificationClient.Kind.PURCHASE) continue;
                    var rewards = tag.contains("rating") ? new TaskNotificationClient.TaskRewards(
                            tag.getInt("rating"), tag.getInt("money"), component(tag, "items")) : null;
                    var received = tag.contains("stack") ? new TaskNotificationClient.ReceivedItem(
                            ItemStack.of(tag.getCompound("stack")), component(tag, "detail")) : null;
                    String achievementId = tag.contains("achievement", Tag.TAG_STRING)
                            ? tag.getString("achievement") : null;
                    var notification = new TaskNotificationClient.Notification(kind, component(tag, "label"),
                            component(tag, "title"), component(tag, "context"), rewards, null, received, achievementId);
                    history.add(new TaskNotificationClient.HistoryEntry(notification, tag.getLong("time")));
                } catch (RuntimeException ex) {
                    ExampleMod.LOGGER.warn("Skipping invalid notification journal entry", ex);
                }
            }
            return Math.max(0, Math.min(history.size(), root.getInt("unread")));
        } catch (Exception ex) {
            ExampleMod.LOGGER.warn("Cannot read notification journal {}", file, ex);
            return 0;
        }
    }

    static void save(List<TaskNotificationClient.HistoryEntry> history, int unread) {
        if (file == null) return;
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            CompoundTag root = new CompoundTag();
            root.putInt("unread", unread);
            ListTag entries = new ListTag();
            for (var entry : history) {
                var n = entry.notification();
                CompoundTag tag = new CompoundTag();
                tag.putString("kind", n.kind().name());
                tag.putLong("time", entry.createdAtMillis());
                put(tag, "label", n.completedLabel());
                put(tag, "title", n.title());
                put(tag, "context", n.rewardLabel());
                if (n.taskRewards() != null) {
                    tag.putInt("rating", n.taskRewards().rating());
                    tag.putInt("money", n.taskRewards().money());
                    put(tag, "items", n.taskRewards().items());
                }
                if (n.receivedItem() != null) {
                    tag.put("stack", n.receivedItem().stack().save(new CompoundTag()));
                    put(tag, "detail", n.receivedItem().detail());
                }
                if (n.achievementId() != null && !n.achievementId().isBlank()) {
                    tag.putString("achievement", n.achievementId());
                }
                entries.add(tag);
            }
            root.put("entries", entries);
            Files.createDirectories(file.getParent());
            NbtIo.writeCompressed(root, temporary.toFile());
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception ex) {
            ExampleMod.LOGGER.warn("Cannot save notification journal {}", file, ex);
        } finally {
            try { Files.deleteIfExists(temporary); } catch (java.io.IOException ignored) {}
        }
    }

    static void close() { file = null; }

    private static void put(CompoundTag tag, String key, Component component) {
        tag.putString(key, Component.Serializer.toJson(component == null ? Component.empty() : component));
    }

    private static Component component(CompoundTag tag, String key) {
        Component value = Component.Serializer.fromJson(tag.getString(key));
        return value == null ? Component.empty() : value;
    }
}
