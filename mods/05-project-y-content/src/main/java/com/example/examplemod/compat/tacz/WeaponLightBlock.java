package com.example.examplemod.compat.tacz;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Legacy registry entry: scheduled ticks retire old voxel lights when their chunks load. */
public final class WeaponLightBlock extends LightBlock {
    public WeaponLightBlock() {
        super(Properties.of().air().replaceable().noCollission().noLootTable().strength(-1.0F)
                .lightLevel(state -> state.getValue(LEVEL)));
    }

    @Override
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        level.setBlock(pos, state.getValue(WATERLOGGED)
                ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState(), 3);
    }
}
