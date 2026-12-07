package com.example.examplemod.ai.client;

import com.example.examplemod.ai.LootBackpackEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Quaternionf;

/** Bounded analytical VFX, evaluated from synchronized world ticks rather than render-frame state. */
final class EventSceneEffects {
    private static final ResourceLocation DUST=EventEquipmentMesh.texture("dust");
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
