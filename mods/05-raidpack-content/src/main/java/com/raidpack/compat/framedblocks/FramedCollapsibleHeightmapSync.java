package com.raidpack.compat.framedblocks;

import com.raidpack.ExampleMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Refreshes persisted chunk heightmaps ({@code MOTION_BLOCKING},
 * {@code MOTION_BLOCKING_NO_LEAVES}, {@code OCEAN_FLOOR}) for already-saved
 * chunks containing FramedBlocks collapsible blocks.
 *
 * <p>With {@code framed_collapsible_solid.js} enabling {@code forceSolidOn()},
 * newly placed collapsible blocks update heightmaps natively, but Minecraft's
 * {@code ChunkSerializer.read} trusts previously saved {@code Heightmaps} NBT
 * without recomputing them. Updating affected heightmaps on {@link ChunkEvent.Load}
 * fixes rain occlusion, weather audio, and surface queries in existing worlds
 * before chunks are sent to clients.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class FramedCollapsibleHeightmapSync {
    static final ResourceLocation COLLAPSIBLE_BLOCK_ID =
            ResourceLocation.tryBuild("framedblocks", "framed_collapsible_block");
    static final ResourceLocation COLLAPSIBLE_COPYCAT_ID =
            ResourceLocation.tryBuild("framedblocks", "framed_collapsible_copycat_block");

    private static volatile Block collapsibleBlock;
    private static volatile Block copycatBlock;
    private static volatile boolean blocksResolved;

    private FramedCollapsibleHeightmapSync() {
    }

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel) || !(event.getChunk() instanceof LevelChunk chunk)) {
            return;
        }
        Predicate<BlockState> isCollapsible = resolveCollapsiblePredicate();
        if (isCollapsible == null) {
            return;
        }

        LevelChunkSection[] sections = chunk.getSections();
        if (!hasMatchingSection(sections, isCollapsible)) {
            return;
        }

        List<Heightmap> targets = new ArrayList<>(3);
        for (Map.Entry<Heightmap.Types, Heightmap> entry : chunk.getHeightmaps()) {
            if (isMotionBlockingType(entry.getKey())) {
                targets.add(entry.getValue());
            }
        }
        if (targets.isEmpty()) {
            return;
        }

        if (refreshSections(sections, chunk.getMinSection(), targets, isCollapsible)) {
            chunk.setUnsaved(true);
        }
    }

    static boolean isMotionBlockingType(Heightmap.Types type) {
        return type == Heightmap.Types.MOTION_BLOCKING
                || type == Heightmap.Types.MOTION_BLOCKING_NO_LEAVES
                || type == Heightmap.Types.OCEAN_FLOOR;
    }

    static boolean hasMatchingSection(LevelChunkSection[] sections, Predicate<BlockState> predicate) {
        for (LevelChunkSection section : sections) {
            if (section != null && !section.hasOnlyAir() && section.maybeHas(predicate)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Raises existing heightmaps for any matching collapsible block positioned at or
     * above the currently stored height. Iterates sections top-to-bottom so lower
     * collapsible blocks in the same column short-circuit immediately.
     */
    static boolean refreshSections(
            LevelChunkSection[] sections,
            int minSection,
            List<Heightmap> heightmaps,
            Predicate<BlockState> isCollapsible) {
        boolean updated = false;
        for (int i = sections.length - 1; i >= 0; i--) {
            LevelChunkSection section = sections[i];
            if (section == null || section.hasOnlyAir() || !section.maybeHas(isCollapsible)) {
                continue;
            }
            int baseY = (minSection + i) << 4;
            for (int ly = 15; ly >= 0; ly--) {
                int y = baseY + ly;
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        BlockState state = section.getBlockState(lx, ly, lz);
                        if (!isCollapsible.test(state)) {
                            continue;
                        }
                        for (int h = 0; h < heightmaps.size(); h++) {
                            if (heightmaps.get(h).update(lx, y, lz, state)) {
                                updated = true;
                            }
                        }
                    }
                }
            }
        }
        return updated;
    }

    private static Predicate<BlockState> resolveCollapsiblePredicate() {
        if (!blocksResolved) {
            Block collapsible = ForgeRegistries.BLOCKS.getValue(COLLAPSIBLE_BLOCK_ID);
            Block copycat = ForgeRegistries.BLOCKS.getValue(COLLAPSIBLE_COPYCAT_ID);
            collapsibleBlock = (collapsible == null || collapsible == Blocks.AIR) ? null : collapsible;
            copycatBlock = (copycat == null || copycat == Blocks.AIR) ? null : copycat;
            blocksResolved = true;
        }
        Block collapsible = collapsibleBlock;
        Block copycat = copycatBlock;
        if (collapsible == null && copycat == null) {
            return null;
        }
        return state -> (collapsible != null && state.is(collapsible))
                || (copycat != null && state.is(copycat));
    }
}
