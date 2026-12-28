package com.raidpack.compat.framedblocks;

import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.ticks.ProtoChunkTicks;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.ForgeRegistry;
import net.minecraftforge.registries.GameData;

import java.util.EnumSet;
import java.util.List;
import java.util.function.Predicate;

/**
 * Offline verification for the collapsible rain-occlusion fix:
 * 1) reproduces the MC 1.20.1 dynamicShape() -> blocksMotion() == false bug;
 * 2) verifies forceSolidOn() restores blocksMotion() and MOTION_BLOCKING opacity;
 * 3) verifies FramedCollapsibleHeightmapSync raises stale persisted heightmaps
 *    once and stays idempotent on subsequent loads.
 */
public final class FramedCollapsibleHeightmapSyncTest {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        var bootstrapped = Bootstrap.class.getDeclaredField("isBootstrapped");
        bootstrapped.setAccessible(true);
        bootstrapped.setBoolean(null, true);

        BuiltInRegistries.bootStrap();
        var blocks = (ForgeRegistry<Block>) ForgeRegistries.BLOCKS;
        GameData.unfreezeData();
        blocks.unfreeze();

        Block unpatchedDynamic = new Block(BlockBehaviour.Properties.of().noOcclusion().dynamicShape());
        Block patchedDynamic = new Block(BlockBehaviour.Properties.of().noOcclusion().dynamicShape().forceSolidOn());
        ForgeRegistries.BLOCKS.register(ResourceLocation.tryBuild("raidpack_test", "unpatched_dynamic"), unpatchedDynamic);
        ForgeRegistries.BLOCKS.register(FramedCollapsibleHeightmapSync.COLLAPSIBLE_BLOCK_ID, patchedDynamic);
        blocks.freeze();
        BuiltInRegistries.BLOCK.freeze();

        BlockState unpatchedState = unpatchedDynamic.defaultBlockState();
        BlockState patchedState = patchedDynamic.defaultBlockState();
        unpatchedState.initCache();
        patchedState.initCache();
        Blocks.STONE.defaultBlockState().initCache();
        Blocks.OAK_LEAVES.defaultBlockState().initCache();

        // 1. Reproduce vanilla MC 1.20.1 bug when dynamicShape() lacks forceSolidOn().
        require(!unpatchedState.blocksMotion(),
                "Unpatched dynamicShape() block must reproduce blocksMotion() == false");
        require(!Heightmap.Types.MOTION_BLOCKING.isOpaque().test(unpatchedState),
                "Unpatched dynamicShape() block must be invisible to MOTION_BLOCKING");

        // 2. Verify forceSolidOn() restores rain & surface blocking across all three heightmap types.
        require(patchedState.blocksMotion(),
                "Patched dynamicShape().forceSolidOn() block must have blocksMotion() == true");
        require(Heightmap.Types.MOTION_BLOCKING.isOpaque().test(patchedState),
                "Patched block must block MOTION_BLOCKING (rain/snow)");
        require(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES.isOpaque().test(patchedState),
                "Patched block must block MOTION_BLOCKING_NO_LEAVES");
        require(Heightmap.Types.OCEAN_FLOOR.isOpaque().test(patchedState),
                "Patched block must block OCEAN_FLOOR");

        // 3. Verify heightmap refresh on an existing chunk with stale persisted heightmaps.
        LevelHeightAccessor heightAccessor = new LevelHeightAccessor() {
            @Override public int getHeight() { return 64; }
            @Override public int getMinBuildHeight() { return 0; }
        };
        LevelChunkSection[] sections = new LevelChunkSection[4];
        for (int i = 0; i < sections.length; i++) {
            sections[i] = new LevelChunkSection(
                    new PalettedContainer<>(
                            Block.BLOCK_STATE_REGISTRY,
                            Blocks.AIR.defaultBlockState(),
                            PalettedContainer.Strategy.SECTION_STATES),
                    null);
        }
        ProtoChunk chunk = new ProtoChunk(
                new ChunkPos(0, 0),
                UpgradeData.EMPTY,
                sections,
                new ProtoChunkTicks<>(),
                new ProtoChunkTicks<>(),
                heightAccessor,
                null,
                null);
        // Floor at y = 5 across two test columns; solid roof at y = 25 in column (4, 4).
        sections[0].setBlockState(2, 5, 3, Blocks.STONE.defaultBlockState(), false);
        sections[0].setBlockState(4, 5, 4, Blocks.STONE.defaultBlockState(), false);
        sections[1].setBlockState(4, 9, 4, Blocks.STONE.defaultBlockState(), false); // y = 25
        // Leaves above column (6, 6) at y = 20, floor at y = 5.
        sections[0].setBlockState(6, 5, 6, Blocks.STONE.defaultBlockState(), false);
        sections[1].setBlockState(6, 4, 6, Blocks.OAK_LEAVES.defaultBlockState(), false); // y = 20

        // Prime heightmaps BEFORE placing collapsible roofs to simulate stale pre-fix .mca data.
        Heightmap.primeHeightmaps(chunk, EnumSet.of(
                Heightmap.Types.MOTION_BLOCKING,
                Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                Heightmap.Types.OCEAN_FLOOR));

        Heightmap motion = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.MOTION_BLOCKING);
        Heightmap noLeaves = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES);
        Heightmap ocean = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR);
        require(motion.getFirstAvailable(2, 3) == 6, "Expected floor height 6 at (2,3)");
        require(motion.getFirstAvailable(4, 4) == 26, "Expected solid roof height 26 at (4,4)");
        require(motion.getFirstAvailable(6, 6) == 21, "Expected leaf height 21 at (6,6)");
        require(noLeaves.getFirstAvailable(6, 6) == 6, "Expected no-leaves height 6 at (6,6)");

        // Place collapsible roofs directly into sections (bypassing Chunk.setBlockState heightmap update).
        sections[1].setBlockState(2, 2, 3, patchedState, false); // y = 18 (roof above floor 5)
        sections[0].setBlockState(4, 12, 4, patchedState, false); // y = 12 (beam below solid roof 25)
        sections[0].setBlockState(6, 14, 6, patchedState, false); // y = 14 (roof under oak leaves 20)

        Predicate<BlockState> isCollapsible = state -> state.is(patchedDynamic);
        List<Heightmap> targets = List.of(motion, noLeaves, ocean);

        require(FramedCollapsibleHeightmapSync.hasMatchingSection(sections, isCollapsible),
                "Chunk must report matching collapsible section");
        boolean firstRefresh = FramedCollapsibleHeightmapSync.refreshSections(sections, 0, targets, isCollapsible);
        require(firstRefresh, "First refresh must report heightmap changes");

        require(motion.getFirstAvailable(2, 3) == 19, "MOTION_BLOCKING at (2,3) must rise to 19, got " + motion.getFirstAvailable(2, 3));
        require(noLeaves.getFirstAvailable(2, 3) == 19, "MOTION_BLOCKING_NO_LEAVES at (2,3) must rise to 19");
        require(ocean.getFirstAvailable(2, 3) == 19, "OCEAN_FLOOR at (2,3) must rise to 19");

        require(motion.getFirstAvailable(4, 4) == 26, "Higher solid roof at (4,4) must stay at 26");
        require(motion.getFirstAvailable(6, 6) == 21, "Higher leaves in MOTION_BLOCKING at (6,6) must stay at 21");
        require(noLeaves.getFirstAvailable(6, 6) == 15, "MOTION_BLOCKING_NO_LEAVES under leaves at (6,6) must rise to 15");
        require(ocean.getFirstAvailable(6, 6) == 21, "Higher leaves in OCEAN_FLOOR at (6,6) must stay at 21");

        boolean secondRefresh = FramedCollapsibleHeightmapSync.refreshSections(sections, 0, targets, isCollapsible);
        require(!secondRefresh, "Second refresh must be a no-op so chunks are not dirtied repeatedly");

        System.out.println("FramedCollapsibleHeightmapSync tests passed: forceSolidOn, heightmap refresh, and idempotence verified.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
