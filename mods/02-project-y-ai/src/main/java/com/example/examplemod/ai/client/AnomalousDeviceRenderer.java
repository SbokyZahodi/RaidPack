package com.example.examplemod.ai.client;

import com.example.examplemod.ai.events.AnomalousDeviceEntity;
import com.example.examplemod.ai.events.AnomalousEventContent;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;

/** Grounded industrial apparatus and an animated airborne tear with streams of energy. */
public final class AnomalousDeviceRenderer extends EntityRenderer<AnomalousDeviceEntity> {
    private static final ResourceLocation METAL = new ResourceLocation("minecraft", "textures/block/iron_block.png");
    private static final ResourceLocation DARK = new ResourceLocation("minecraft", "textures/block/black_concrete.png");
    private static final ResourceLocation ENERGY = new ResourceLocation("minecraft", "textures/block/white_concrete.png");
    private ItemStack caseStack, unstableStack;
    public AnomalousDeviceRenderer(EntityRendererProvider.Context context) { super(context); shadowRadius = .65F; }
    @Override public void render(AnomalousDeviceEntity entity, float yaw, float partial,
                                 PoseStack pose, MultiBufferSource buffers, int light) {
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(entity.getYRot()));
        if (entity.mode() != AnomalousDeviceEntity.INSTALLATION) {
            if (caseStack == null) caseStack = new ItemStack(AnomalousEventContent.ARTEFACT_CASE.get());
            if (unstableStack == null) unstableStack = new ItemStack(AnomalousEventContent.UNSTABLE_CASE.get());
            pose.translate(0, .45, 0); pose.scale(1.6F, 1.6F, 1.6F);
            Minecraft.getInstance().getItemRenderer().renderStatic(
                    entity.mode() == AnomalousDeviceEntity.UNSTABLE ? unstableStack : caseStack,
                    ItemDisplayContext.FIXED, light, OverlayTexture.NO_OVERLAY, pose, buffers, entity.level(), entity.getId());
        } else {
            box(pose, buffers, DARK, -.65F, 0, -.5F, .65F, .18F, .5F, light, 0xff555b60);
            box(pose, buffers, METAL, -.48F, .18F, -.36F, .48F, .8F, .36F, light, 0xff8b9697);
            box(pose, buffers, DARK, -.38F, .68F, -.42F, .38F, 1.05F, -.2F, light, 0xff444b50);
            box(pose, buffers, ENERGY, -.27F, .79F, -.435F, .27F, .96F, -.425F, LightTexture.FULL_BRIGHT,
                    entity.progress() == 100 ? 0xff83d8a6 : 0xffd6a258);
            for (int side : new int[]{-1, 1}) {
                float x = side * .68F;
                box(pose, buffers, DARK, x - .07F, .18F, -.08F, x + .07F, 1.5F, .08F, light, 0xff697278);
                box(pose, buffers, ENERGY, x - .04F, 1.25F, -.05F, x + .04F, 1.7F, .05F,
                        LightTexture.FULL_BRIGHT, 0xff81cbe4);
            }
            if (entity.progress() < 100) {
                float time = entity.tickCount + partial;
                pose.translate(0, 3.2, 0);
                pose.mulPose(Axis.YP.rotationDegrees(time * .35F));
                float pulse = 1 + .06F * (float) Math.sin(time * .12F);
                pose.scale(pulse, pulse, pulse);
                box(pose, buffers, DARK, -.065F, -1.1F, -.05F, .065F, 1.1F, .05F, LightTexture.FULL_BRIGHT, 0xff070c18);
                for (int i = 0; i < 18; i++) {
                    float y = -1.1F + i * .13F;
                    float width = .05F + .27F * (float) Math.sin(Math.PI * (i + .5) / 18)
                            + .035F * (float) Math.sin(time * .18F + i * 1.7F);
                    float offset = .07F * (float) Math.sin(i * 2.3F + time * .04F);
                    box(pose, buffers, DARK, offset - width, y, -.04F, offset + width, y + .14F, .04F,
                            LightTexture.FULL_BRIGHT, 0xff050b16);
                    box(pose, buffers, ENERGY, offset - width - .025F, y, -.05F, offset - width, y + .14F, .05F,
                            LightTexture.FULL_BRIGHT, 0xff85deff);
                    box(pose, buffers, ENERGY, offset + width, y, -.05F, offset + width + .025F, y + .14F, .05F,
                            LightTexture.FULL_BRIGHT, 0xff85deff);
                }
                for (int i = 0; i < 10; i++) {
                    pose.pushPose(); pose.mulPose(Axis.YP.rotationDegrees(i * 36 + time));
                    float fall = (time * .018F + i * .17F) % 1;
                    box(pose, buffers, ENERGY, .35F + fall * .5F, -.2F - fall * 1.6F, -.015F,
                            .38F + fall * .5F, -.12F - fall * 1.6F, .015F, LightTexture.FULL_BRIGHT, 0xff70bfe8);
                    pose.popPose();
                }
            }
        }
        pose.popPose();
        super.render(entity, yaw, partial, pose, buffers, light);
    }
    private static void box(PoseStack stack, MultiBufferSource buffers, ResourceLocation texture,
                            float x, float y, float z, float X, float Y, float Z, int light, int color) {
        var mesh = buffers.getBuffer(RenderType.entityCutoutNoCull(texture));
        var pose = stack.last();
        face(mesh, pose, x,y,z, X,y,z, X,Y,z, x,Y,z, 0,0,-1,light,color);
        face(mesh, pose, X,y,Z, x,y,Z, x,Y,Z, X,Y,Z, 0,0,1,light,color);
        face(mesh, pose, x,y,Z, x,y,z, x,Y,z, x,Y,Z, -1,0,0,light,color);
        face(mesh, pose, X,y,z, X,y,Z, X,Y,Z, X,Y,z, 1,0,0,light,color);
        face(mesh, pose, x,Y,z, X,Y,z, X,Y,Z, x,Y,Z, 0,1,0,light,color);
        face(mesh, pose, x,y,Z, X,y,Z, X,y,z, x,y,z, 0,-1,0,light,color);
    }
    private static void face(VertexConsumer mesh, PoseStack.Pose pose,
                             float x0,float y0,float z0,float x1,float y1,float z1,
                             float x2,float y2,float z2,float x3,float y3,float z3,
                             float nx, float ny, float nz, int light, int color) {
        vertex(mesh,pose,x0,y0,z0,0,1,nx,ny,nz,light,color);
        vertex(mesh,pose,x1,y1,z1,1,1,nx,ny,nz,light,color);
        vertex(mesh,pose,x2,y2,z2,1,0,nx,ny,nz,light,color);
        vertex(mesh,pose,x3,y3,z3,0,0,nx,ny,nz,light,color);
    }
    private static void vertex(VertexConsumer mesh, PoseStack.Pose pose, float x, float y, float z,
                                float u, float v, float nx, float ny, float nz, int light, int color) {
        mesh.vertex(pose.pose(), x,y,z)
                .color(color >> 16 & 255, color >> 8 & 255, color & 255, 255).uv(u,v)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(pose.normal(), nx, ny, nz).endVertex();
    }
    @Override public boolean shouldRender(AnomalousDeviceEntity entity, net.minecraft.client.renderer.culling.Frustum frustum,
                                          double x, double y, double z) {
        return entity.shouldRender(x, y, z) && frustum.isVisible(entity.getBoundingBox().inflate(1, 4, 1));
    }
    @Override public ResourceLocation getTextureLocation(AnomalousDeviceEntity entity) { return METAL; }
}
