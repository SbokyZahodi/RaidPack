package com.example.examplemod.client;

import com.example.examplemod.world.ProjectYCharacterSpawn;
import com.mojang.datafixers.util.Pair;
import com.mojang.logging.LogUtils;
import net.minecraft.FileUtil;
import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraft.client.gui.screens.worldselection.WorldCreationContext;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/** Creates a character save by copying the map payload from the base world. */
public final class ProjectYMapSnapshot {
    public static final String BASE_WORLD_ID = ProjectYCharacterSpawn.BASE_WORLD_ID;
    /** Instance-level folder that is hidden from the world list and safe from deletion. */
    public static final String BASE_WORLD_DIRECTORY = "projecty";

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Set<String> ROOT_FILES = Set.of(
            "level.dat", "project_y_zones.json", "project_y_raid_life.json");
    /** Static map payload, including authored entity/NPC data from the base world. */
    private static final Set<String> ROOT_DIRECTORIES = Set.of(
            "region", "poi", "entities", "customnpcs", "datapacks", "serverconfig");
    private static final Set<String> DIMENSION_DIRECTORIES = Set.of("region", "poi");
    private static final Set<String> GENERATED_DATA = Set.of(
            "project_y_regions.dat", "project_y_zone_annotations.dat",
            "JMPlayerSettings.dat", "capabilities.dat", "WorldUUID.dat");

    private ProjectYMapSnapshot() {
    }

    /**
     * The base map lives outside {@code saves} inside the instance folder so the
     * vanilla world list cannot delete it. Older fallback: {@code saves}.
     */
    public static Path baseWorldSource(Path saves, String baseWorldId) {
        Path external = FMLPaths.GAMEDIR.get().resolve(BASE_WORLD_DIRECTORY).resolve(baseWorldId);
        if (Files.isRegularFile(external.resolve("level.dat"))) {
            return external;
        }
        return saves.resolve(baseWorldId);
    }

    /**
     * Reads the base world's generation settings and copies its map files off
     * the client thread. The returned world is ready for WorldOpenFlows.
     */
    public static CompletableFuture<PreparedWorld> prepareAsync(Minecraft minecraft, String characterName) {
        return CompletableFuture.supplyAsync(() -> prepare(minecraft, characterName));
    }

    private static PreparedWorld prepare(Minecraft minecraft, String characterName) {
        Path saves = minecraft.getLevelSource().getBaseDir();
        Path source = baseWorldSource(saves, BASE_WORLD_ID);
        Path baseDirectory = source.getParent();
        boolean externalBase = !baseDirectory.equals(saves);
        LevelStorageSource baseSource = externalBase ? LevelStorageSource.createDefault(baseDirectory)
                : minecraft.getLevelSource();
        if (!Files.isDirectory(source) || !Files.isRegularFile(source.resolve("level.dat"))) {
            throw new IllegalStateException("Не найден базовый мир: " + source);
        }

        String displayName = characterName == null ? "" : characterName.trim();
        if (displayName.isEmpty()) {
            displayName = "Сталкер";
        }

        final String targetId;
        try {
            targetId = FileUtil.findAvailableName(saves, displayName, "");
        } catch (IOException exception) {
            throw new IllegalStateException("Не удалось подготовить имя персонажа", exception);
        }
        Path target = saves.resolve(targetId);

        boolean targetCreated = false;
        try {
            Pair<LevelSettings, WorldCreationContext> sourceData;
            try (LevelStorageSource.LevelStorageAccess access = baseSource.createAccess(BASE_WORLD_ID)) {
                sourceData = minecraft.createWorldOpenFlows().recreateWorldData(access);
            }

            LevelSettings settings = copySettingsWithName(sourceData.getFirst(), displayName);
            Files.createDirectory(target);
            targetCreated = true;
            copyMapPayload(source, target);
            Files.createFile(target.resolve(ProjectYCharacterSpawn.MARKER_FILE));
            Files.createFile(target.resolve(ProjectYCharacterSpawn.CHARACTER_WORLD_MARKER_FILE));
            Files.createFile(target.resolve(ProjectYCharacterSpawn.KIT_PENDING_FILE));
            LOGGER.info("Created character map copy {} from {}", targetId, BASE_WORLD_ID);
            return new PreparedWorld(targetId, settings, sourceData.getSecond());
        } catch (Exception exception) {
            if (targetCreated) {
                deleteQuietly(target);
            }
            throw new IllegalStateException("Не удалось создать копию базовой карты", exception);
        }
    }

    private static LevelSettings copySettingsWithName(LevelSettings source, String name) {
        return new LevelSettings(name, source.gameType(), source.hardcore(), source.difficulty(),
                source.allowCommands(), source.gameRules().copy(), source.getDataConfiguration(), source.getLifecycle());
    }

    private static void copyMapPayload(Path source, Path target) throws IOException {
        try (Stream<Path> files = Files.walk(source)) {
            files.filter(Files::isRegularFile).forEach(file -> {
                if (Files.isSymbolicLink(file)) {
                    throw new UncheckedIOException(new IOException("Символьная ссылка в снимке: " + file));
                }
                Path relative = source.relativize(file);
                if (!isSnapshotFile(relative)) {
                    return;
                }
                Path destination = target.resolve(relative);
                try {
                    Files.createDirectories(destination.getParent());
                    Files.copy(file, destination, StandardCopyOption.COPY_ATTRIBUTES);
                } catch (IOException exception) {
                    throw new UncheckedIOException(exception);
                }
            });
        } catch (UncheckedIOException exception) {
            throw exception.getCause();
        }
    }

    /** Package-private for the offline regression check. */
    static boolean isSnapshotFile(Path relative) {
        if (relative.getNameCount() == 0) {
            return false;
        }
        String first = relative.getName(0).toString();
        if (relative.getNameCount() == 1) {
            return ROOT_FILES.contains(first);
        }
        if (ROOT_DIRECTORIES.contains(first)) {
            return true;
        }
        if ("data".equals(first)) {
            return !GENERATED_DATA.contains(relative.getFileName().toString());
        }
        return ("DIM-1".equals(first) || "DIM1".equals(first))
                && relative.getNameCount() >= 3
                && DIMENSION_DIRECTORIES.contains(relative.getName(1).toString());
    }

    private static void deleteQuietly(Path path) {
        if (!Files.exists(path)) {
            return;
        }
        try (Stream<Path> files = Files.walk(path)) {
            files.sorted(Comparator.reverseOrder()).forEach(file -> {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException exception) {
                    LOGGER.warn("Could not clean incomplete character save {}", file, exception);
                }
            });
        } catch (IOException exception) {
            LOGGER.warn("Could not clean incomplete character save {}", path, exception);
        }
    }

    public record PreparedWorld(String levelId, LevelSettings settings,
                                WorldCreationContext context) {
        public void open(Minecraft minecraft) {
            minecraft.createWorldOpenFlows().createFreshLevel(levelId, settings, context.options(),
                    ignored -> context.selectedDimensions());
        }
    }
}
