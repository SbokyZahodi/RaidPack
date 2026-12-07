package com.example.examplemod.ai.compat.tacznpcs.client;

import com.example.examplemod.ai.ambient.NpcPose;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import org.joml.Quaternionf;
import org.joml.Vector3f;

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
        rightArm.x = rightArm.getInitialPose().x;
        leftArm.x = leftArm.getInitialPose().x;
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
                part.zRot = frame.angles()[5];
            } else part.setRotation(frame.angles()[i * 3], frame.angles()[i * 3 + 1], frame.angles()[i * 3 + 2]);
        }
        if (frame.torsoFollow() > 0) {
            // Rotate around the hips. The neck and shoulders are siblings of the body
            // in PlayerModel, so they need the same change in pivot as their sockets.
            var torso = new Quaternionf().rotationZYX(body.zRot, body.yRot, body.xRot);
            var offset = new Vector3f();
            followTorso(body, torso, offset, frame);
            followTorso(head, torso, offset, frame);
            followTorso(rightArm, torso, offset, frame);
            followTorso(leftArm, torso, offset, frame);
            rightLeg.x += frame.hipShift();
            leftLeg.x += frame.hipShift();
            rightLeg.y += frame.rightLegOffset();
            leftLeg.y += frame.leftLegOffset();
        }
        hat.copyFrom(head); jacket.copyFrom(body);
        rightSleeve.copyFrom(rightArm); leftSleeve.copyFrom(leftArm);
        rightPants.copyFrom(rightLeg); leftPants.copyFrom(leftLeg);
    }

    private static void followTorso(ModelPart part, Quaternionf torso, Vector3f offset, NpcPose.Frame frame) {
        float hipY = NpcPose.LEG_LENGTH + frame.height();
        offset.set(part.x, part.y - hipY, part.z);
        torso.transform(offset).add(0, hipY, 0);
        float weight = frame.torsoFollow();
        part.x += (offset.x - part.x) * weight + frame.hipShift();
        part.y += (offset.y - part.y) * weight;
        part.z += (offset.z - part.z) * weight;
    }
}
