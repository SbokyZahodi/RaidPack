package com.raidpack.ai.client;

import com.raidpack.ai.LootBackpackEntity;
import com.raidpack.ai.events.AnomalousDeviceEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Quaternionf;

/** Bounded analytical VFX, evaluated from synchronized world ticks rather than render-frame state. */
final class EventSceneEffects {
    private static final ResourceLocation DUST=EventEquipmentMesh.texture("dust");
    private static final ResourceLocation CORONA=EventEquipmentMesh.texture("corona");
    private EventSceneEffects() { }

    static void cargo(LootBackpackEntity crate,float partial,PoseStack poses,MultiBufferSource buffers,int light) {
        float age=crate.airdropLandedAge(partial);
        if (age<0) return;
        Quaternionf camera=Minecraft.getInstance().getEntityRenderDispatcher().cameraOrientation();
        if(age<30) for(int i=0;i<12;i++) {
            double a=i*Math.PI/6; float r=.35F+age*.055F;
            int alpha=(int)((1-age/30)*55);
            billboard(poses,buffers,camera,DUST,(float)Math.cos(a)*r,.08F+age*.004F,
                    (float)Math.sin(a)*r,.18F+age*.014F,alpha<<24|0x8e8776,light,false);
        }
    }

    /** Physical LED beacon flash on the abandoned AS-4M antenna tip, synchronized to the 3s ELT chirp. */
    static void scannerBeacon(AnomalousDeviceEntity entity, float partial, PoseStack poses, MultiBufferSource buffers) {
        float cycle = (entity.tickCount + partial) % 60.0F;
        float pulse = 0.0F;
        if (cycle < 3.6F) {
            pulse = (float) Math.sin((cycle / 3.6F) * Math.PI);
        } else if (cycle >= 4.4F && cycle < 8.0F) {
            pulse = (float) Math.sin(((cycle - 4.4F) / 3.6F) * Math.PI) * 0.9F;
        }
        Quaternionf camera = Minecraft.getInstance().getEntityRenderDispatcher().cameraOrientation();
        poses.pushPose();
        poses.translate(0.1093F, 0.4570F, 0.0469F);
        poses.mulPose(Axis.YP.rotationDegrees(-entity.getYRot()));
        if (pulse > 0.02F) {
            int haloAlpha = Math.max(1, Math.min(255, (int) (pulse * 110.0F)));
            int coreAlpha = Math.max(1, Math.min(255, (int) (pulse * 235.0F)));
            billboard(poses, buffers, camera, CORONA, 0, 0, 0,
                    0.075F + pulse * 0.075F, (haloAlpha << 24) | 0xE84B24, LightTexture.FULL_BRIGHT, true);
            billboard(poses, buffers, camera, CORONA, 0, 0, 0,
                    0.032F + pulse * 0.024F, (coreAlpha << 24) | 0xFF9C5E, LightTexture.FULL_BRIGHT, true);
        } else {
            billboard(poses, buffers, camera, CORONA, 0, 0, 0,
                    0.026F, 0x36D95A2B, LightTexture.FULL_BRIGHT, true);
        }
        poses.popPose();
    }

    static void billboard(PoseStack poses,MultiBufferSource buffers,Quaternionf camera,ResourceLocation texture,
                          float x,float y,float z,float radius,int color,int light,boolean emissive) {
        poses.pushPose(); poses.translate(x,y,z); poses.mulPose(camera);
        var out=buffers.getBuffer(emissive?RenderType.entityTranslucentEmissive(texture):RenderType.entityTranslucent(texture));
        var p=poses.last();
        EventEquipmentMesh.vertex(out,p,-radius,-radius,0,0,1,color,light,0,0,1);
        EventEquipmentMesh.vertex(out,p,radius,-radius,0,1,1,color,light,0,0,1);
        EventEquipmentMesh.vertex(out,p,radius,radius,0,1,0,color,light,0,0,1);
        EventEquipmentMesh.vertex(out,p,-radius,radius,0,0,0,color,light,0,0,1);
        poses.popPose();
    }
}
