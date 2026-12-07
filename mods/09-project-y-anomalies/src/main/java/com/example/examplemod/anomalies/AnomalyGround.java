package com.example.examplemod.anomalies;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Shared server/client contact surface, including stair-stepped FramedBlocks slopes. */
public final class AnomalyGround {
    public static final int SEARCH = 4;
    public static final double CONTACT_RADIUS = 0.95;
    private static final java.util.Map<VoxelShape, java.util.List<AABB>> SHAPES = new java.util.IdentityHashMap<>();

    private AnomalyGround() { }

    /** Find the collision top nearest the authored base, never a distant roof/heightmap. */
    public static double surface(Level level, double x, double z, double baseY) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        return surface(x - bx, z - bz, baseY, y -> {
            pos.set(bx, y, bz);
            if (level.isOutsideBuildHeight(pos) || !level.hasChunkAt(pos)) {
                return net.minecraft.world.phys.shapes.Shapes.empty();
            }
            BlockState state = level.getBlockState(pos);
            if (state.is(BlockTags.LEAVES) || state.getBlock() instanceof LeavesBlock) {
                return net.minecraft.world.phys.shapes.Shapes.empty();
            }
            return state.getCollisionShape(level, pos);
        });
    }

    /** Collision-column sampling seam for offline slope fixtures. Coordinates are block-local. */
    static double surface(double x, double z, double baseY,
                          java.util.function.IntFunction<VoxelShape> shapes) {
        double best = baseY, distance = Double.MAX_VALUE;
        for (int y = (int) Math.floor(baseY) - SEARCH; y <= Math.floor(baseY) + SEARCH; y++) {
            VoxelShape shape = shapes.apply(y);
            double top = columnTop(shape, x, z);
            if (!Double.isFinite(top)) continue;
            double candidate = y + top;
            // Buried collision tops are not terrain. This also excludes a slab under a full cube.
            int above = (int) Math.floor(candidate + 0.02D);
            double covering = columnTop(shapes.apply(above), x, z);
            if (covering > candidate - above + 0.02D) continue;
            double delta = Math.abs(candidate - baseY);
            if (delta < distance || (delta == distance && candidate > best)) {
                distance = delta;
                best = candidate;
            }
        }
        return best;
    }

    /** A missing column stays missing: shape.max(Y) would make slopes float. */
    static double columnTop(VoxelShape shape, double x, double z) {
        if (shape.isEmpty()) return Double.NEGATIVE_INFINITY;
        if (shape == net.minecraft.world.phys.shapes.Shapes.block()) return 1.0D;
        double top = Double.NEGATIVE_INFINITY;
        java.util.List<AABB> boxes;
        synchronized (SHAPES) {
            if (SHAPES.size() > 1024) SHAPES.clear();
            boxes = SHAPES.computeIfAbsent(shape, VoxelShape::toAabbs);
        }
        for (AABB box : boxes) {
            if (x >= box.minX && x < box.maxX && z >= box.minZ && z < box.maxZ) {
                top = Math.max(top, box.maxY);
            }
        }
        return top;
    }

    public static boolean touches(AnomalyInstance field, Level level, AABB body) {
        if (!field.dimensionId().equals(level.dimension().location().toString())) return false;
        var region = field.region();
        double x = Math.max(body.minX, Math.min(body.maxX, field.center().x));
        double z = Math.max(body.minZ, Math.min(body.maxZ, field.center().z));
        if (!region.containsHorizontal(field.dimensionId(), BlockPos.containing(x, region.min().getY(), z))) {
            return false;
        }
        if (!AnomalyContact.horizontal(x, z, field.center().x, field.center().z,
                region.sizeX() * 0.5, region.sizeZ() * 0.5, CONTACT_RADIUS)) return false;
        double ground = surface(level, x, z, region.min().getY());
        return AnomalyContact.vertical(body.minY, body.maxY, ground, field.type().contactHeight());
    }
}
