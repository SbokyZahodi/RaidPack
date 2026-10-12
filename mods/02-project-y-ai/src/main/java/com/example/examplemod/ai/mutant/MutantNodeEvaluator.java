package com.example.examplemod.ai.mutant;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

public final class MutantNodeEvaluator extends WalkNodeEvaluator {
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

    @Override
    public BlockPathTypes getBlockPathType(BlockGetter level, int x, int y, int z) {
        BlockPathTypes type = super.getBlockPathType(level, x, y, z);
        if (type != BlockPathTypes.BLOCKED) return type;
        return FramedGround.standable(level, this.cursor.set(x, y, z)) ? BlockPathTypes.WALKABLE : type;
    }

    @Override
    protected double getFloorLevel(BlockPos pos) {
        if (FramedGround.partial(this.level, pos)) {
            return FramedGround.surface(this.level, pos, pos.getX() + 0.5D, pos.getZ() + 0.5D);
        }
        return super.getFloorLevel(pos);
    }

    @Override
    public Node getStart() {
        Node start = super.getStart();
        BlockPos feet = this.mob.blockPosition();
        if (start != null && start.y > feet.getY() && FramedGround.partial(this.level, feet)) {
            Node lower = getStartNode(feet);
            if (lower != null && this.mob.getPathfindingMalus(lower.type) >= 0) return lower;
        }
        return start;
    }
}
