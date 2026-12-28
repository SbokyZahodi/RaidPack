package com.raidpack.compat.zcraft;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Seats ZCraft ceiling-mounted fixtures flush against raised ceilings such as top slabs
 * (e.g. {@code smooth_stone_slab[type=top]} in the hideout) and upper trapdoors/panels.
 *
 * <p>Ceiling fixtures sit in the air cell directly below the ceiling block. When the
 * ceiling block occupies only the upper portion of its cell (e.g. {@code Y = [0.5, 1.0]}),
 * the fixture's geometry and collision/selection shapes lift vertically by that clearance
 * so the mounting brackets seat inside the ceiling instead of floating in mid-air.</p>
 */
public final class ZcraftCeilingMount {
    public static final List<String> CEILING_BLOCK_PATHS = List.of(
            "deng_1",
            "brokenlight",
            "operatinglamp",
            "sterilizinglamproof"
    );

    private static final double EPS = 1.0e-4;
    /** Minimum ceiling slab thickness (2 model pixels) so 1.8px mounting lugs stay hidden inside it. */
    private static final double MIN_CEILING_THICKNESS = 2.0 / 16.0;
    /** Maximum supported lift (14 model pixels) so lifted models stay safely within the ceiling block. */
    private static final double MAX_LIFT = 1.0 - MIN_CEILING_THICKNESS;

    private record ShiftedShapeKey(BlockState state, int liftBits) { }
    private static final Map<ShiftedShapeKey, VoxelShape> SHIFTED_SHAPES = new ConcurrentHashMap<>();

    private ZcraftCeilingMount() {
    }

    /** Returns true for ZCraft blocks designed to mount flush to a ceiling surface at Y = 1.0. */
    public static boolean isCeilingFixture(BlockState state) {
        if (state == null) {
            return false;
        }
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        return id != null && isCeilingFixtureId(id.toString());
    }

    /** Pure registry-id check usable without starting Forge registries. */
    public static boolean isCeilingFixtureId(String blockId) {
        if (blockId == null) {
            return false;
        }
        return switch (blockId) {
            case "zcraft_decorations:deng_1",
                    "zcraft_decorations:brokenlight",
                    "zcraft_decorations:operatinglamp",
                    "zcraft_decorations:sterilizinglamproof" -> true;
            default -> false;
        };
    }

    /**
     * Resolves a non-blocking {@link BlockGetter} for {@code abovePos}, or {@code null} when
     * querying {@code abovePos} could trigger synchronous chunk loading or deadlock off-thread
     * callers such as {@code ThreadedLevelLightEngine} (which passes {@link ServerLevel} while a
     * chunk is still at {@code LIGHT} status before {@code FULL}).
     */
    static BlockGetter resolveLoadedBlockGetter(BlockGetter level, BlockPos abovePos) {
        if (level == null || abovePos == null) {
            return null;
        }
        int aboveY = abovePos.getY();
        if (aboveY < level.getMinBuildHeight() || aboveY >= level.getMaxBuildHeight()) {
            return null;
        }
        if (level instanceof ServerLevel serverLevel) {
            MinecraftServer server = serverLevel.getServer();
            if (server == null || Thread.currentThread() != server.getRunningThread()) {
                return null;
            }
            return serverLevel.getChunkSource().getChunkNow(
                    SectionPos.blockToSectionCoord(abovePos.getX()),
                    SectionPos.blockToSectionCoord(abovePos.getZ()));
        }
        if (level instanceof Level anyLevel) {
            return anyLevel.getChunkSource().getChunkNow(
                    SectionPos.blockToSectionCoord(abovePos.getX()),
                    SectionPos.blockToSectionCoord(abovePos.getZ()));
        }
        return level;
    }

    /**
     * Vertical Y lift (in {@code [0.0, 0.875]}) required to seat a ceiling fixture at {@code pos}
     * flush against the underside of the block directly above it, or {@code 0.0f} when the block
     * above already touches {@code Y = 1.0} or provides no suitable overhead ceiling surface.
     */
    public static float ceilingLift(BlockGetter level, BlockPos pos) {
        if (level == null || pos == null) {
            return 0.0f;
        }
        BlockPos abovePos = pos.above();
        BlockGetter safeLevel = resolveLoadedBlockGetter(level, abovePos);
        if (safeLevel == null) {
            return 0.0f;
        }
        BlockState above = safeLevel.getBlockState(abovePos);
        if (above.isAir() || isCeilingFixture(above)) {
            return 0.0f;
        }
        if (above.getBlock() instanceof SlabBlock && above.hasProperty(SlabBlock.TYPE)) {
            return above.getValue(SlabBlock.TYPE) == SlabType.TOP ? 0.5f : 0.0f;
        }
        if (above.isCollisionShapeFullBlock(safeLevel, abovePos)) {
            return 0.0f;
        }
        VoxelShape ceiling = above.getCollisionShape(safeLevel, abovePos);
        if (ceiling.isEmpty()) {
            return 0.0f;
        }
        return computeCeilingLiftFromBoxes(ceiling.toAabbs());
    }

    /**
     * Pure geometry helper: determines the vertical lift to the underside of an overhead block
     * given its local collision boxes in {@code [0, 1]^3}.
     */
    public static float computeCeilingLiftFromBoxes(List<AABB> ceilingBoxes) {
        if (ceilingBoxes == null || ceilingBoxes.isEmpty()) {
            return 0.0f;
        }
        double minY = Double.POSITIVE_INFINITY;
        for (AABB box : ceilingBoxes) {
            if (box.minY < minY) {
                minY = box.minY;
            }
        }
        if (!Double.isFinite(minY) || minY <= EPS || minY > MAX_LIFT + EPS) {
            return 0.0f;
        }
        boolean hasCenterSupport = false;
        for (AABB box : ceilingBoxes) {
            if (Math.abs(box.minY - minY) > EPS) {
                continue;
            }
            boolean coversCenter = box.minX <= 0.45 && box.maxX >= 0.55
                    && box.minZ <= 0.45 && box.maxZ >= 0.55;
            boolean thickEnough = (box.maxY - box.minY) >= MIN_CEILING_THICKNESS - EPS;
            if (coversCenter && thickEnough) {
                hasCenterSupport = true;
                break;
            }
        }
        return hasCenterSupport ? (float) minY : 0.0f;
    }

    /** Called by the ZCraft ceiling-mount coremod from {@code ModelBasedFacingBlock} shape getters. */
    public static VoxelShape adjustShape(VoxelShape shape, BlockState state, BlockGetter level, BlockPos pos) {
        if (shape == null || shape.isEmpty() || !isCeilingFixture(state)) {
            return shape;
        }
        float lift = ceilingLift(level, pos);
        if (lift <= EPS) {
            return shape;
        }
        ShiftedShapeKey key = new ShiftedShapeKey(state, Float.floatToRawIntBits(lift));
        VoxelShape cached = SHIFTED_SHAPES.get(key);
        if (cached != null) {
            return cached;
        }
        if (SHIFTED_SHAPES.size() >= 256) {
            SHIFTED_SHAPES.clear();
        }
        VoxelShape moved = shape.move(0.0, lift, 0.0);
        SHIFTED_SHAPES.put(key, moved);
        return moved;
    }
}
