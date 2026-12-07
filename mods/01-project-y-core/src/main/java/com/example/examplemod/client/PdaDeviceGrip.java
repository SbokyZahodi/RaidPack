package com.example.examplemod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

/** Support the lower back of the shell, leaving the glass in front of both cuffs. */
final class PdaDeviceGrip {
    private PdaDeviceGrip() { }

    static void apply(PoseStack pose, boolean right, boolean slim) {
        PdaDeviceMesh.Grip grip = PdaDeviceMesh.bundled().grip;
        float side = right ? 1 : -1;
        // Flat cuboid palms support the lower back pads. No wrap-around
        // fingers or independent hand animation are introduced.
        pose.translate(side * grip.x(), -PdaDeviceProjection.HALF_HEIGHT - grip.drop(), grip.z());
        pose.mulPose(Axis.ZP.rotationDegrees(side * grip.roll()));
        pose.mulPose(Axis.XP.rotationDegrees(grip.pitch()));
        // Keep hand size relative to the device. Cancelling the scene scale
        // made the cuffs disproportionately large at narrow aspect ratios.
        pose.scale(16, 16, 16);
        pose.translate(side * (slim ? .5F : 1) / 16, -9.4F / 16, 0);
    }
}
