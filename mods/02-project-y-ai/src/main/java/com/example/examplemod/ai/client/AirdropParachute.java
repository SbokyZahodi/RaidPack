package com.example.examplemod.ai.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/** Small fabric dome and eight taut suspension lines; folds down after contact with the ground. */
final class AirdropParachute {
    private static final ResourceLocation FABRIC = new ResourceLocation("minecraft", "textures/block/white_wool.png");
    private AirdropParachute() {}
    static void render(PoseStack pose, MultiBufferSource buffers, int light, float inflation) {
        if (inflation <= .01F) return;
        VertexConsumer fabric = buffers.getBuffer(RenderType.entityCutoutNoCull(FABRIC));
        var transform = pose.last();
        for (int ring = 0; ring < 3; ring++) {
            float r0 = ring / 3F, r1 = (ring + 1) / 3F;
            for (int sector = 0; sector < 16; sector++) {
                double a0 = sector * Math.PI / 8, a1 = (sector + 1) * Math.PI / 8;
                vertex(fabric, transform, r0, a0, inflation, light);
                vertex(fabric, transform, r1, a0, inflation, light);
                vertex(fabric, transform, r1, a1, inflation, light);
                vertex(fabric, transform, r0, a1, inflation, light);
            }
        }
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        for (int i = 0; i < 8; i++) {
            double angle = i * Math.PI / 4;
            float x = (float) Math.cos(angle), z = (float) Math.sin(angle);
            float topX = x * 2.1F * inflation, topY = .4F + 2.7F * inflation, topZ = z * 2.1F * inflation;
            float bottomX = x * .32F, bottomZ = z * .32F;
            var normal = new org.joml.Vector3f(topX - bottomX, topY - .45F, topZ - bottomZ).normalize();
            lines.vertex(transform.pose(), bottomX, .45F, bottomZ).color(156, 151, 132, 255)
                    .normal(transform.normal(), normal.x, normal.y, normal.z).endVertex();
            lines.vertex(transform.pose(), topX, topY, topZ).color(156, 151, 132, 255)
                    .normal(transform.normal(), normal.x, normal.y, normal.z).endVertex();
        }
    }
    private static void vertex(VertexConsumer mesh, PoseStack.Pose pose, float radius, double angle,
                               float inflation, int light) {
        float x = (float) Math.cos(angle) * radius, z = (float) Math.sin(angle) * radius;
        float y = .4F + (3.6F - .9F * radius * radius) * inflation;
        float normalScale = (float) (1 / Math.sqrt(1 + radius * radius * .0625));
        mesh.vertex(pose.pose(), x * 2.1F * inflation, y, z * 2.1F * inflation)
                .color(206, 201, 178, 255).uv(.5F + x * .5F, .5F + z * .5F)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light)
                .normal(pose.normal(), x * .25F * normalScale, normalScale, z * .25F * normalScale).endVertex();
    }
}
