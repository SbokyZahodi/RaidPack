package com.example.examplemod.ai.mutant;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

public final class FramedSlopeBody {
    private FramedSlopeBody() { }

    public static void stick(LivingEntity entity) {
        double vertical = entity.getDeltaMovement().y;
        if (vertical > 0.08D || vertical < -0.08D) return;
        BlockPos feet = BlockPos.containing(entity.getX(), entity.getY(), entity.getZ());
        BlockPos support = FramedGround.partial(entity.level(), feet) ? feet
                : FramedGround.partial(entity.level(), feet.below()) ? feet.below() : null;
        if (support == null || !FramedGround.standable(entity.level(), support)) return;
        double surface = FramedGround.surface(entity.level(), support, entity.getX(), entity.getZ());
        double gap = entity.getY() - surface;
        if (gap <= 0.04D || gap > 1.05D) return;
        entity.setPos(entity.getX(), surface, entity.getZ());
        Vec3 motion = entity.getDeltaMovement();
        entity.setDeltaMovement(motion.x, 0, motion.z);
        entity.setOnGround(true);
        entity.resetFallDistance();
    }
}
