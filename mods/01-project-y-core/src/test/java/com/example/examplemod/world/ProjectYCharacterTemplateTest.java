package com.example.examplemod.world;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** Storage regression checks using temporary files; never starts Minecraft. */
public final class ProjectYCharacterTemplateTest {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("project-y-template-test-");
        try {
            Path saves = root.resolve("saves");
            Path editable = saves.resolve("smooth");
            write(editable, "level.dat", "world settings");
            write(editable, "session.lock", "lock");
            write(editable, "project_y_zones.json", "zones");
            write(editable, "region/r.0.0.mca", "terrain");
            write(editable, "entities/r.0.0.mca", "authored NPC");
            write(editable, "playerdata/player.dat", "private inventory");
            write(editable, "stats/player.json", "statistics");
            write(editable, "data/project_y_regions.dat", "derived zones");
            write(editable, "data/project_y_hideout.dat", "personal improvements, meals and paid orders");
            Path template = ProjectYCharacterTemplate.source(root);
            require(template.equals(root.resolve("projecty/projecty-world")), "New characters must use the renamed base world");

            try (var channel = FileChannel.open(editable.resolve("session.lock"), StandardOpenOption.WRITE);
                 var lock = channel.lock()) {
                expectFailure(() -> ProjectYCharacterTemplate.install(editable, template));
            }
            require(!Files.exists(template), "A locked source must not publish a template");
            ProjectYCharacterTemplate.install(editable, template);
            require(Files.exists(editable.resolve("playerdata/player.dat")), "Editable source must be preserved");
            require(!Files.exists(template.resolve("playerdata")), "Player files must be excluded");
            require(!Files.exists(template.resolve("stats")), "Player statistics must be excluded");
            require(!Files.exists(template.resolve("session.lock")), "Session lock must be excluded");
            require(!Files.exists(template.resolve("data/project_y_regions.dat")), "Derived data must be excluded");
            require(!Files.exists(template.resolve("data/project_y_hideout.dat")), "Shelter purchases and paid orders must not enter the character template");
            expectFailure(() -> ProjectYCharacterTemplate.install(editable, template));

            // Deleting every playable world cannot touch the protected snapshot.
            ProjectYCharacterTemplate.deleteTree(saves);
            Files.createDirectory(saves);
            Path staging = root.resolve("projecty/.character-test");
            Files.createDirectory(staging);
            var manifest = ProjectYCharacterTemplate.readManifest(template);
            ProjectYCharacterTemplate.copyVerified(template, staging, manifest);
            Path character = saves.resolve("Stalker");
            ProjectYCharacterTemplate.publish(staging, character);
            require(Files.readString(character.resolve("region/r.0.0.mca")).equals("terrain"), "Map must survive deletion of all saves");
            require(Files.exists(character.resolve("entities/r.0.0.mca")), "Authored NPC must survive");
            require(!Files.exists(character.resolve(ProjectYCharacterTemplate.MANIFEST)), "Template metadata is not player payload");

            Files.createDirectory(staging);
            write(staging, "level.dat", "new map");
            expectFailure(() -> ProjectYCharacterTemplate.publish(staging, character));
            require(Files.readString(character.resolve("level.dat")).equals("world settings"), "Collision must preserve existing save");
            ProjectYCharacterTemplate.deleteTree(staging);

            // Same-length corruption must be caught by SHA-256, not just file size.
            write(template, "region/r.0.0.mca", "damaged");
            Files.createDirectory(staging);
            expectFailure(() -> ProjectYCharacterTemplate.copyVerified(template, staging, manifest));
            require(!Files.exists(saves.resolve("Broken")), "Corruption must never publish a character");
            ProjectYCharacterTemplate.deleteTree(staging);
            Files.delete(template.resolve("level.dat"));
            Files.createDirectory(staging);
            expectFailure(() -> ProjectYCharacterTemplate.copyVerified(template, staging, manifest));
            ProjectYCharacterTemplate.deleteTree(staging);

            String validManifest = Files.readString(template.resolve(ProjectYCharacterTemplate.MANIFEST));
            Files.writeString(template.resolve(ProjectYCharacterTemplate.MANIFEST), validManifest + "0".repeat(64) + "  region/../../outside.dat\n");
            expectFailure(() -> ProjectYCharacterTemplate.readManifest(template));
            Files.delete(template.resolve(ProjectYCharacterTemplate.MANIFEST));
            expectFailure(() -> ProjectYCharacterTemplate.readManifest(template));
            require(!Files.exists(staging), "No leftover incomplete character");
            System.out.println("Character template: deletion of saves, locked source, player isolation, corruption, missing files, traversal and collision checks passed (no Minecraft started).");
        } finally {
            ProjectYCharacterTemplate.deleteTree(root);
        }
    }

    private static void write(Path root, String name, String contents) throws IOException {
        Path file = root.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, contents);
    }

    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }

    private static void expectFailure(CheckedAction action) throws Exception {
        try {
            action.run();
        } catch (IOException | java.nio.channels.OverlappingFileLockException expected) {
            return;
        }
        throw new AssertionError("Expected storage operation to fail");
    }

    private interface CheckedAction {
        void run() throws Exception;
    }
}
