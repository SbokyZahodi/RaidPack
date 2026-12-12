package com.raidpack.client;

import java.nio.file.Path;
import java.nio.file.Files;
import java.io.IOException;
import com.raidpack.world.ProjectYCharacterSpawn;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.level.GameType;

/** Offline regression check for the map-only copy filter. */
public final class ProjectYMapSnapshotTest {
    private static int checks;

    private ProjectYMapSnapshotTest() {
    }

    public static void main(String[] args) throws Exception {
        expect(true, "level.dat");
        expect(true, "raidpack_zones.json");
        expect(true, "project_y_zones.json");
        expect(true, "project_y_raid_life.json");
        expect(true, "region/r.0.0.mca");
        expect(true, "DIM-1/region/r.0.0.mca");
        expect(true, "DIM1/poi/r.0.0.mca");
        expect(true, "data/raids.dat");
        expect(false, "playerdata/player.dat");
        expect(false, "advancements/player.json");
        expect(true, "entities/r.0.0.mca");
        expect(false, "session.lock");
        expect(false, "data/project_y_regions.dat");
        expect(false, "DIM1/entities/r.0.0.mca");
        checkLevelData();
        System.out.println("Map snapshot filter: " + checks + " checks passed.");
    }

    private static void checkLevelData() throws Exception {
        CompoundTag source = new CompoundTag();
        CompoundTag data = new CompoundTag();
        CompoundTag worldgen = new CompoundTag();
        worldgen.putLong("seed", -4682642063502060899L);
        CompoundTag dimensions = new CompoundTag();
        CompoundTag overworld = new CompoundTag();
        overworld.putString("type", "minecraft:overworld");
        dimensions.put("minecraft:overworld", overworld);
        worldgen.put("dimensions", dimensions);
        data.put("WorldGenSettings", worldgen);
        data.putString("LevelName", "smooth");
        data.putInt("GameType", GameType.CREATIVE.getId());
        data.putInt("SpawnX", -5465);
        data.putInt("SpawnY", 74);
        data.putInt("SpawnZ", 2276);
        data.putFloat("SpawnAngle", 90.0F);
        CompoundTag player = new CompoundTag();
        player.putInt("XpLevel", 42);
        data.put("Player", player);
        source.put("Data", data);
        CompoundTag forge = new CompoundTag();
        forge.putString("fixture", "preserve root metadata");
        source.put("fml", forge);
        CompoundTag original = source.copy();
        CompoundTag prepared = ProjectYMapSnapshot.prepareLevelData(source, "New character");
        require(source.equals(original), "Protected source must remain unchanged");
        require(!prepared.getCompound("Data").contains("Player"), "Source player must not become the character");
        require(prepared.getCompound("Data").getInt("GameType") == GameType.SURVIVAL.getId(),
                "New character world must start in survival mode");
        require(prepared.getCompound("Data").getInt("SpawnX") == ProjectYCharacterSpawn.X
                && prepared.getCompound("Data").getInt("SpawnY") == ProjectYCharacterSpawn.Y
                && prepared.getCompound("Data").getInt("SpawnZ") == ProjectYCharacterSpawn.Z,
                "New character world must spawn at the base");
        CompoundTag expected = original.copy();
        expected.getCompound("Data").remove("Player");
        expected.getCompound("Data").putString("LevelName", "New character");
        expected.getCompound("Data").putInt("GameType", GameType.SURVIVAL.getId());
        expected.getCompound("Data").putInt("SpawnX", ProjectYCharacterSpawn.X);
        expected.getCompound("Data").putInt("SpawnY", ProjectYCharacterSpawn.Y);
        expected.getCompound("Data").putInt("SpawnZ", ProjectYCharacterSpawn.Z);
        expected.getCompound("Data").putFloat("SpawnAngle", 0.0F);
        require(prepared.equals(expected), "Only name, player state, survival game type and base spawn may change");
        Path file = Files.createTempFile("project-y-character-level-", ".dat");
        try {
            NbtIo.writeCompressed(prepared, file.toFile());
            require(NbtIo.readCompressed(file.toFile()).equals(expected),
                    "Seed, dimensions and metadata must survive compressed save/load");
        } finally {
            Files.deleteIfExists(file);
        }
        expectInvalid(new CompoundTag());
        CompoundTag missingWorldgen = original.copy();
        missingWorldgen.getCompound("Data").remove("WorldGenSettings");
        expectInvalid(missingWorldgen);
        CompoundTag missingSeed = original.copy();
        missingSeed.getCompound("Data").getCompound("WorldGenSettings").remove("seed");
        expectInvalid(missingSeed);
        CompoundTag missingDimensions = original.copy();
        missingDimensions.getCompound("Data").getCompound("WorldGenSettings").remove("dimensions");
        expectInvalid(missingDimensions);
    }

    private static void expectInvalid(CompoundTag source) throws Exception {
        try {
            ProjectYMapSnapshot.prepareLevelData(source, "Broken");
        } catch (IOException expected) {
            return;
        }
        throw new AssertionError("Incomplete world settings must not publish a character");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void expect(boolean expected, String relative) {
        checks++;
        boolean actual = ProjectYMapSnapshot.isSnapshotFile(Path.of(relative));
        if (actual != expected) {
            throw new AssertionError(relative + " expected=" + expected + " actual=" + actual);
        }
    }
}
