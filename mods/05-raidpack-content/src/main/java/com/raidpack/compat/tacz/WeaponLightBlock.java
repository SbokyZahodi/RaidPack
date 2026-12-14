package com.raidpack.compat.tacz;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Legacy cleanup block retained so orphaned light blocks from older saves self-clear without missing-registry warnings. */
public final class WeaponLightBlock extends LightBlock {
    public WeaponLightBlock() {
        super(Properties.of().replaceable().noCollission().noLootTable().noOcclusion().randomTicks().strength(-1.0F)
                .lightLevel(state -> state.getValue(LEVEL)));
    }

    @Override
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        BlockState replacement = state.getValue(WATERLOGGED)
                ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState();
        level.setBlock(pos, replacement, Block.UPDATE_CLIENTS);
    }

    @Override
    public void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        tick(state, level, pos, random);
    }
}
