package com.raidpack.client;

import com.raidpack.world.ProjectYCharacterSpawn;
import net.minecraft.client.resources.language.I18n;
import com.raidpack.world.ProjectYCharacterTemplate;
import com.mojang.logging.LogUtils;
import net.minecraft.FileUtil;
import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.UUID;

/** Creates a character save by copying the map payload from the base world. */
public final class ProjectYMapSnapshot {
    public static final String BASE_WORLD_ID = ProjectYCharacterSpawn.BASE_WORLD_ID;
    /** Instance-level folder that is hidden from the world list and safe from deletion. */
    public static final String BASE_WORLD_DIRECTORY = ProjectYCharacterTemplate.DIRECTORY;

    private static final Logger LOGGER = LogUtils.getLogger();

    private ProjectYMapSnapshot() {
    }

    /**
     * The protected template is the sole source. Never fall back to a playable save.
     */
    public static Path baseWorldSource() {
        return ProjectYCharacterTemplate.source(FMLPaths.GAMEDIR.get());
    }

    /**
     * Copies the base world's saved generation settings and map files off
     * the client thread. The returned world is ready for WorldOpenFlows.
     */
    public static CompletableFuture<PreparedWorld> prepareAsync(Minecraft minecraft, String characterName) {
        return CompletableFuture.supplyAsync(() -> prepare(minecraft, characterName));
    }

    private static PreparedWorld prepare(Minecraft minecraft, String characterName) {
        Path saves = minecraft.getLevelSource().getBaseDir();
        Path source = baseWorldSource();
        Path baseDirectory = source.getParent();

        String displayName = characterName == null ? "" : characterName.trim();
        if (displayName.isEmpty()) {
            displayName = I18n.get("g1.snapshot.default_name");
        }

        final String targetId;
        try {
            targetId = FileUtil.findAvailableName(saves, displayName, "");
        } catch (IOException exception) {
            throw new IllegalStateException("Не удалось подготовить имя персонажа", exception);
        }
        Path target = saves.resolve(targetId);

        Path staging = baseDirectory.resolve(".character-" + UUID.randomUUID());
        try {
            var manifest = ProjectYCharacterTemplate.readManifest(source);
            LevelStorageSource baseSource = LevelStorageSource.createDefault(baseDirectory);
            try (LevelStorageSource.LevelStorageAccess access = baseSource.createAccess(BASE_WORLD_ID)) {
                Files.createDirectory(staging);
                ProjectYCharacterTemplate.copyVerified(source, staging, manifest);
                Path levelFile = staging.resolve("level.dat");
                CompoundTag levelData = NbtIo.readCompressed(levelFile.toFile());
                NbtIo.writeCompressed(prepareLevelData(levelData, displayName), levelFile.toFile());
                Files.createFile(staging.resolve(ProjectYCharacterSpawn.MARKER_FILE));
                Files.createFile(staging.resolve(ProjectYCharacterSpawn.CHARACTER_WORLD_MARKER_FILE));
                Files.createFile(staging.resolve(ProjectYCharacterSpawn.KIT_PENDING_FILE));
                ProjectYCharacterTemplate.publish(staging, target);
                LOGGER.info("Created character map copy {} from protected template {}", targetId, source);
                return new PreparedWorld(targetId);
            }
        } catch (Exception exception) {
            throw new IllegalStateException("Не удалось создать копию базовой карты", exception);
        } finally {
            deleteQuietly(staging);
        }
    }

    /** Preserve serialized worldgen; registry holders must be loaded by the target world. */
    static CompoundTag prepareLevelData(CompoundTag source, String name) throws IOException {
        if (!source.contains("Data", Tag.TAG_COMPOUND)) {
            throw new IOException("В шаблоне отсутствуют настройки мира");
        }
        CompoundTag result = source.copy();
        CompoundTag data = result.getCompound("Data");
        CompoundTag worldgen = data.getCompound("WorldGenSettings");
        if (!worldgen.contains("seed", Tag.TAG_LONG)
                || !worldgen.contains("dimensions", Tag.TAG_COMPOUND)
                || !worldgen.getCompound("dimensions").contains("minecraft:overworld", Tag.TAG_COMPOUND)) {
            throw new IOException("В шаблоне отсутствуют seed или измерения мира");
        }
        data.remove("Player");
        data.putString("LevelName", name);
        data.putInt("GameType", GameType.SURVIVAL.getId());
        data.putInt("SpawnX", ProjectYCharacterSpawn.X);
        data.putInt("SpawnY", ProjectYCharacterSpawn.Y);
        data.putInt("SpawnZ", ProjectYCharacterSpawn.Z);
        data.putFloat("SpawnAngle", 0.0F);
        return result;
    }

    /** Package-private for the offline regression check. */
    static boolean isSnapshotFile(Path relative) {
        return ProjectYCharacterTemplate.isSnapshotFile(relative);
    }

    private static void deleteQuietly(Path path) {
        try {
            ProjectYCharacterTemplate.deleteTree(path);
        } catch (IOException exception) {
            LOGGER.warn("Could not clean incomplete character save {}", path, exception);
        }
    }

    public record PreparedWorld(String levelId) {
        public void open(Minecraft minecraft) {
            // createFreshLevel reloads registries: reusing the template's holders there
            // makes WorldGenSettings fail to encode on every save, losing seed/dimensions.
            minecraft.createWorldOpenFlows().loadLevel(minecraft.screen, levelId);
        }
    }
}
