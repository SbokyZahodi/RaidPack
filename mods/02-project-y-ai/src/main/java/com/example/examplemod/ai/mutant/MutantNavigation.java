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
    protected void followThePath() {
        if (this.path != null && !this.path.isDone()) {
            Vec3 waypoint = this.path.getNextEntityPos(this.mob);
            // Path steers to node + floor(width + 1) / 2, while vanilla's arrival
            // check uses node + (width + 1) / 2. A .75-wide operator approaching
            // the .5 centre from below must therefore reach it exactly. Our eased
            // controller stops a few centimetres short and never leaves node 0.
            // Test the actual steering point first; retain vanilla corner cutting
            // and stuck detection for the remaining route.
            if (MutantLocomotion.waypointReached(this.mob.getX() - waypoint.x,
                    this.mob.getY() - getGroundY(waypoint), this.mob.getZ() - waypoint.z,
                    this.mob.getBbWidth())) {
                this.path.advance();
            }
        }
        if (!isDone()) super.followThePath();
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
