package com.example.examplemod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

/** Support the lower back of the shell, leaving the glass in front of both cuffs. */
final class PdaDeviceGrip {
    private PdaDeviceGrip() { }

    static void apply(PoseStack pose, boolean right, boolean slim) {
        float side = right ? 1 : -1;
        pose.translate(side * 6.9F, -PdaDeviceProjection.HALF_HEIGHT - 1.55F, -2.1F);
        pose.mulPose(Axis.ZP.rotationDegrees(side * 19));
        pose.mulPose(Axis.XP.rotationDegrees(-30));
        // Keep hand size relative to the device. Cancelling the scene scale
        // made the cuffs disproportionately large at narrow aspect ratios.
        pose.scale(16, 16, 16);
        pose.translate(side * (slim ? .5F : 1) / 16, -9.4F / 16, 0);
    }
}
