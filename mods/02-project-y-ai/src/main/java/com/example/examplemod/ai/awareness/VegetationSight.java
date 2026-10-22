package com.example.examplemod.ai.awareness;

import com.example.examplemod.ai.compat.framedblocks.FramedVegetationSight;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;

/** Server approximation of grass volumes, independent of client density, LOD and wind. */
final class VegetationSight {
    private VegetationSight() {}

    static boolean clear(Level level, Vec3 from, Vec3 to) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        boolean framed = ModList.get().isLoaded("framedblocks");
        return VegetationOcclusion.clear(from, to, point -> {
            // Tall plants reach less than two blocks above their root; framed roots
            // can lie inside the sampled block, while turf lies immediately below it.
            int y = (int) Math.floor(point.y);
            for (int rootY = y; rootY >= y - 2; rootY--) {
                pos.set((int) Math.floor(point.x), rootY, (int) Math.floor(point.z));
                if (!level.hasChunkAt(pos)) continue;
                BlockState state = level.getBlockState(pos);
                double root;
                double height;
                if (state.is(Blocks.GRASS) || state.is(Blocks.FERN)) {
                    root = rootY;
                    height = .98;
                } else if (state.is(Blocks.TALL_GRASS) || state.is(Blocks.LARGE_FERN)) {
                    if (state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) != DoubleBlockHalf.LOWER) continue;
                    root = rootY;
                    height = 1.8;
                } else if (state.is(Blocks.GRASS_BLOCK)) {
                    if (state.getValue(BlockStateProperties.SNOWY)) continue;
                    root = rootY + 1;
                    height = .85;
                    if (!exposed(level.getBlockState(pos.above()))) continue;
                } else if (framed && ForgeRegistries.BLOCKS.getKey(state.getBlock()) != null
                        && "framedblocks".equals(ForgeRegistries.BLOCKS.getKey(state.getBlock()).getNamespace())) {
                    if (!state.getFluidState().isEmpty() || !exposed(level.getBlockState(pos.above()))) continue;
                    root = FramedVegetationSight.rootHeight(level, pos, state, point.x, point.z);
                    if (!Double.isFinite(root)) continue;
                    height = .85;
                } else continue;
                if (point.y >= root && point.y < root + height) return true;
            }
            return false;
        });
    }

    private static boolean exposed(BlockState state) {
        return state.getFluidState().isEmpty() && (state.isAir() || state.is(Blocks.GRASS)
                || state.is(Blocks.TALL_GRASS) || state.is(Blocks.FERN) || state.is(Blocks.LARGE_FERN));
    }
}
