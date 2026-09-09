package com.example.examplemod.ai.corpse.client;

import com.example.examplemod.ai.corpse.NpcCorpseEntity;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import java.util.Random;

/**
 * Player model that always poses as a collapsed body. The vanilla walk
 * animation still runs on top (a static corpse produces a near-zero pose),
 * then the limbs are draped into a settled position seeded per corpse.
 */
final class CorpsePlayerModel extends PlayerModel<NpcCorpseEntity> {
    CorpsePlayerModel(ModelPart root) {
        super(root, false);
    }

    @Override
    public void setupAnim(NpcCorpseEntity entity, float limbSwing, float limbSwingAmount,
                          float ageInTicks, float headYaw, float headPitch) {
        super.setupAnim(entity, limbSwing, limbSwingAmount, ageInTicks, headYaw, headPitch);
        Random random = new Random(entity.getSeed());
        boolean onBack = random.nextBoolean();
        float jitter = 0.25F;
        // Arms fall outward instead of hanging down along the body.
        rightArm.xRot = -0.45F + (random.nextFloat() - 0.5F) * jitter;
        leftArm.xRot = -0.35F + (random.nextFloat() - 0.5F) * jitter;
        rightArm.zRot = -(0.55F + random.nextFloat() * 0.4F);
        leftArm.zRot = 0.55F + random.nextFloat() * 0.4F;
        // Legs keep a slight bend and asymmetric split.
        rightLeg.xRot = 0.25F + (random.nextFloat() - 0.5F) * jitter;
        leftLeg.xRot = -0.15F + (random.nextFloat() - 0.5F) * jitter;
        rightLeg.zRot = -0.08F;
        leftLeg.zRot = 0.08F;
        head.xRot = (onBack ? -0.45F : 0.45F) + (random.nextFloat() - 0.5F) * 0.3F;
        head.yRot = (random.nextFloat() - 0.5F) * 0.7F;
        // Clothing layers mirror the limbs; vanilla copies them before these edits.
        leftSleeve.copyFrom(leftArm);
        rightSleeve.copyFrom(rightArm);
        leftPants.copyFrom(leftLeg);
        rightPants.copyFrom(rightLeg);
        jacket.copyFrom(body);
    }
}
