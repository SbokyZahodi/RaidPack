package com.example.examplemod.ai.compat.tacznpcs.client;

import com.example.examplemod.ai.ambient.NpcPose;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;

/** Standard skin mesh and armor rig, with relaxed clips instead of the gun animator. */
public final class AmbientNpcModel extends PlayerModel<AutoGunOperator> {
    public AmbientNpcModel(ModelPart root, boolean slim) { super(root, slim); }

    @Override public void setupAnim(AutoGunOperator npc, float stride, float movement,
                                    float time, float yaw, float pitch) {
        rightArmPose = leftArmPose = ArmPose.EMPTY;
        super.setupAnim(npc, stride, movement, time, yaw, pitch);
        // Model instances are shared: reset every pivot/rotation before applying this NPC's frame.
        body.setPos(0, 0, 0); body.setRotation(0, 0, 0);
        head.setPos(0, 0, 0);
        rightArm.y = leftArm.y = 2;
        rightArm.z = leftArm.z = 0;
        rightLeg.setPos(-1.9F, 12, 0); leftLeg.setPos(1.9F, 12, 0);
        NpcPose.Frame frame = NpcActivityClient.pose(npc, time, stride, movement);
        ModelPart[] parts = { body, head, rightArm, leftArm, rightLeg, leftLeg };
        for (int i = 0; i < parts.length; i++) {
            ModelPart part = parts[i];
            part.y += frame.height();
            if (i == 1) {
                part.xRot += frame.angles()[3]; // Keep server look direction for conversation/fire.
            } else part.setRotation(frame.angles()[i * 3], frame.angles()[i * 3 + 1], frame.angles()[i * 3 + 2]);
        }
        hat.copyFrom(head); jacket.copyFrom(body);
        rightSleeve.copyFrom(rightArm); leftSleeve.copyFrom(leftArm);
        rightPants.copyFrom(rightLeg); leftPants.copyFrom(leftLeg);
    }
}
