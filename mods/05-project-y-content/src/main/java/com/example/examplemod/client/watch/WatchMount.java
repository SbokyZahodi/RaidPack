package com.example.examplemod.client.watch;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelPart;

/** Attachment in the rendered left forearm's local space, shared by both camera views. */
public final class WatchMount {
    public static final float CASE_SCALE = .65F;

    private WatchMount() { }

    public static void apply(PoseStack pose, ModelPart arm, boolean slim) {
        // Use the final limb pivot, rotation and scale, including vanilla idle roll and animation layers.
        arm.translateAndRotate(pose);
        pose.translate((slim ? .5F : 1F) / 16F, 8F / 16F, 0);
    }

    public static void applyArmor(PoseStack pose, ModelPart arm, ArmorWristMount mount) {
        arm.translateAndRotate(pose);
        // The imported armor is authored in player space; its renderer subtracts the left shoulder pivot.
        pose.translate(mount.x() - 5F / 16F, mount.y() - 2F / 16F, mount.z());
    }
}
