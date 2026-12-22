package com.raidpack.movement.ladder;

import com.raidpack.anim.AnimMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/**
 * Pure geometric ladder / climbable anchor resolver for Project Y.
 *
 * <p>Uses actual {@link VoxelShape} wall attachment bounds rather than hardcoding
 * block classes, so vanilla {@code minecraft:ladder}, {@code framedblocks:framed_ladder}
 * (whose {@code FACING_HOR} points opposite to vanilla {@code LadderBlock.FACING}),
 * open trapdoors above ladders, and modded ladders all resolve to the exact wall normal
 * and rung plane. Non-directional climbables (such as {@code zcraft_decorations:climbingrope*},
 * scaffolding, or vines) automatically fall back to {@code ropeMode = true}.</p>
 */
public final class LadderGeometry {
    private static final double WALL_ATTACH_THRESH = 0.35;
    private static final double RUNG_FROM_CENTER = 0.375; // 0.125m off the wall face

    public record Anchor(
            BlockPos blockPos,
            @Nullable Direction wallNormal,
            double ladderYawEngine,
            float ladderYawMcDeg,
            double rungCenterX,
            double rungCenterZ,
            boolean ropeMode,
            BlockState blockState) {
    }

    private LadderGeometry() {
    }

    /**
     * Resolves the active climbable block anchor for {@code entity}, probing the feet block
     * first and then one block above (for top-rung transitions).
     */
    @Nullable
    public static Anchor resolve(LivingEntity entity, float fallbackMcYawDeg) {
        if (entity == null || !entity.onClimbable()) {
            return null;
        }
        Level level = entity.level();
        if (level == null) {
            return null;
        }
        BlockPos feetPos = entity.blockPosition();
        Anchor anchor = tryBlock(level, feetPos, entity, fallbackMcYawDeg);
        if (anchor != null) {
            return anchor;
        }
        return tryBlock(level, feetPos.above(), entity, fallbackMcYawDeg);
    }

    @Nullable
    private static Anchor tryBlock(Level level, BlockPos pos, LivingEntity entity, float fallbackMcYawDeg) {
        if (!level.isLoaded(pos)) {
            return null;
        }
        BlockState state = level.getBlockState(pos);
        if (!isClimbableState(level, pos, state, entity)) {
            return null;
        }
        Direction wallNormal = detectWallNormal(level, pos, state);
        if (wallNormal != null && wallNormal.getAxis().isHorizontal()) {
            Direction faceIntoWall = wallNormal.getOpposite();
            float mcYawDeg = faceIntoWall.toYRot();
            double engineYaw = AnimMath.wrapAngle(-Math.toRadians(mcYawDeg));
            double rungX = pos.getX() + 0.5 + faceIntoWall.getStepX() * RUNG_FROM_CENTER;
            double rungZ = pos.getZ() + 0.5 + faceIntoWall.getStepZ() * RUNG_FROM_CENTER;
            return new Anchor(pos.immutable(), wallNormal, engineYaw, mcYawDeg, rungX, rungZ, false, state);
        }
        // Rope / vine / scaffolding fallback: preserve entry yaw & center on block axis
        double engineYaw = AnimMath.wrapAngle(-Math.toRadians(fallbackMcYawDeg));
        return new Anchor(pos.immutable(), null, engineYaw, fallbackMcYawDeg,
                pos.getX() + 0.5, pos.getZ() + 0.5, true, state);
    }

    private static boolean isClimbableState(Level level, BlockPos pos, BlockState state, LivingEntity entity) {
        if (state.isAir()) {
            return false;
        }
        return state.is(BlockTags.CLIMBABLE) || state.isLadder(level, pos, entity);
    }

    /**
     * Infers the outward wall normal directly from the block's outline/collision {@link VoxelShape},
     * cleanly handling vanilla {@link LadderBlock}, {@code FramedLadderBlock}, and modded ladders.
     */
    @Nullable
    static Direction detectWallNormal(Level level, BlockPos pos, BlockState state) {
        VoxelShape shape = state.getShape(level, pos);
        if (shape.isEmpty()) {
            shape = state.getCollisionShape(level, pos);
        }
        if (!shape.isEmpty()) {
            AABB b = shape.bounds();
            Direction fromBounds = wallNormalFromBounds(b.minX, b.maxX, b.minZ, b.maxZ);
            if (fromBounds != null) {
                return fromBounds;
            }
        }
        if (state.hasProperty(LadderBlock.FACING)) {
            Direction facing = state.getValue(LadderBlock.FACING);
            if (facing.getAxis().isHorizontal()) {
                return facing;
            }
        }
        return null;
    }

    /** Pure bounds classifier (unit-testable without Minecraft Level). */
    @Nullable
    public static Direction wallNormalFromBounds(double minX, double maxX, double minZ, double maxZ) {
        boolean nearNorth = maxZ <= WALL_ATTACH_THRESH;
        boolean nearSouth = minZ >= 1.0 - WALL_ATTACH_THRESH;
        boolean nearWest = maxX <= WALL_ATTACH_THRESH;
        boolean nearEast = minX >= 1.0 - WALL_ATTACH_THRESH;
        int count = (nearNorth ? 1 : 0) + (nearSouth ? 1 : 0) + (nearWest ? 1 : 0) + (nearEast ? 1 : 0);
        if (count != 1) {
            return null;
        }
        if (nearNorth) return Direction.SOUTH; // attached to north wall (z=0) -> normal points south (+Z)
        if (nearSouth) return Direction.NORTH; // attached to south wall (z=1) -> normal points north (-Z)
        if (nearWest) return Direction.EAST;   // attached to west wall (x=0) -> normal points east (+X)
        return Direction.WEST;                 // attached to east wall (x=1) -> normal points west (-X)
    }
}
