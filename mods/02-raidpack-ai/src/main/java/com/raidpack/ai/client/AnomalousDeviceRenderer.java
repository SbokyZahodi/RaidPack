package com.raidpack.ai.client;

import com.raidpack.ai.events.AnomalousDeviceEntity;
import com.raidpack.ai.events.AnomalousEventContent;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/** Authored field stabilizer and recessed live instruments. */
public final class AnomalousDeviceRenderer extends EntityRenderer<AnomalousDeviceEntity> {
    private static final double MAIN_FAR_SQR = 96 * 96;
    private static final double CASE_FAR_SQR = 64 * 64;
    private static final double SHADOW_FAR_SQR = 36 * 36;
    private ItemStack caseStack, unstableStack, scannerStack;
    public AnomalousDeviceRenderer(EntityRendererProvider.Context context) { super(context); shadowRadius=.72F; }

    private static double distSqr(AnomalousDeviceEntity entity) {
        try {
            var at = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            double dx = entity.getX() - at.x, dy = entity.getY() - at.y, dz = entity.getZ() - at.z;
            return dx * dx + dy * dy + dz * dz;
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    @Override public void render(AnomalousDeviceEntity entity,float yaw,float partial,
                                 PoseStack poses,MultiBufferSource buffers,int light) {
        boolean shadowPass = com.raidpack.compat.oculus.ShadowPassState.active();
        double distSqr = distSqr(entity);
        boolean installation = entity.mode() == AnomalousDeviceEntity.INSTALLATION;
        if (!installation) {
            // Small ground artefact cases do not need shadow-map passes or far rendering.
            if (shadowPass || distSqr > CASE_FAR_SQR) return;
        } else {
            if (distSqr > (shadowPass ? SHADOW_FAR_SQR : MAIN_FAR_SQR)) return;
        }
        poses.pushPose(); poses.mulPose(Axis.YP.rotationDegrees(entity.getYRot()));
        if(!installation) {
            if (entity.mode() == AnomalousDeviceEntity.SCANNER) {
                if (scannerStack == null) scannerStack = new ItemStack(AnomalousEventContent.SCANNER.get());
                poses.translate(0, 0.56, 0);
                poses.scale(1.32F, 1.32F, 1.32F);
                var items = Minecraft.getInstance().getItemRenderer();
                var model = items.getModel(scannerStack, entity.level(), null, entity.getId());
                if (!com.raidpack.compat.render.BakedModelPacket.render(model, scannerStack, ItemDisplayContext.FIXED, false,
                        poses, buffers, light, OverlayTexture.NO_OVERLAY)) {
                    items.renderStatic(scannerStack, ItemDisplayContext.FIXED, light, OverlayTexture.NO_OVERLAY,
                            poses, buffers, entity.level(), entity.getId());
                }
                EventSceneEffects.scannerBeacon(entity, partial, poses, buffers);
            } else {
                if(caseStack==null) caseStack=new ItemStack(AnomalousEventContent.ARTEFACT_CASE.get());
                if(unstableStack==null) unstableStack=new ItemStack(AnomalousEventContent.UNSTABLE_CASE.get());
                ItemStack stack = entity.mode()==AnomalousDeviceEntity.UNSTABLE?unstableStack:caseStack;
                poses.translate(0,.65,0); poses.scale(1.6F,1.6F,1.6F);
                var items = Minecraft.getInstance().getItemRenderer();
                var model = items.getModel(stack, entity.level(), null, entity.getId());
                if (!com.raidpack.compat.render.BakedModelPacket.render(model, stack, ItemDisplayContext.FIXED, false,
                        poses, buffers, light, OverlayTexture.NO_OVERLAY)) {
                    items.renderStatic(stack, ItemDisplayContext.FIXED, light, OverlayTexture.NO_OVERLAY,
                            poses, buffers, entity.level(), entity.getId());
                }
            }
        } else {
            EventEquipmentMesh.render("rift_stabilizer",poses,buffers,light);
            if (!shadowPass) {
                EventEquipmentMesh.panelTile(poses,buffers,-.445F,1.075F,-.469F,.51F,.24F,
                        0xffd2d8cd,LightTexture.FULL_BRIGHT,6);
                // The screen lives on the physical panel: a live progress track and restrained status lamps.
                int status=entity.destroyed()?0xff8a2c24:entity.progress()>=100?0xff8caa85:entity.running()?0xffb9a165:0xff5a7568;
                EventEquipmentMesh.panel(poses,buffers,-.425F,1.095F,-.471F,.47F,.016F,0xff1e302c,LightTexture.FULL_BRIGHT);
                if(!entity.destroyed() && entity.progress()>0) EventEquipmentMesh.panel(poses,buffers,.043F-.466F*entity.progress()/100,1.097F,-.472F,
                        .466F*entity.progress()/100,.012F,status,LightTexture.FULL_BRIGHT);
                EventEquipmentMesh.panel(poses,buffers,.411F,1.429F,-.171F,.038F,.032F,status,LightTexture.FULL_BRIGHT);
                if(entity.running()) {
                    float sweep=(float)Math.sin(entity.runningAge(partial)*.075)*.5F+.5F;
                    EventEquipmentMesh.panel(poses,buffers,-.423F+sweep*.445F,1.155F,-.471F,
                            .018F,.13F,0xff4b6658,LightTexture.FULL_BRIGHT);
                }
            }
        }
        poses.popPose();
        super.render(entity,yaw,partial,poses,buffers,light);
    }
    @Override public boolean shouldRender(AnomalousDeviceEntity entity,net.minecraft.client.renderer.culling.Frustum frustum,
                                          double x,double y,double z) {
        return entity.shouldRender(x,y,z) && frustum.isVisible(entity.getBoundingBox().inflate(3,9,3));
    }
    @Override public ResourceLocation getTextureLocation(AnomalousDeviceEntity entity) { return EventEquipmentMesh.ATLAS; }
}
