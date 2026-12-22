package com.raidpack.anomalies;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import java.util.function.IntPredicate;

/** Shared server/client contact surface, including stair-stepped FramedBlocks slopes. */
public final class AnomalyGround {
    public static final int SEARCH = 4;
    public static final double CONTACT_RADIUS = 0.95;

    private AnomalyGround() { }

    /** Find the collision top nearest the authored base, never a distant roof/heightmap. */
    public static double surface(Level level, double x, double z, double baseY) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        ChunkAccess chunk = level.getChunk(bx >> 4, bz >> 4, ChunkStatus.FULL, false);
        if (chunk == null) {
            return baseY;
        }
        return surface(level, chunk, bx, bz, x - bx, z - bz, baseY);
    }

    /** Fast column lookup when the caller already holds the full chunk for (bx, bz). */
    public static double surface(Level level, ChunkAccess chunk, double x, double z, double baseY) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        return surface(level, chunk, bx, bz, x - bx, z - bz, baseY);
    }

    /**
     * Client-safe equivalent of {@code Heightmap.Types.MOTION_BLOCKING_NO_LEAVES}:
     * starts from the client-synced {@code MOTION_BLOCKING} heightmap and steps
     * down past leaf canopies and tree logs/branches so ground effects never sink
     * to {@code minBuildHeight} or perch on spruce crowns. Returns {@link Double#NaN}
     * if the chunk is not loaded.
     */
    public static double surfaceBelowCanopy(Level level, int x, int z) {
        ChunkAccess chunk = level.getChunk(x >> 4, z >> 4, ChunkStatus.FULL, false);
        if (chunk == null) {
            return Double.NaN;
        }
        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight();
        int topY = Math.min(maxY, chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15) + 1);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        return descendBelowCanopy(topY, minY, y -> {
            BlockState state = chunk.getBlockState(cursor.set(x, y, z));
            if (state.isAir() || state.getBlock() instanceof LeavesBlock
                    || state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS)) {
                return false;
            }
            return state.blocksMotion() || !state.getFluidState().isEmpty();
        });
    }

    /**
     * Resolves open-sky solid ground for a surface radiation pocket within its
     * vertical bounds. Descends past tree canopies, logs and thin overhead roofs
     * (blocks with an air gap underneath), returning {@link Double#NaN} when the
     * chunk is unloaded, the column lands on fluid, or no solid ground lies in
     * the pocket's vertical slice.
     */
    public static double openGroundInSlice(Level level, int x, int z, int sliceMinY, int sliceMaxY) {
        ChunkAccess chunk = level.getChunk(x >> 4, z >> 4, ChunkStatus.FULL, false);
        if (chunk == null) {
            return Double.NaN;
        }
        int worldMin = level.getMinBuildHeight();
        int worldMax = level.getMaxBuildHeight();
        int hmTop = Math.min(worldMax, chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15) + 1);
        boolean bounded = sliceMinY > Integer.MIN_VALUE && sliceMaxY < Integer.MAX_VALUE;
        int startY = bounded ? Math.min(hmTop, sliceMaxY + 2) : hmTop;
        int floorY = bounded ? Math.max(worldMin, sliceMinY - 2) : worldMin;
        if (startY <= floorY) {
            return Double.NaN;
        }
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int resolved = descendOpenGround(startY, floorY, worldMin,
                y -> {
                    BlockState state = chunk.getBlockState(cursor.set(x, y, z));
                    if (state.isAir() || state.getBlock() instanceof LeavesBlock
                            || state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS)) {
                        return 0; // pass-through
                    }
                    if (!state.getFluidState().isEmpty()) {
                        return 2; // fluid (reject column)
                    }
                    return state.blocksMotion() ? 1 : 0; // 1 = solid, 0 = soft plant
                });
        return resolved == Integer.MIN_VALUE ? Double.NaN : resolved;
    }

    /**
     * Pure descending probe for open ground: skips pass-through blocks (0),
     * rejects fluids (2), and rejects columns topped by a roof/overhang
     * (a solid block (1) with a pass-through gap 1..3 blocks beneath it) so
     * radiation visuals never perch on or slip under bus-stop roofs.
     * Returns {@link Integer#MIN_VALUE} when no open grounded surface exists in {@code [floorY, startY)}.
     */
    static int descendOpenGround(int startY, int floorY, int worldMin, java.util.function.IntUnaryOperator kindAt) {
        for (int y = startY - 1; y >= floorY; y--) {
            int kind = kindAt.applyAsInt(y);
            if (kind == 0) {
                continue;
            }
            if (kind == 2) {
                return Integer.MIN_VALUE;
            }
            // Any solid non-tree layer with open air 1..3 blocks below it is a roof/canopy/bridge.
            for (int d = 1; d <= 3 && y - d >= worldMin; d++) {
                if (kindAt.applyAsInt(y - d) == 0) {
                    return Integer.MIN_VALUE;
                }
            }
            return y + 1;
        }
        return Integer.MIN_VALUE;
    }

    /** Pure descending probe below a top heightmap value until a solid or fluid non-leaf block. */
    static int descendBelowCanopy(int topY, int minY, IntPredicate solidNonLeaf) {
        for (int y = topY - 1; y >= minY; y--) {
            if (solidNonLeaf.test(y)) {
                return y + 1;
            }
        }
        return minY;
    }

    private static double surface(Level level, ChunkAccess chunk, int bx, int bz,
                                  double localX, double localZ, double baseY) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int minBuild = level.getMinBuildHeight();
        int maxBuild = level.getMaxBuildHeight();
        return surface(localX, localZ, baseY, y -> {
            if (y < minBuild || y >= maxBuild) {
                return Shapes.empty();
            }
            pos.set(bx, y, bz);
            BlockState state = chunk.getBlockState(pos);
            if (state.isAir() || state.is(BlockTags.LEAVES) || state.getBlock() instanceof LeavesBlock) {
                return Shapes.empty();
            }
            return state.getCollisionShape(level, pos);
        });
    }

    /** Collision-column sampling seam for offline slope fixtures. Coordinates are block-local. */
    static double surface(double x, double z, double baseY,
                          java.util.function.IntFunction<VoxelShape> shapes) {
        int minY = (int) Math.floor(baseY) - SEARCH;
        int maxY = (int) Math.floor(baseY) + SEARCH;
        int cacheLen = maxY - minY + 2;
        double[] cachedTop = new double[cacheLen];
        boolean[] computed = new boolean[cacheLen];
        double best = baseY, distance = Double.MAX_VALUE;
        for (int y = minY; y <= maxY; y++) {
            int idx = y - minY;
            double top;
            if (computed[idx]) {
                top = cachedTop[idx];
            } else {
                top = columnTop(shapes.apply(y), x, z);
                cachedTop[idx] = top;
                computed[idx] = true;
            }
            if (!Double.isFinite(top)) continue;
            double candidate = y + top;
            // Buried collision tops are not terrain. This also excludes a slab under a full cube.
            int above = (int) Math.floor(candidate + 0.02D);
            int aboveIdx = above - minY;
            double covering;
            if (aboveIdx >= 0 && aboveIdx < cacheLen) {
                if (!computed[aboveIdx]) {
                    cachedTop[aboveIdx] = columnTop(shapes.apply(above), x, z);
                    computed[aboveIdx] = true;
                }
                covering = cachedTop[aboveIdx];
            } else {
                covering = columnTop(shapes.apply(above), x, z);
            }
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
        if (shape == Shapes.block()) {
            return x >= 0.0D && x < 1.0D && z >= 0.0D && z < 1.0D ? 1.0D : Double.NEGATIVE_INFINITY;
        }
        // VoxelShape.max(Y, z, x) performs an O(log Nx + log Nz + Ny) single-column scan without toAabbs()/forAllBoxes().
        return shape.max(Direction.Axis.Y, z, x);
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
