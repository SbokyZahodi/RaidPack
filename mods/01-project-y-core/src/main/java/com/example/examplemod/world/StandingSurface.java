package com.example.examplemod.world;

import com.example.examplemod.simulation.api.SimulationTypes.Position;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Loaded-terrain standing support shared by population preparation and materialization. */
public final class StandingSurface {
    public static final double VERTICAL_SEARCH = 6;
    private static final double EPSILON = 1.0E-5;
    // Framed slopes contain many little boxes; do not decompose the same shape for every member/tick.
    private static final Map<VoxelShape, List<AABB>> SHAPES = new IdentityHashMap<>();
    public enum Failure { NONE, UNLOADED, NO_SUPPORT, OBSTRUCTED, FLUID }
    public record Result(Position position, Failure failure) {}

    /** Read-only seam for offline collision fixtures; support boxes use world coordinates. */
    public interface Terrain {
        boolean loaded(AABB footprint);
        List<AABB> support(int x, int y, int z);
        boolean clear(AABB body);
        boolean dry(AABB body);
    }

    private StandingSurface() {}

    public static Result find(ServerLevel level, double x, double baseY, double z,
                              double width, double height) {
        return find(new Terrain() {
            @Override public boolean loaded(AABB footprint) {
                for (int bx = (int) Math.floor(footprint.minX); bx <= Math.floor(footprint.maxX); bx++)
                    for (int bz = (int) Math.floor(footprint.minZ); bz <= Math.floor(footprint.maxZ); bz++)
                        if (!level.hasChunk(bx >> 4, bz >> 4)) return false;
                return true;
            }
            @Override public List<AABB> support(int bx, int by, int bz) {
                BlockPos pos = new BlockPos(bx, by, bz);
                if (level.isOutsideBuildHeight(pos)) return List.of();
                var state = level.getBlockState(pos);
                if (state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS)) return List.of();
                VoxelShape shape = state.getCollisionShape(level, pos);
                List<AABB> boxes;
                synchronized (SHAPES) {
                    if (SHAPES.size() > 1024) SHAPES.clear();
                    boxes = SHAPES.computeIfAbsent(shape, VoxelShape::toAabbs);
                }
                return boxes.stream()
                        .map(box -> box.move(bx, by, bz)).toList();
            }
            @Override public boolean clear(AABB body) {
                return body.minY >= level.getMinBuildHeight() && body.maxY <= level.getMaxBuildHeight()
                        && level.getWorldBorder().isWithinBounds(body) && level.noCollision(body);
            }
            @Override public boolean dry(AABB body) { return !level.containsAnyLiquid(body); }
        }, x, baseY, z, width, height);
    }

    public static Result find(Terrain terrain, double x, double baseY, double z,
                              double width, double height) {
        AABB footprint = new AABB(x - width / 2, baseY, z - width / 2,
                x + width / 2, baseY + height, z + width / 2);
        if (!terrain.loaded(footprint.inflate(EPSILON, 0, EPSILON))) {
            return new Result(null, Failure.UNLOADED);
        }
        Position best = null;
        double bestDistance = Double.MAX_VALUE;
        boolean obstructed = false, liquid = false;
        for (int by = (int) Math.floor(baseY - VERTICAL_SEARCH) - 1;
             by <= Math.floor(baseY + VERTICAL_SEARCH); by++) {
            double top = Double.NEGATIVE_INFINITY;
            // The highest collision under the whole footprint supports the body on stepped slopes.
            for (int bx = (int) Math.floor(footprint.minX); bx <= Math.floor(footprint.maxX - EPSILON); bx++)
                for (int bz = (int) Math.floor(footprint.minZ); bz <= Math.floor(footprint.maxZ - EPSILON); bz++)
                    for (AABB support : terrain.support(bx, by, bz)) {
                        if (Math.abs(support.maxY - baseY) <= VERTICAL_SEARCH
                                && support.maxX > footprint.minX + EPSILON && support.minX < footprint.maxX - EPSILON
                                && support.maxZ > footprint.minZ + EPSILON && support.minZ < footprint.maxZ - EPSILON) {
                            top = Math.max(top, support.maxY);
                        }
                    }
            if (!Double.isFinite(top) || Math.abs(top - baseY) > VERTICAL_SEARCH) continue;
            AABB body = new AABB(footprint.minX, top + EPSILON, footprint.minZ,
                    footprint.maxX, top + EPSILON + height, footprint.maxZ);
            if (!terrain.clear(body)) { obstructed = true; continue; }
            if (!terrain.dry(body)) { liquid = true; continue; }
            double distance = Math.abs(top - baseY);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = new Position(x, top + EPSILON, z);
            }
        }
        return best != null ? new Result(best, Failure.NONE)
                : new Result(null, liquid ? Failure.FLUID : obstructed ? Failure.OBSTRUCTED : Failure.NO_SUPPORT);
    }
}
