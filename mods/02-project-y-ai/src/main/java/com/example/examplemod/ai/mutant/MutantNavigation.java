package com.example.examplemod.ai.mutant;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.phys.Vec3;

public final class MutantNavigation extends GroundPathNavigation {
    public MutantNavigation(Mob mob, Level level) { super(mob, level); }

    @Override
    protected PathFinder createPathFinder(int maxVisitedNodes) {
        this.nodeEvaluator = new MutantNodeEvaluator();
        this.nodeEvaluator.setCanPassDoors(true);
        return new PathFinder(this.nodeEvaluator, maxVisitedNodes);
    }

    @Override
    protected double getGroundY(Vec3 pos) {
        BlockPos feet = BlockPos.containing(pos);
        if (FramedGround.partial(this.level, feet)) return FramedGround.surface(this.level, feet, pos.x, pos.z);
        BlockPos below = feet.below();
        if (FramedGround.partial(this.level, below)) return FramedGround.surface(this.level, below, pos.x, pos.z);
        return super.getGroundY(pos);
    }
}
