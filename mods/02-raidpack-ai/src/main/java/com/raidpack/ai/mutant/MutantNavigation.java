package com.raidpack.ai.mutant;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.phys.Vec3;

public final class MutantNavigation extends GroundPathNavigation {
    public MutantNavigation(Mob mob, Level level) { super(mob, level); }

    @Override
    protected PathFinder createPathFinder(int maxVisitedNodes) {
        this.nodeEvaluator = new MutantNodeEvaluator();
        this.nodeEvaluator.setCanPassDoors(true);
        this.nodeEvaluator.setCanFloat(true);
        return new PathFinder(this.nodeEvaluator, maxVisitedNodes);
    }

    @Override
    public boolean moveTo(Path newPath, double speed) {
        boolean accepted = super.moveTo(newPath, speed);
        if (accepted) skipPassedNodes();
        return accepted;
    }

    @Override
    protected void followThePath() {
        skipPassedNodes();
        if (!isDone()) super.followThePath();
    }

    private void skipPassedNodes() {
        for (int step = 0; step < 3 && this.path != null && !this.path.isDone(); step++) {
            Vec3 waypoint = this.path.getNextEntityPos(this.mob);
            double waypointY = getGroundY(waypoint);
            // Path steers to node + floor(width + 1) / 2, while vanilla's arrival
            // check uses node + (width + 1) / 2. Test the actual steering point
            // first, then also advance past a node already behind the body along
            // the curr -> next segment so fresh repaths never trigger backtracking.
            if (MutantLocomotion.waypointReached(this.mob.getX() - waypoint.x,
                    this.mob.getY() - waypointY, this.mob.getZ() - waypoint.z,
                    this.mob.getBbWidth())) {
                this.path.advance();
                continue;
            }
            int index = this.path.getNextNodeIndex();
            if (index + 1 >= this.path.getNodeCount()) break;
            Vec3 next = this.path.getEntityPosAtNode(this.mob, index + 1);
            double nextY = getGroundY(next);
            double maxStep = this.mob.getStepHeight() + 0.1D;
            if (Math.abs(waypointY - this.mob.getY()) <= maxStep
                    && Math.abs(nextY - this.mob.getY()) <= maxStep
                    && MutantLocomotion.nodePassed(this.mob.getX(), this.mob.getZ(),
                            waypoint.x, waypoint.z, next.x, next.z, this.mob.getBbWidth())) {
                this.path.advance();
                continue;
            }
            break;
        }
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
