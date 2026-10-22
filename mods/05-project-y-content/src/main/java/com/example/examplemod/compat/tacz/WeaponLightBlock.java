package com.example.examplemod.compat.tacz;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Invisible native light with a short lease; saved orphaned lights clean themselves up. */
public final class WeaponLightBlock extends LightBlock {
    public WeaponLightBlock() {
        super(Properties.of().replaceable().noCollission().noLootTable().noOcclusion().strength(-1.0F)
                .lightLevel(state -> state.getValue(LEVEL)));
    }

    @Override
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        WeaponFlashlight.expire(level, pos, state);
    }
}
