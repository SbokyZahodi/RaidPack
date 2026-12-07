package com.example.examplemod.compat.tacz;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.compat.oculus.OculusCompat;
import org.joml.Quaternionf;

/** Runtime helpers for TaCZ bone transforms and shader shadow LOD selection. */
public final class TaczRenderPerf {
    private TaczRenderPerf() { }

    /** Equivalent to BedrockPart.translateAndRotateAndScale, skipping identity operations
     * and avoiding per-axis Quaternionf allocations. */
    public static void transformPart(BedrockPart part, PoseStack pose) {
        if (part.offsetX != 0.0F || part.offsetY != 0.0F || part.offsetZ != 0.0F) {
            pose.translate(part.offsetX, part.offsetY, part.offsetZ);
        }
        if (part.x != 0.0F || part.y != 0.0F || part.z != 0.0F) {
            pose.translate(part.x / 16.0F, part.y / 16.0F, part.z / 16.0F);
        }
        float zr = part.zRot, yr = part.yRot, xr = part.xRot;
        if (zr != 0.0F || yr != 0.0F || xr != 0.0F) {
            PoseStack.Pose last = pose.last();
            if (zr != 0.0F) {
                last.pose().rotateZ(zr);
                last.normal().rotateZ(zr);
            }
            if (yr != 0.0F) {
                last.pose().rotateY(yr);
                last.normal().rotateY(yr);
            }
            if (xr != 0.0F) {
                last.pose().rotateX(xr);
                last.normal().rotateX(xr);
            }
        }
        Quaternionf q = part.additionalQuaternion;
        if (q != null && (q.x != 0.0F || q.y != 0.0F || q.z != 0.0F || q.w != 1.0F)) {
            pose.mulPose(q);
        }
        if (part.xScale != 1.0F || part.yScale != 1.0F || part.zScale != 1.0F) {
            pose.scale(part.xScale, part.yScale, part.zScale);
        }
    }

    /** True while Oculus/Iris is rendering the sun/moon shadow map pass. */
    public static boolean isShadowPass() {
        return OculusCompat.isRenderShadow();
    }
}
