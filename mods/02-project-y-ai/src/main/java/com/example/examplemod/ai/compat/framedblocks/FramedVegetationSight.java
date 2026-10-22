package com.example.examplemod.ai.compat.framedblocks;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import xfacthd.framedblocks.api.block.FramedBlockEntity;

/** Server-only approximation: use the actual collision surface and its top camouflage. */
public final class FramedVegetationSight {
    private FramedVegetationSight() {}

    public static double rootHeight(Level level, BlockPos pos, BlockState state, double x, double z) {
        if (!(level.getBlockEntity(pos) instanceof FramedBlockEntity entity)) return Double.NaN;
        var hit = state.getCollisionShape(level, pos).clip(new Vec3(x, pos.getY() + 1.001, z),
                new Vec3(x, pos.getY() - .001, z), pos);
        if (hit == null) return Double.NaN;
        BlockState camo = entity.getCamo(hit).getState();
        return camo.is(Blocks.GRASS_BLOCK) && !camo.getValue(BlockStateProperties.SNOWY)
                ? hit.getLocation().y : Double.NaN;
    }
}
