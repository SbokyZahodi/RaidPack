package com.raidpack.world;

import com.raidpack.ExampleMod;
import com.raidpack.region.ZoneCommands;
import com.raidpack.region.ZoneRegionStore;
import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.InputStream;
import java.nio.file.StandardCopyOption;

/** Bootstraps runtime data for a freshly created character save. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ProjectYCharacterSpawnEvents {
    private static final String RAID_PROFILE_FILE = "project_y_raid_life.json";
    private static final String SPAWN_INITIALIZED_KEY = "project_y_character_spawn_initialized";
    private static final Logger LOGGER = LogUtils.getLogger();

    private ProjectYCharacterSpawnEvents() {
    }

    @SubscribeEvent
    public static void onLevelLoad(LevelEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || level.dimension() != Level.OVERWORLD) {
            return;
        }

        Path root = level.getServer().getWorldPath(LevelResource.ROOT);
        Path marker = root.resolve(ProjectYCharacterSpawn.MARKER_FILE);
        Path characterMarker = root.resolve(ProjectYCharacterSpawn.CHARACTER_WORLD_MARKER_FILE);
        boolean hasZoneSidecar = Files.isRegularFile(root.resolve("raidpack_zones.json"))
                || Files.isRegularFile(root.resolve("project_y_zones.json"));
        boolean legacyCharacterSave = !Files.isRegularFile(characterMarker)
                && !ProjectYCharacterSpawn.BASE_WORLD_ID.equals(root.getFileName().toString())
                && !"STALCRAFT Zone".equals(root.getFileName().toString())
                && hasZoneSidecar;
        boolean missingImportedZones = Files.isRegularFile(characterMarker)
                && hasZoneSidecar
                && ZoneRegionStore.get(level).all().isEmpty();
        if (!Files.isRegularFile(marker) && !legacyCharacterSave && !missingImportedZones) {
            return;
        }

        if (missingImportedZones && !Files.isRegularFile(marker) && !legacyCharacterSave) {
            try {
                int imported = ZoneCommands.importFromWorld(level, true);
                level.getDataStorage().save();
                LOGGER.info("Recovered {} zone objects for character world {}", imported, root.getFileName());
            } catch (Exception exception) {
                LOGGER.warn("Could not recover zones for character world {}", root.getFileName(), exception);
            }
            return;
        }

        level.setDefaultSpawnPos(ProjectYCharacterSpawn.POSITION, 0.0F);
        level.getServer().setDefaultGameType(GameType.SURVIVAL);
        try {
            ensureRaidProfile(level);
            int imported = ZoneCommands.importFromWorld(level, true);
            level.getDataStorage().save();
            Files.deleteIfExists(marker);
            if (!Files.exists(characterMarker)) {
                Files.createFile(characterMarker);
            }
            LOGGER.info("Character world bootstrap imported {} zone objects", imported);
        } catch (Exception exception) {
            LOGGER.warn("Could not bootstrap character world {}", marker, exception);
            return;
        }
        LOGGER.info("Character world spawn set to {}", ProjectYCharacterSpawn.POSITION);
    }

    /**
     * The vanilla first-spawn path can run before LevelEvent.Load updates the
     * shared spawn. Correct it once after the player is actually present.
     */
    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !ProjectYCharacterSpawn.isCharacterWorld(player.serverLevel())
                || player.getPersistentData().getBoolean(SPAWN_INITIALIZED_KEY)) {
            return;
        }

        ServerLevel level = player.serverLevel().getServer().overworld();
        player.teleportTo(level, ProjectYCharacterSpawn.X + 0.5D,
                ProjectYCharacterSpawn.Y, ProjectYCharacterSpawn.Z + 0.5D,
                0.0F, 0.0F);
        player.setRespawnPosition(level.dimension(), ProjectYCharacterSpawn.POSITION,
                0.0F, true, false);
        if (player.gameMode.getGameModeForPlayer() != GameType.SURVIVAL) {
            player.setGameMode(GameType.SURVIVAL);
        }
        player.getPersistentData().putBoolean(SPAWN_INITIALIZED_KEY, true);
        LOGGER.info("Placed new character at base spawn {} in survival mode", ProjectYCharacterSpawn.POSITION);
    }

    private static void ensureRaidProfile(ServerLevel level) throws IOException {
        Path root = level.getServer().getWorldPath(LevelResource.ROOT);
        Path profile = root.resolve(RAID_PROFILE_FILE);
        if (Files.isRegularFile(profile)) {
            return;
        }
        try (InputStream stream = ProjectYCharacterSpawnEvents.class
                .getResourceAsStream("/" + RAID_PROFILE_FILE)) {
            if (stream == null) {
                throw new IOException(Component.translatable("g5.character.profile_missing", RAID_PROFILE_FILE).getString());
            }
            Files.copy(stream, profile, StandardCopyOption.REPLACE_EXISTING);
        }
        LOGGER.info("Installed default raid-life profile at {}", profile);
    }
}
