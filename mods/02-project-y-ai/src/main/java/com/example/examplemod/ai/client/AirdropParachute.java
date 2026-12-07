package com.example.examplemod.ai.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;

/** Vented, sewn ripstop dome. Loss of pressure drapes it beside the load; ropes go slack. */
final class AirdropParachute {
    private AirdropParachute() { }
    static void render(PoseStack pose, MultiBufferSource buffers, int light, float inflation, float time) {
        VertexConsumer cloth=buffers.getBuffer(RenderType.entityCutoutNoCull(EventEquipmentMesh.ATLAS));
        var transform=pose.last();
        for (int ring=0; ring<8; ring++) {
            float r0=Math.max(.025F,ring/8F), r1=(ring+1)/8F;
            for (int sector=0; sector<48; sector++) {
                double a=sector*Math.PI/24, b=(sector+1)*Math.PI/24;
                int tint=sector%6<3?0xffd9d6c7:0xffc2c4af;
                vertex(cloth,transform,r0,a,inflation,time,light,tint);
                vertex(cloth,transform,r1,a,inflation,time,light,tint);
                vertex(cloth,transform,r1,b,inflation,time,light,tint);
                vertex(cloth,transform,r0,b,inflation,time,light,tint);
            }
        }
        VertexConsumer lines=buffers.getBuffer(RenderType.lines());
        for (int i=0;i<16;i++) {
            double a=i*Math.PI/8;
            float[] top=point(1,a,inflation,time);
            float bx=Math.cos(a)>=0?.43F:-.43F,bz=Math.sin(a)>=0?.4F:-.4F;
            for (int j=0;j<6;j++) {
                rope(lines,transform,bx,bz,top,j/6F,inflation);
                rope(lines,transform,bx,bz,top,(j+1)/6F,inflation);
            }
        }
    }
    private static void rope(VertexConsumer out,PoseStack.Pose pose,float bx,float bz,float[] top,float t,float inflation) {
        float y=1.04F+(top[1]-1.04F)*t;
        y=Math.max(.045F,y-(1-inflation)*.5F*(float)Math.sin(t*Math.PI));
        float x=bx+(top[0]-bx)*t,z=bz+(top[2]-bz)*t;
        float nx=top[0]-bx,ny=top[1]-1.04F-(1-inflation)*.5F*(float)Math.PI*(float)Math.cos(t*Math.PI),nz=top[2]-bz;
        float length=(float)Math.sqrt(nx*nx+ny*ny+nz*nz);
        out.vertex(pose.pose(),x,y,z).color(153,151,131,255)
                .normal(pose.normal(),nx/length,ny/length,nz/length).endVertex();
    }
    private static float[] point(float r,double a,float inflation,float time) {
        float flat=1-inflation;
        float x=(float)Math.cos(a)*r*2.45F*(.62F+.38F*inflation)+flat*2.55F;
        float z=(float)Math.sin(a)*r*2.45F*(.54F+.46F*inflation)+flat*.7F;
        float ripple=.045F*(float)Math.cos(a*24)*r*r;
        float flutter=.018F*(float)Math.sin(a*8+time*.16)*r*r*inflation;
        float y=(.07F+.08F*(float)Math.sin(a*5+r*12))*flat
                +(4.9F-1.05F*r*r+ripple+flutter)*inflation;
        return new float[]{x,Math.max(.025F,y),z};
    }
    private static void vertex(VertexConsumer out,PoseStack.Pose pose,float r,double a,float inflation,
                               float time,int light,int color) {
        float[] p=point(r,a,inflation,time);
        float x=(float)Math.cos(a)*r,z=(float)Math.sin(a)*r;
        float normalY=1/(float)Math.sqrt(1+.74F*r*r);
        EventEquipmentMesh.vertex(out,pose,p[0],p[1],p[2],.625F+x*.122F,.125F+z*.122F,
                color,light,x*.86F*normalY,normalY,z*.86F*normalY);
    }
}
