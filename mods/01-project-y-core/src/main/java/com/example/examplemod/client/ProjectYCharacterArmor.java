package com.example.examplemod.client;

import com.example.examplemod.world.ProjectYCharacterSpawn;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/**
 * Menu-side reader for each character's worn suit. The suit lives in the
 * player's persistent data ("ForgeData" of the saved player entity) inside
 * the character save: {@code playerdata/<uuid>.dat} is written on every
 * world save and {@code level.dat -> Data.Player} is the singleplayer
 * fallback. Reads run off the client thread because level.dat decompresses
 * are pure file IO; results are merged back on the client thread.
 *
 * <p>State is per screen instance, so returning from a world re-reads every
 * save and picks up suit changes. Saves are matched by
 * {@code Data.LevelName}, which is what the character grid displays.</p>
 */
final class ProjectYCharacterArmor {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String DATA_KEY = "project_y_armor";
    private static final String ITEM_ID_PREFIX = "legacy_armor_";
    /** The starter kit grants this jacket on first login while pending. */
    private static final String STARTER_SUIT_ID = "kyrtka";

    private final Map<String, String> suits = new HashMap<>();
    private final Set<String> reading = new HashSet<>();

    /** Known suit id for the save shown under this level name, or null. */
    String suitId(String levelName) {
        String suit = suits.get(levelName);
        return suit == null || suit.isEmpty() ? null : suit;
    }

    /** Schedules one background scan for every requested save without a result. */
    void request(Minecraft minecraft, List<String> levelNames) {
        Set<String> wanted = new HashSet<>(levelNames);
        wanted.removeIf(name -> name == null || name.isEmpty());
        wanted.removeAll(suits.keySet());
        wanted.removeAll(reading);
        if (wanted.isEmpty()) {
            return;
        }
        reading.addAll(wanted);
        Path saves = minecraft.getLevelSource().getBaseDir();
        UUID playerId = minecraft.getUser().getGameProfile().getId();
        Set<String> batch = wanted;
        CompletableFuture.runAsync(() -> {
            Map<String, String> results = scan(saves, batch, playerId);
            if (!results.isEmpty()) {
                minecraft.execute(() -> suits.putAll(results));
            }
        });
    }

    private static Map<String, String> scan(Path saves, Set<String> wanted, UUID playerId) {
        Map<String, String> results = new HashMap<>();
        Map<String, Path> matches = new HashMap<>();
        Map<String, Long> stamps = new HashMap<>();
        Map<String, CompoundTag> levelData = new HashMap<>();
        if (!Files.isDirectory(saves)) {
            return results;
        }
        try (Stream<Path> dirs = Files.list(saves)) {
            for (Path dir : dirs.filter(Files::isDirectory).toList()) {
                if (dir.getFileName().toString().startsWith(".")) {
                    continue;
                }
                Path levelFile = dir.resolve("level.dat");
                if (!Files.isRegularFile(levelFile)) {
                    continue;
                }
                CompoundTag data = NbtIo.readCompressed(levelFile.toFile()).getCompound("Data");
                String name = data.getString("LevelName");
                if (!wanted.contains(name)) {
                    continue;
                }
                // Duplicate display names exist (copied saves). The save with
                // the newest player state is the one the user last played.
                long stamp = newestStamp(dir, levelFile);
                Long previous = stamps.get(name);
                if (previous != null && stamp <= previous) {
                    continue;
                }
                stamps.put(name, stamp);
                matches.put(name, dir);
                levelData.put(name, data);
            }
        } catch (IOException exception) {
            LOGGER.warn("Could not scan character saves in {}", saves, exception);
        }
        matches.forEach((name, dir) ->
                results.put(name, readSuitId(dir, levelData.get(name), playerId)));
        return results;
    }

    /** Newest player save timestamp, falling back to level.dat itself. */
    private static long newestStamp(Path saveDir, Path levelFile) {
        Path dir = saveDir.resolve("playerdata");
        if (Files.isDirectory(dir)) {
            try (Stream<Path> files = Files.list(dir)) {
                Path newest = files.filter(path -> path.getFileName().toString().endsWith(".dat"))
                        .filter(Files::isRegularFile)
                        .max(Comparator.comparingLong(ProjectYCharacterArmor::modified))
                        .orElse(null);
                if (newest != null) {
                    return modified(newest);
                }
            } catch (IOException exception) {
                LOGGER.debug("Could not list playerdata of {}", saveDir, exception);
            }
        }
        return modified(levelFile);
    }

    private static String readSuitId(Path saveDir, CompoundTag levelData, UUID playerId) {
        try {
            if (Files.isRegularFile(saveDir.resolve(ProjectYCharacterSpawn.KIT_PENDING_FILE))) {
                return STARTER_SUIT_ID;
            }
            String suit = readFromPlayerData(saveDir, playerId);
            return suit != null ? suit : suitFromPlayer(levelData.getCompound("Player"));
        } catch (Exception exception) {
            LOGGER.warn("Could not read character suit from {}", saveDir, exception);
            return null;
        }
    }

    private static String readFromPlayerData(Path saveDir, UUID playerId) throws IOException {
        Path dir = saveDir.resolve("playerdata");
        Path file = dir.resolve(playerId + ".dat");
        if (!Files.isRegularFile(file)) {
            file = newestPlayerData(dir);
        }
        if (file == null) {
            return null;
        }
        return suitFromPlayer(NbtIo.readCompressed(file.toFile()));
    }

    /** LAN guests and account changes: fall back to the newest saved player. */
    private static Path newestPlayerData(Path dir) {
        if (!Files.isDirectory(dir)) {
            return null;
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(path -> path.getFileName().toString().endsWith(".dat"))
                    .filter(Files::isRegularFile)
                    .max(Comparator.comparingLong(ProjectYCharacterArmor::modified))
                    .orElse(null);
        } catch (IOException exception) {
            return null;
        }
    }

    private static long modified(Path file) {
        try {
            return Files.getLastModifiedTime(file).toMillis();
        } catch (IOException exception) {
            return 0L;
        }
    }

    private static String suitFromPlayer(CompoundTag player) {
        CompoundTag armor = player.getCompound("ForgeData").getCompound(DATA_KEY);
        if (!armor.contains("item", Tag.TAG_COMPOUND)) {
            return null;
        }
        String itemId = armor.getCompound("item").getString("id");
        int prefix = itemId.indexOf(ITEM_ID_PREFIX);
        return prefix < 0 ? null : itemId.substring(prefix + ITEM_ID_PREFIX.length());
    }
}
