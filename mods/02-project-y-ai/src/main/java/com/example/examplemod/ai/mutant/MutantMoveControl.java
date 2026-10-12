package com.example.examplemod.ai.mutant;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class MutantMoveControl extends MoveControl {
    public MutantMoveControl(Mob mob) { super(mob); }

    @Override
    public void tick() {
        if (this.operation != Operation.MOVE_TO) {
            super.tick();
            return;
        }
        this.operation = Operation.WAIT;
        double dx = this.wantedX - this.mob.getX();
        double dz = this.wantedZ - this.mob.getZ();
        double dy = this.wantedY - this.mob.getY();
        if (dx * dx + dy * dy + dz * dz < MIN_SPEED_SQR) {
            this.mob.setZza(0.0F);
            return;
        }
        float yaw = (float) (Mth.atan2(dz, dx) * (180.0F / Math.PI)) - 90.0F;
        MutantLocomotion.Gait gait = gait();
        this.mob.setYRot(MutantLocomotion.steerYaw(this.mob.getYRot(), yaw, gait.turnDegrees(), gait.ease()));
        this.mob.setSpeed((float) (this.speedModifier * this.mob.getAttributeValue(Attributes.MOVEMENT_SPEED)));
        BlockPos pos = this.mob.blockPosition();
        BlockState state = this.mob.level().getBlockState(pos);
        VoxelShape shape = state.getCollisionShape(this.mob.level(), pos);
        boolean embedded = !shape.isEmpty()
                && this.mob.getY() < shape.max(Direction.Axis.Y) + pos.getY()
                && !state.is(BlockTags.DOORS)
                && !state.is(BlockTags.FENCES);
        if (MutantSlopeRules.jump(dy, dx * dx + dz * dz, this.mob.getStepHeight(), this.mob.getBbWidth(),
                embedded, embedded && FramedGround.partial(this.mob.level(), pos))) {
            this.mob.getJumpControl().jump();
            this.operation = Operation.JUMPING;
        }
    }

    private MutantLocomotion.Gait gait() {
        if (this.mob instanceof MutantEntity mutant) {
            return MutantLocomotion.gait(MutantContent.kind(mutant.getType()).id());
        }
        return MutantLocomotion.gait("");
    }
}
