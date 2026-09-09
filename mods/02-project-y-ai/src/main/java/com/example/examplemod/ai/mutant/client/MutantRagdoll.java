package com.example.examplemod.ai.mutant.client;

import com.example.examplemod.ai.corpse.CorpseRig;
import com.example.examplemod.ai.corpse.MutantCorpseEntity;
import com.example.examplemod.ai.mutant.MutantContent;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import org.joml.AxisAngle4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Corpse presentation of a dead mutant.
 *
 * <p>The whole body flies, tumbles and settles as one rigid piece driven by
 * {@link CorpseRig}; the clamp height follows the body orientation, so an
 * upright body rests on its feet and tips over into the lying pose. On top
 * of that every limb slowly sags under gravity: a small rate-limited swing
 * away from the death pose, hard-capped so joints can never fold into
 * knots. Once the root falls asleep the pose is snapshotted and skinning
 * stops.</p>
 */
final class MutantRagdoll {
    private static final float DT = 1.0F / 20.0F;
    /** Limb sag speed in radians per tick. */
    private static final float DROOP_RATE = 0.035F;
    /** Hard limit of the total swing away from the death pose, in radians. */
    private static final float MAX_DEV = 0.7F;
    private static final Vector3f UP = new Vector3f(0.0F, 1.0F, 0.0F);

    private final MutantModel model;
    private final CorpseRig root;
    private final float scale;
    private final float centerY;
    private final float yaw;
    private final Vector3f[] localPos;
    private final Quaternionf[] target;
    private final Quaternionf[] local;
    private final Quaternionf[] prevLocal;
    private final Quaternionf[] interp;
    private final Vector3f[] anchors;
    private final AxisAngle4f delta = new AxisAngle4f();
    private final Quaternionf diff = new Quaternionf();
    private final Quaternionf conj = new Quaternionf();
    private final Quaternionf swing = new Quaternionf();
    private final Quaternionf combined = new Quaternionf();
    private final Vector3f tip = new Vector3f();
    private final Vector3f joint = new Vector3f();
    private final Vector3f dir = new Vector3f();
    private final Vector3f axis = new Vector3f();
    private final Vector3f renderCentre = new Vector3f();
    private final Quaternionf renderRot = new Quaternionf();
    private boolean asleep;
    private float[][] frozen;

    MutantRagdoll(MutantModel model, MutantCorpseEntity entity, MutantContent.Kind kind) {
        this.model = model;
        this.scale = kind.height() / model.heightSpan();
        this.centerY = (model.minY + model.maxY) * 0.5F;
        this.yaw = entity.getBodyYaw();
        int bones = model.bones();
        localPos = new Vector3f[bones];
        target = new Quaternionf[bones];
        local = new Quaternionf[bones];
        prevLocal = new Quaternionf[bones];
        interp = new Quaternionf[bones];
        anchors = new Vector3f[bones];
        for (int i = 0; i < bones; i++) {
            localPos[i] = new Vector3f();
            target[i] = new Quaternionf();
            local[i] = new Quaternionf();
            prevLocal[i] = new Quaternionf();
            interp[i] = new Quaternionf();
            anchors[i] = new Vector3f();
        }
        // The limp pose is the end of the death clip when the asset has one, else the idle frame.
        model.localsAt(model.hasClip("death") ? "death" : "idle", 3600.0F, false, localPos, target);
        for (int i = 0; i < bones; i++) {
            local[i].set(target[i]);
            prevLocal[i].set(local[i]);
        }
        float height = kind.height();
        root = new CorpseRig(entity.getX(), entity.getY() + centerY * scale, entity.getZ(),
                entity.getImpulseX(), entity.getImpulseY(), entity.getImpulseZ(),
                centerY * scale, height * 0.12F, entity.getSeed());
    }

    boolean asleep() {
        return asleep;
    }

    /** Advances the corpse by one client tick. */
    void tick(ClientLevel level) {
        if (asleep) {
            return;
        }
        root.tick(level);
        if (root.asleep()) {
            frozen = model.snapshot();
            asleep = true;
            return;
        }
        for (int i = 0; i < model.bones(); i++) {
            prevLocal[i].set(local[i]);
        }
        // Skinning fills the per-bone anchors and world rotations used by the sag step.
        model.skinWithLocals(localPos, local, anchors);
        for (int i = 1; i < model.bones(); i++) {
            int parent = model.parent(i);
            toWorld(anchors[i], tip);
            toWorld(anchors[parent], joint);
            dir.set(tip).sub(joint);
            if (dir.lengthSquared() < 1.0E-4F) continue;
            // Rotating around (dir x UP) lifts the tip; the sag uses the negative direction.
            axis.set(dir).cross(UP);
            if (axis.lengthSquared() < 1.0E-6F) continue;
            axis.normalize();
            conj.set(local[i]).conjugate();
            delta.set(diff.set(target[i]).mul(conj));
            if (delta.angle >= MAX_DEV) continue;
            float step = -DROOP_RATE * (1.0F - delta.angle / MAX_DEV);
            swing.rotationAxis(step, axis.x, axis.y, axis.z);
            // Swing the joint in world space: local' = parentWorld^-1 * swing * parentWorld * local.
            combined.set(model.worldRot[parent]).conjugate()
                    .mul(swing).mul(model.worldRot[parent]).mul(local[i]);
            local[i].set(combined);
            if (!Float.isFinite(local[i].x + local[i].w)) {
                local[i].set(target[i]); // a diverged joint snaps back to the death pose
            }
        }
    }

    private void toWorld(Vector3f modelPoint, Vector3f out) {
        out.set(modelPoint).mul(scale).rotate(root.rot).add(root.pos);
    }

    /** Applies the corpse transform and draws the sagging death pose. */
    void render(PoseStack pose, MultiBufferSource buffers, MutantCorpseEntity entity,
                float partial, int light, int overlay) {
        root.renderPos(partial, renderCentre);
        root.renderRot(partial, renderRot);
        pose.pushPose();
        pose.translate(renderCentre.x - entity.getX(), renderCentre.y - entity.getY(),
                renderCentre.z - entity.getZ());
        pose.mulPose(Axis.YP.rotationDegrees(-yaw));
        pose.mulPose(renderRot);
        pose.scale(scale, scale, scale);
        pose.translate(0.0F, -centerY, 0.0F);
        if (asleep) {
            model.restore(frozen);
        } else {
            for (int i = 0; i < model.bones(); i++) {
                interp[i].set(prevLocal[i]).nlerp(local[i], partial);
            }
            model.skinWithLocals(localPos, interp, null);
        }
        model.render(pose, buffers, light, overlay);
        pose.popPose();
    }
}
