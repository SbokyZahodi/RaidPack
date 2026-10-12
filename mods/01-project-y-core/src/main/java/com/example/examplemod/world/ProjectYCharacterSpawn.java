package com.example.examplemod.world;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Files;
import java.nio.file.Path;

/** Spawn configuration shared by character-save creation and world loading. */
public final class ProjectYCharacterSpawn {
    /** Fixed source map for all newly created character saves. */
    public static final String BASE_WORLD_ID = ProjectYCharacterTemplate.WORLD_ID;
    public static final int X = -5353;
    public static final int Y = 71;
    public static final int Z = 2725;
    public static final String MARKER_FILE = "project_y_character_spawn.marker";
    /** Permanent identity marker for saves created through character creation. */
    public static final String CHARACTER_WORLD_MARKER_FILE = "project_y_character.marker";
    /** One-shot pending file signaling the starter kit has not been granted yet. */
    public static final String KIT_PENDING_FILE = "project_y_starter_kit_pending.marker";
    public static final BlockPos POSITION = new BlockPos(X, Y, Z);

    private ProjectYCharacterSpawn() {
    }

    public static boolean isCharacterWorld(ServerLevel level) {
        Path marker = level.getServer().getWorldPath(LevelResource.ROOT)
                .resolve(CHARACTER_WORLD_MARKER_FILE);
        return Files.isRegularFile(marker);
    }
}
