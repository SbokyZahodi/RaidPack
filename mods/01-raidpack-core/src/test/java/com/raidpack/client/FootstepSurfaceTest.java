package com.raidpack.client;

import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;

/** Offline unit tests for {@link FootstepSurface} material mapping, playback dynamics, and unresolved PlaySoundEvent safety. */
public final class FootstepSurfaceTest {
    public static void main(String[] args) {
        // 1. Intercept filter rules
        require(FootstepSurface.isInterceptableStepOrFall("minecraft", "block.stone.step"), "stone step");
        require(FootstepSurface.isInterceptableStepOrFall("minecraft", "block.grass.fall"), "grass fall");
        require(FootstepSurface.isInterceptableStepOrFall("minecraft", "block.wool.step"), "wool step");
        require(!FootstepSurface.isInterceptableStepOrFall("raidpack", "footstep.concrete.step"), "no self-loop");
        require(!FootstepSurface.isInterceptableStepOrFall("raidpack", "rain_wet_step"), "no wet step loop");
        require(!FootstepSurface.isInterceptableStepOrFall("minecraft", "block.ladder.step"), "keep ladder rungs");
        require(!FootstepSurface.isInterceptableStepOrFall("minecraft", "entity.spider.step"), "keep mob steps");
        require(!FootstepSurface.isInterceptableStepOrFall("minecraft", "block.stone.break"), "ignore break");

        // 2. All event paths must end with .step for RainFoleyClient compatibility
        for (FootstepSurface s : FootstepSurface.values()) {
            require(s.eventPath().endsWith(".step"), "RainFoleyClient requires .step suffix: " + s.eventPath());
        }

        // 3. Granit underground laboratory floors (indoors = false sky)
        eq(FootstepSurface.CONCRETE, FootstepSurface.classifyBlockId("minecraft:smooth_stone", false, "block.stone.step"), "Granit concrete");
        eq(FootstepSurface.CONCRETE, FootstepSurface.classifyBlockId("minecraft:clay", false, "block.gravel.step"), "Granit damp concrete patch");
        eq(FootstepSurface.CONCRETE, FootstepSurface.classifyBlockId("minecraft:gray_wool", false, "block.wool.step"), "Granit concrete panel");
        eq(FootstepSurface.TILE, FootstepSurface.classifyBlockId("minecraft:pink_glazed_terracotta", false, "block.stone.step"), "Granit KPP/Archive tile");
        eq(FootstepSurface.TILE, FootstepSurface.classifyBlockId("minecraft:brown_glazed_terracotta", false, "block.stone.step"), "Granit brown tile");
        eq(FootstepSurface.TILE, FootstepSurface.classifyBlockId("minecraft:end_stone", false, "block.stone.step"), "Granit Bio-Theater lab tile");
        eq(FootstepSurface.WOOD, FootstepSurface.classifyBlockId("minecraft:dark_oak_planks", false, "block.wood.step"), "Granit barracks/office parquet");
        eq(FootstepSurface.METAL_GRATE, FootstepSurface.classifyBlockId("minecraft:black_glazed_terracotta", false, "block.stone.step"), "Granit drainage grate");
        eq(FootstepSurface.METAL_GRATE, FootstepSurface.classifyBlockId("minecraft:lime_terracotta", false, "block.stone.step"), "Granit floor channel grate");
        eq(FootstepSurface.METAL_GRATE, FootstepSurface.classifyBlockId("minecraft:orange_concrete", false, "block.stone.step"), "STALKER_X256 orange grate");
        eq(FootstepSurface.METAL_SHEET, FootstepSurface.classifyBlockId("minecraft:emerald_ore", false, "block.stone.step"), "Granit hazard steel threshold");
        eq(FootstepSurface.METAL_SHEET, FootstepSurface.classifyBlockId("minecraft:terracotta", false, "block.stone.step"), "Granit rusted steel plate");
        eq(FootstepSurface.METAL_SHEET, FootstepSurface.classifyBlockId("minecraft:cyan_terracotta", false, "block.stone.step"), "STALKER_X256 steel sheet");
        eq(FootstepSurface.METAL_SHEET, FootstepSurface.classifyBlockId("minecraft:blue_wool", false, "block.wool.step"), "STALKER_X256 rusted metal wool");
        eq(FootstepSurface.GLASS, FootstepSurface.classifyBlockId("minecraft:purple_wool", false, "block.wool.step"), "Soviet glass blocks");

        // 4. Outdoor Zone surfaces (Agroprom / Cordon / Svalka)
        eq(FootstepSurface.ASPHALT, FootstepSurface.classifyBlockId("minecraft:snow", true, "block.snow.step"), "STALKER_X256 snow asphalt");
        eq(FootstepSurface.ASPHALT, FootstepSurface.classifyBlockId("minecraft:obsidian", true, "block.stone.step"), "STALKER_X256 dark asphalt");
        eq(FootstepSurface.ASPHALT, FootstepSurface.classifyBlockId("minecraft:stone", true, "block.stone.step"), "Outdoor highway stone");
        eq(FootstepSurface.CONCRETE, FootstepSurface.classifyBlockId("minecraft:stone", false, "block.stone.step"), "Indoor concrete stone");
        eq(FootstepSurface.GRAVEL, FootstepSurface.classifyBlockId("minecraft:gravel", true, "block.gravel.step"), "Gravel embankment");
        eq(FootstepSurface.DIRT, FootstepSurface.classifyBlockId("minecraft:dirt", true, "block.gravel.step"), "Dirt path");
        eq(FootstepSurface.DIRT, FootstepSurface.classifyBlockId("minecraft:podzol", true, "block.gravel.step"), "Forest podzol");
        eq(FootstepSurface.GRASS, FootstepSurface.classifyBlockId("minecraft:grass_block", true, "block.grass.step"), "Grass field");
        eq(FootstepSurface.LEAVES, FootstepSurface.classifyBlockId("minecraft:spruce_leaves", true, "block.grass.step"), "Spruce leaves");
        eq(FootstepSurface.SAND, FootstepSurface.classifyBlockId("minecraft:sand", true, "block.sand.step"), "Sand");
        eq(FootstepSurface.SAND, FootstepSurface.classifyBlockId("minecraft:sponge", true, "block.grass.step"), "STALKER_X256 sandbags");
        eq(FootstepSurface.MUD, FootstepSurface.classifyBlockId("minecraft:mud", true, "block.mud.step"), "Swamp mud");
        eq(FootstepSurface.WOOD, FootstepSurface.classifyBlockId("minecraft:emerald_block", false, "block.metal.step"), "STALKER_X256 wooden crate");

        // 5. Playback dynamics: sneak < walk < sprint < fall
        FootstepSurface.StepParams sneak = FootstepSurface.computeParams(false, true, false, true, 0.15F, 0.5F);
        FootstepSurface.StepParams walk = FootstepSurface.computeParams(false, true, false, false, 0.15F, 0.5F);
        FootstepSurface.StepParams sprint = FootstepSurface.computeParams(false, true, true, false, 0.15F, 0.5F);
        FootstepSurface.StepParams fall = FootstepSurface.computeParams(true, true, false, false, 0.50F, 0.5F);
        require(sneak.volume() < walk.volume(), "sneak quieter than walk");
        require(walk.volume() < sprint.volume(), "walk quieter than sprint");
        require(sprint.volume() < fall.volume(), "fall louder than sprint");
        require(fall.pitch() < walk.pitch(), "fall deeper than walk");

        // 6. Regression: unresolved SimpleSoundInstance during PlaySoundEvent must never NPE
        SimpleSoundInstance unresolvedStep = new SimpleSoundInstance(
                new ResourceLocation("minecraft", "block.stone.step"), SoundSource.PLAYERS,
                0.15F, 1.0F, SoundInstance.createUnseededRandom(), false, 0,
                SoundInstance.Attenuation.LINEAR, -5343.9, 71.0, 2728.1, false);
        require(unresolvedStep.getSound() == null, "fixture must be unresolved like PlaySoundEvent");
        eq(0.15F, FootstepSurfaceClient.safeOriginalVolume(unresolvedStep, false), "unresolved step volume");
        eq(0.50F, FootstepSurfaceClient.safeOriginalVolume(unresolvedStep, true), "unresolved fall volume");

        System.out.println("FootstepSurfaceTest PASSED (" + FootstepSurface.values().length + " surfaces + unresolved safety)");
    }

    private static void eq(Object expected, Object actual, String label) {
        if (!expected.equals(actual)) {
            throw new AssertionError(label + ": expected " + expected + " but got " + actual);
        }
    }

    private static void require(boolean cond, String label) {
        if (!cond) {
            throw new AssertionError("Failed: " + label);
        }
    }
}
