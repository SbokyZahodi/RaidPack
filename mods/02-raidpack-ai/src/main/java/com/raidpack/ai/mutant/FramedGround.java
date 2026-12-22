package com.raidpack.ai.mutant;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class FramedGround {
    private static final boolean PRESENT = ModList.get().isLoaded("framedblocks");
    private static final Map<BlockState, Boolean> STANDABLE = new ConcurrentHashMap<>();

    private FramedGround() { }

    public static boolean partial(BlockGetter level, BlockPos pos) {
        if (!PRESENT) return false;
        BlockState state = level.getBlockState(pos);
        if (!framed(state) || state.isCollisionShapeFullBlock(level, pos)) return false;
        return !state.getCollisionShape(level, pos).isEmpty();
    }

    public static boolean standable(BlockGetter level, BlockPos pos) {
        if (!partial(level, pos)) return false;
        BlockState state = level.getBlockState(pos);
        Boolean cached = STANDABLE.get(state);
        if (cached != null) return cached;
        boolean result = MutantSlopeRules.standable(columns(state.getCollisionShape(level, pos)));
        STANDABLE.put(state, result);
        return result;
    }

    public static double surface(BlockGetter level, BlockPos pos, double x, double z) {
        VoxelShape shape = level.getBlockState(pos).getCollisionShape(level, pos);
        if (shape.isEmpty()) return pos.getY();
        double localX = clamp(x - pos.getX());
        double localZ = clamp(z - pos.getZ());
        double top = columnTop(shape, localX, localZ);
        if (top <= 0) top = columnTop(shape, 0.5D, 0.5D);
        if (top <= 0) top = shape.max(Direction.Axis.Y);
        return pos.getY() + top;
    }

    private static boolean framed(BlockState state) {
        var id = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        return id != null && "framedblocks".equals(id.getNamespace());
    }

    private static double[] columns(VoxelShape shape) {
        double[] tops = new double[9];
        int index = 0;
        for (int ix = 1; ix <= 3; ix++) {
            for (int iz = 1; iz <= 3; iz++) tops[index++] = columnTop(shape, ix * 0.25D, iz * 0.25D);
        }
        return tops;
    }

    private static double columnTop(VoxelShape shape, double x, double z) {
        double top = 0;
        for (AABB box : shape.toAabbs()) {
            if (x >= box.minX - 1.0E-4 && x <= box.maxX + 1.0E-4
                    && z >= box.minZ - 1.0E-4 && z <= box.maxZ + 1.0E-4) {
                top = Math.max(top, box.maxY);
            }
        }
        return top;
    }

    private static double clamp(double local) {
        return Math.max(0.001D, Math.min(0.999D, local));
    }
}
