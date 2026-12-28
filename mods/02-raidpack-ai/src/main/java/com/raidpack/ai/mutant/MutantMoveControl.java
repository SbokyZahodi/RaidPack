package com.raidpack.ai.mutant;

import com.raidpack.ai.behavior.NpcBehaviorMode;
import com.raidpack.ai.behavior.NpcBrain;
import com.raidpack.ai.tactics.NpcCombatMovement;
import com.raidpack.ai.compat.tacznpcs.NpcCombatGoals;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class MutantMoveControl extends MoveControl {
    public MutantMoveControl(Mob mob) { super(mob); }

    @Override
    public void strafe(float forward, float sideways) {
        super.strafe(forward, sideways);
        // This controller also serves human operators. Vanilla strafing forces
        // quarter walking speed, making their combat push barely move.
        if (!(this.mob instanceof MutantEntity)) this.speedModifier = 0.9;
    }

    @Override
    public void tick() {
        if (this.mob instanceof MutantEntity mutant && mutant.isAttackMovementLocked()) {
            this.operation = Operation.WAIT;
            this.mob.setZza(0);
            this.mob.setXxa(0);
            return;
        }
        if (this.operation != Operation.MOVE_TO) {
            if (this.operation == Operation.WAIT && !(this.mob instanceof MutantEntity)) this.mob.setXxa(0);
            super.tick();
            return;
        }
        this.operation = Operation.WAIT;
        double dx = this.wantedX - this.mob.getX();
        double dz = this.wantedZ - this.mob.getZ();
        double dy = this.wantedY - this.mob.getY();
        if (dx * dx + dy * dy + dz * dz < MIN_SPEED_SQR) {
            this.mob.setZza(0.0F);
            this.mob.setXxa(0.0F);
            return;
        }
        var target = this.mob instanceof MutantEntity ? null : NpcCombatGoals.knownPosition(this.mob);
        float speed = (float) (this.speedModifier * this.mob.getAttributeValue(Attributes.MOVEMENT_SPEED));
        Path path = this.mob.getNavigation().getPath();
        boolean atFinalNode = path == null || path.isDone()
                || path.getNextNodeIndex() >= path.getNodeCount() - 1;
        if (target != null) {
            float yaw = (float) (Mth.atan2(target.z() - this.mob.getZ(), target.x() - this.mob.getX())
                    * (180.0F / Math.PI)) - 90.0F;
            this.mob.setYRot(rotlerp(this.mob.getYRot(), yaw, 30));
            float throttle = MutantLocomotion.combatThrottle(Math.hypot(dx, dz), atFinalNode);
            // Keep throttle linear on directional input rather than squaring it across setSpeed() and zza/xxa.
            this.mob.setSpeed(speed);
            var input = NpcCombatMovement.input(dx, dz, this.mob.getYRot());
            // Match normal path speed, including gun/armor modifiers, in the new heading.
            this.mob.setZza(input.forward() * speed * throttle);
            this.mob.setXxa(input.lateral() * speed * throttle);
        } else {
            float yaw = (float) (Mth.atan2(dz, dx) * (180.0F / Math.PI)) - 90.0F;
            MutantLocomotion.Gait gait = gait();
            boolean urgent;
            boolean closeCombat = false;
            if (this.mob instanceof MutantEntity mutant) {
                urgent = mutant.getTarget() != null || mutant.isFleeing() || mutant.isEscapingAnomaly();
                closeCombat = mutant.getTarget() != null && mutant.distanceToSqr(mutant.getTarget()) <= 64.0D;
            } else {
                NpcBehaviorMode mode = NpcBrain.mode(this.mob);
                urgent = mode == NpcBehaviorMode.COMBAT || mode == NpcBehaviorMode.INVESTIGATE;
            }
            float turnCap = closeCombat ? gait.turnDegrees() * 1.30F : gait.turnDegrees();
            float turnEase = closeCombat ? Math.min(0.70F, gait.ease() * 1.25F) : gait.ease();
            this.mob.setYRot(MutantLocomotion.steerYaw(this.mob.getYRot(), yaw, turnCap, turnEase));
            boolean finalNode = !urgent && atFinalNode;
            float approach = this.mob instanceof MutantEntity
                    ? (urgent
                            ? MutantLocomotion.combatApproachSpeed(this.mob.getYRot(), yaw, Math.hypot(dx, dz), finalNode)
                            : MutantLocomotion.approachSpeed(this.mob.getYRot(), yaw, Math.hypot(dx, dz), finalNode))
                    : MutantLocomotion.humanApproachSpeed(this.mob.getYRot(), yaw, Math.hypot(dx, dz), finalNode);
            if (this.mob instanceof MutantEntity) {
                // Keep speedModifier and approach linear on actual velocity instead of
                // squaring both via Mob.setSpeed() -> speed * zza.
                float base = (float) this.mob.getAttributeValue(Attributes.MOVEMENT_SPEED);
                float linear = (float) (this.speedModifier * approach);
                float zza = base * linear;
                if (zza > 1.0F) {
                    this.mob.setSpeed(base * zza);
                    this.mob.setZza(1.0F);
                } else {
                    this.mob.setSpeed(base);
                    this.mob.setZza(zza);
                }
                this.mob.setXxa(0.0F);
            } else {
                this.mob.setSpeed(speed);
                this.mob.setZza(speed * approach);
                this.mob.setXxa(0.0F);
            }
        }
        BlockPos pos = this.mob.blockPosition();
        BlockState state = this.mob.level().getBlockState(pos);
        VoxelShape shape = state.getCollisionShape(this.mob.level(), pos);
        boolean barrier = MutantNodeEvaluator.isThinBarrier(this.mob.level(), pos, state);
        boolean embedded = !shape.isEmpty()
                && this.mob.getY() < shape.max(Direction.Axis.Y) + pos.getY()
                && !state.is(BlockTags.DOORS)
                && !state.is(BlockTags.FENCES)
                && !state.is(BlockTags.WALLS)
                && !barrier;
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
        return MutantLocomotion.gait("human");
    }
}
